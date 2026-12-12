/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.gbif.ipt.action.manage;

import org.gbif.ipt.config.AppConfig;
import org.gbif.ipt.model.DataPackageField;
import org.gbif.ipt.model.DataPackageFieldConstraints;
import org.gbif.ipt.model.DataPackageFieldMapping;
import org.gbif.ipt.model.DataPackageFieldReference;
import org.gbif.ipt.model.DataPackageMapping;
import org.gbif.ipt.model.DataPackageRowMode;
import org.gbif.ipt.model.DataPackageSchema;
import org.gbif.ipt.model.DataPackageTableSchema;
import org.gbif.ipt.model.DataPackageTableSchemaForeignKey;
import org.gbif.ipt.model.DataPackageTableSchemaName;
import org.gbif.ipt.model.DataPackageValueKind;
import org.gbif.ipt.model.RecordFilter;
import org.gbif.ipt.model.Resource;
import org.gbif.ipt.model.TextFileSource;
import org.gbif.ipt.service.admin.DataPackageSchemaManager;
import org.gbif.ipt.service.admin.RegistrationManager;
import org.gbif.ipt.service.manage.ResourceManager;
import org.gbif.ipt.service.manage.SourceManager;
import org.gbif.ipt.struts2.SimpleTextProvider;
import org.gbif.utils.file.ClosableReportingIterator;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.commons.lang3.reflect.FieldUtils;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class DataPackageTablesActionTest {

  private static final List<String> COLUMNS = List.of("occurrenceID", "eventID", "eventDate", "locality",
      "scientificName", "organismQuantity", "recordedBy", "identifiedBy");

  private static final List<String[]> SAMPLE = List.of(
      new String[] {"OBS-001", "E1", "2024-05-12", "Fulltofta", "Erithacus rubecula", "2", "Collector A | Collector B", "Collector A"},
      new String[] {"OBS-002", "E1", "2024-05-12", "Fulltofta", "Fringilla coelebs", "5", "Collector A | Collector B", "Collector A"},
      new String[] {"OBS-003", "E1", "2024-05-12", "Fulltofta", "Parus major", "1", "Collector A", "Collector A"},
      new String[] {"OBS-004", "E2", "2024-05-13", "Söderåsen", "Sitta europaea", "1", "Collector B", "Collector B"},
      new String[] {"OBS-005", "E2", "2024-05-15", "Söderåsen", "Dendrocopos major", "2", "Collector B", "Collector A"},
      new String[] {"OBS-006", "E3", "2024-05-14", "Stenshuvud", "Phylloscopus collybita", "3", "Collector A|Collector C", "Collector C"});

  @Test
  public void testSuggestionsFromAFlatSource() {
    TextFileSource source = new TextFileSource();
    source.setName("flat.csv");
    List<DataPackageTablesAction.Suggestion> s = DataPackageTablesAction.suggest(schema(), source, COLUMNS, SAMPLE);
    Map<String, DataPackageTablesAction.Suggestion> byId = s.stream()
        .collect(Collectors.toMap(DataPackageTablesAction.Suggestion::getId, x -> x));

    DataPackageTablesAction.Suggestion occ = byId.get("occurrence");
    assertEquals(6, occ.getRows());
    assertEquals(0, occ.getMapping().getField("occurrence_pk").getIndex());
    assertEquals(DataPackageValueKind.LINK, occ.getMapping().getField("event_fk").getValueKind());
    // every row has a count: detected
    assertEquals("detected", occ.getMapping().getField("occurrenceStatus").getDefaultValue());

    DataPackageTablesAction.Suggestion ev = byId.get("event");
    assertEquals(DataPackageRowMode.DISTINCT, ev.getMapping().getRowMode());
    assertEquals(3, ev.getRows());
    assertEquals(3, ev.getMapping().getField("locality").getIndex());
    // eventDate differs inside E2: left out, with a warning
    assertNull(ev.getMapping().getField("eventDate").getIndex());
    assertTrue(ev.getWarnings().get(0).startsWith("eventDate|E2"), ev.getWarnings().toString());
    // required and not in the source: asked for
    assertEquals("eventCategory", ev.getAsks().get(0).getField());

    DataPackageTablesAction.Suggestion agent = byId.get("agent");
    assertEquals(3, agent.getRows());
    assertEquals(List.of(6, 7), agent.getMapping().getSplitColumns());

    // recorders differ inside E1: linked to each occurrence, not to the event
    DataPackageTablesAction.Suggestion recorders = byId.get("occurrence-agent-role-recordedBy");
    assertEquals(9, recorders.getRows());
    assertEquals("manage.tables.why.role.varies", recorders.getWhyKey());
    assertNull(ev.getMapping().getField("recordedBy").getIndex());
    assertFalse(byId.containsKey("event-agent-role-recordedBy"));
    assertEquals(6, byId.get("occurrence-agent-role-identifiedBy").getRows());
    // no catalogue numbers: no material
    assertFalse(byId.containsKey("material"));
  }

  @Test
  public void testRecordersOfTheEventWithTheirIds() {
    TextFileSource source = new TextFileSource();
    source.setName("ids.csv");
    List<String> columns = List.of("occurrenceID", "eventID", "recordedBy", "recordedByID", "identifiedBy");
    List<String[]> sample = List.of(
        new String[] {"O1", "E1", "Collector A | Collector B", "orcid-A | orcid-J", "Collector A"},
        new String[] {"O2", "E1", "Collector A | Collector B", "orcid-A | orcid-J", "Collector C"},
        new String[] {"O3", "E2", "Collector A", "orcid-A", "Collector A"});
    Map<String, DataPackageTablesAction.Suggestion> byId = DataPackageTablesAction.suggest(schema(), source, columns, sample)
        .stream().collect(Collectors.toMap(DataPackageTablesAction.Suggestion::getId, x -> x));

    // the same recorders inside every event: on the event, the names and IDs as written
    DataPackageTablesAction.Suggestion ev = byId.get("event");
    assertEquals(2, ev.getMapping().getField("recordedBy").getIndex());
    assertEquals(3, ev.getMapping().getField("recordedByID").getIndex());
    assertTrue(ev.getWarnings().isEmpty(), ev.getWarnings().toString());
    DataPackageTablesAction.Suggestion roles = byId.get("event-agent-role-recordedBy");
    assertEquals("manage.tables.why.role.event", roles.getWhyKey());
    assertEquals(DataPackageMapping.WHOLE_ROW, roles.getMapping().getMergeKey());
    assertEquals(DataPackageValueKind.LINK, roles.getMapping().getField("event_fk").getValueKind());
    // E1: Collector A, Collector B; E2: Collector A; the second row of E1 repeats the first
    assertEquals(3, roles.getRows());
    assertFalse(byId.containsKey("occurrence-agent-role-recordedBy"));

    // a person's ID at the same place as their name; identifiedBy has no IDs
    DataPackageTablesAction.Suggestion agent = byId.get("agent");
    assertEquals("manage.tables.why.agent.ids", agent.getWhyKey());
    DataPackageFieldMapping agentId = agent.getMapping().getField("agentID");
    assertEquals(DataPackageValueKind.PAIRED, agentId.getValueKind());
    assertEquals(Arrays.asList(3, null), agentId.getPairColumns());
    assertTrue(agent.getPreview().stream().anyMatch(r -> Arrays.asList(r).containsAll(List.of("Collector B", "orcid-J"))),
        agent.getPreview().stream().map(Arrays::toString).toList().toString());
  }

  /**
   * Rows without an eventID aren't one event: publishing doesn't merge them, so the wizard counts and compares each
   * as an event of its own. Values count as written: "E1 " is E1.
   */
  @Test
  public void testRowsWithoutEventIdAreEventsOfTheirOwn() {
    TextFileSource source = new TextFileSource();
    source.setName("gaps.csv");
    List<String> columns = List.of("occurrenceID", "eventID", "eventDate", "locality");
    List<String[]> sample = List.of(
        new String[] {"O1", "E1", "2024-05-01", "Lund"},
        // written as E1 and Lund: the same event
        new String[] {"O2", "E1 ", "2024-05-01", "Lund "},
        new String[] {"O3", "", "2024-06-10", "Malmo"},
        new String[] {"O4", "", "2024-07-02", "Ystad"});
    Map<String, DataPackageTablesAction.Suggestion> byId = DataPackageTablesAction.suggest(schema(), source, columns, sample)
        .stream().collect(Collectors.toMap(DataPackageTablesAction.Suggestion::getId, x -> x));

    DataPackageTablesAction.Suggestion ev = byId.get("event");
    // E1 ("E1 " too) and the two rows without an eventID
    assertEquals(3, ev.getRows());
    // the date and place don't differ inside an event: they go to the event, no warning
    assertEquals(2, ev.getMapping().getField("eventDate").getIndex());
    assertEquals(3, ev.getMapping().getField("locality").getIndex());
    assertTrue(ev.getWarnings().isEmpty(), ev.getWarnings().toString());
  }

  @Test
  public void testSpecimensMakeMaterial() {
    TextFileSource source = new TextFileSource();
    source.setName("specimens.csv");
    List<String> columns = List.of("occurrenceID", "eventID", "institutionCode", "catalogNumber", "preparations",
        "scientificName");
    List<String[]> sample = List.of(
        new String[] {"O1", "E1", "NHMD", "12", "ethanol", "Pica pica"},
        new String[] {"O2", "E1", "NHMD", "13", "dried", "Corvus corax"});
    Map<String, DataPackageTablesAction.Suggestion> byId = DataPackageTablesAction.suggest(schema(), source, columns, sample)
        .stream().collect(Collectors.toMap(DataPackageTablesAction.Suggestion::getId, x -> x));

    DataPackageTablesAction.Suggestion mat = byId.get("material");
    assertEquals("manage.tables.why.material", mat.getWhyKey());
    assertEquals(2, mat.getRows());
    DataPackageMapping m = mat.getMapping();
    // no materialEntityID: a key from the institution and the catalogue number
    assertEquals("{institutionCode}:{catalogNumber}", m.getField("materialEntity_pk").getTemplate());
    assertEquals(DataPackageValueKind.LINK, m.getField("evidenceForOccurrence_fk").getValueKind());
    assertEquals(DataPackageValueKind.LINK, m.getField("collectionEvent_fk").getValueKind());
    assertEquals(4, m.getField("preparations").getIndex());
    // the identification stays with the occurrence
    assertNull(m.getField("scientificName").getIndex());
    assertEquals(5, byId.get("occurrence").getMapping().getField("scientificName").getIndex());
    assertTrue(DataPackageTablesAction.unused(columns,
        byId.values().stream().map(DataPackageTablesAction.Suggestion::getMapping).toList()).isEmpty());
  }

  /**
   * A DNA metabarcoding source: one bulk sample per event, the taxa found in it one occurrence each. One material per
   * sample, an identification linking each occurrence to its sample (ticked), and the sample size in one survey per
   * event.
   */
  @Test
  public void testSharedSamples() {
    TextFileSource source = new TextFileSource();
    source.setName("metabarcoding.csv");
    List<String> columns = List.of("occurrenceID", "eventID", "eventDate", "materialSampleID", "institutionCode",
        "preparations", "scientificName", "organismQuantity", "sampleSizeValue", "sampleSizeUnit");
    List<String[]> sample = List.of(
        new String[] {"o1", "e1", "2024-07-01", "S1", "NHRS", "DNA extract", "Pica pica", "3", "1000", "metre"},
        new String[] {"o2", "e1", "2024-07-01", "S1", "NHRS", "DNA extract", "Corvus corax", "1", "1000", "metre"},
        new String[] {"o3", "e2", "2024-07-02", "S2", "NHRS", "DNA extract", "Parus major", "2", "500", "metre"});
    Map<String, DataPackageTablesAction.Suggestion> byId = DataPackageTablesAction.suggest(schema(), source, columns, sample)
        .stream().collect(Collectors.toMap(DataPackageTablesAction.Suggestion::getId, x -> x));

    DataPackageTablesAction.Suggestion mat = byId.get("material");
    assertEquals("manage.tables.why.material.sample", mat.getWhyKey());
    assertEquals(2, mat.getRows());
    DataPackageMapping m = mat.getMapping();
    assertEquals(DataPackageRowMode.DISTINCT, m.getRowMode());
    assertEquals("materialEntity_pk", m.getMergeKey());
    assertEquals(3, m.getField("materialEntity_pk").getIndex());
    assertEquals(3, m.getField("materialEntityID").getIndex());
    assertEquals(4, m.getField("institutionCode").getIndex());
    assertEquals(5, m.getField("preparations").getIndex());
    assertEquals(DataPackageValueKind.LINK, m.getField("collectionEvent_fk").getValueKind());
    // a sample serves several occurrences: linked through identification, its name stays with the occurrence
    assertNull(m.getField("evidenceForOccurrence_fk").getValueKind());
    assertNull(m.getField("scientificName").getIndex());

    DataPackageTablesAction.Suggestion id = byId.get("identification");
    assertTrue(id.isChecked());
    assertEquals("manage.tables.why.identification.sample", id.getWhyKey());
    assertEquals(3, id.getRows());
    assertEquals(DataPackageValueKind.LINK, id.getMapping().getField("occurrence_fk").getValueKind());
    assertEquals(DataPackageValueKind.LINK, id.getMapping().getField("materialEntity_fk").getValueKind());
    int sampleAt = id.getPreviewFields().indexOf("materialEntity_fk");
    assertEquals(List.of("S1", "S1", "S2"), id.getPreview().stream().map(r -> r[sampleAt]).toList());

    DataPackageTablesAction.Suggestion sv = byId.get("survey");
    assertEquals("manage.tables.why.survey", sv.getWhyKey());
    assertEquals(2, sv.getRows());
    assertEquals(1, sv.getMapping().getField("survey_pk").getIndex());
    assertEquals(DataPackageValueKind.LINK, sv.getMapping().getField("event_fk").getValueKind());
    assertEquals(8, sv.getMapping().getField("sampleSizeValue").getIndex());
    assertEquals(9, sv.getMapping().getField("sampleSizeUnit").getIndex());

    assertTrue(DataPackageTablesAction.unused(columns,
        byId.values().stream().map(DataPackageTablesAction.Suggestion::getMapping).toList()).isEmpty());
  }

  /**
   * A sample taken in two events isn't linked to an event: merging would keep the first row's.
   */
  @Test
  public void testSampleInSeveralEventsNotLinked() {
    TextFileSource source = new TextFileSource();
    source.setName("pooled.csv");
    List<String> columns = List.of("occurrenceID", "eventID", "materialSampleID", "scientificName");
    List<String[]> sample = List.of(
        new String[] {"o1", "e1", "S1", "Pica pica"},
        new String[] {"o2", "e2", "S1", "Corvus corax"});
    DataPackageTablesAction.Suggestion mat = DataPackageTablesAction.suggest(schema(), source, columns, sample).stream()
        .filter(x -> x.getId().equals("material")).findFirst().orElseThrow();
    assertEquals("manage.tables.why.material.sample.events", mat.getWhyKey());
    assertEquals(1, mat.getRows());
    assertNull(mat.getMapping().getField("collectionEvent_fk").getValueKind());
  }

  /**
   * A sample size that differs inside an event isn't put in survey: no survey suggested.
   */
  @Test
  public void testNoSurveyWhenSampleSizeDiffersInsideEvent() {
    TextFileSource source = new TextFileSource();
    source.setName("sizes.csv");
    List<String> columns = List.of("occurrenceID", "eventID", "scientificName", "sampleSizeValue");
    List<String[]> sample = List.of(
        new String[] {"o1", "e1", "Pica pica", "10"},
        new String[] {"o2", "e1", "Corvus corax", "20"});
    assertTrue(DataPackageTablesAction.suggest(schema(), source, columns, sample).stream()
        .noneMatch(x -> x.getId().equals("survey")));
  }

  @Test
  public void testEventsFromDateAndPlaceWithoutEventId() {
    TextFileSource source = new TextFileSource();
    source.setName("noevent.csv");
    List<String> columns = List.of("occurrenceID", "eventDate", "locality", "scientificName", "individualCount");
    List<String[]> sample = List.of(
        new String[] {"N-001", "2024-07-01", "Ystad", "Pica pica", "3"},
        new String[] {"N-002", "2024-07-01", "Ystad", "Corvus cornix", "1"},
        new String[] {"N-003", "2024-07-02", "Ales stenar", "Alauda arvensis", "1"});
    Map<String, DataPackageTablesAction.Suggestion> byId = DataPackageTablesAction.suggest(schema(), source, columns, sample)
        .stream().collect(Collectors.toMap(DataPackageTablesAction.Suggestion::getId, x -> x));

    DataPackageTablesAction.Suggestion ev = byId.get("event");
    assertEquals("manage.tables.why.event.made", ev.getWhyKey());
    assertEquals(DataPackageValueKind.TEMPLATE, ev.getMapping().getField("event_pk").getValueKind());
    assertEquals("{eventDate} {locality}", ev.getMapping().getField("event_pk").getTemplate());
    assertEquals(2, ev.getRows());
    // the key columns go to event, not occurrence
    assertEquals(1, ev.getMapping().getField("eventDate").getIndex());
    // occurrence links with the same rule: no fixed event_fk asked for
    DataPackageTablesAction.Suggestion occ = byId.get("occurrence");
    assertEquals(DataPackageValueKind.LINK, occ.getMapping().getField("event_fk").getValueKind());
    assertTrue(occ.getAsks().stream().noneMatch(a -> a.getField().equals("event_fk")));
    // nothing in the schema takes individualCount
    assertEquals(List.of("individualCount"),
        DataPackageTablesAction.unused(columns, byId.values().stream().map(DataPackageTablesAction.Suggestion::getMapping).toList()));
  }

  @Test
  public void testOneEventWithoutDateOrPlace() {
    TextFileSource source = new TextFileSource();
    source.setName("bare");
    List<String> columns = List.of("occurrenceID", "scientificName");
    List<String[]> sample = List.of(new String[] {"B-1", "Pica pica"}, new String[] {"B-2", "Corvus corax"});
    Map<String, DataPackageTablesAction.Suggestion> byId = DataPackageTablesAction.suggest(schema(), source, columns, sample)
        .stream().collect(Collectors.toMap(DataPackageTablesAction.Suggestion::getId, x -> x));

    DataPackageTablesAction.Suggestion ev = byId.get("event");
    assertEquals("manage.tables.why.event.one", ev.getWhyKey());
    assertEquals(1, ev.getRows());
    // its ID asked for, the source name until then
    assertEquals("bare", ev.getMapping().getField("event_pk").getDefaultValue());
    assertTrue(ev.getAsks().stream().anyMatch(a -> a.getField().equals("event_pk") && a.getValue().equals("bare")));
    assertEquals(DataPackageValueKind.LINK, byId.get("occurrence").getMapping().getField("event_fk").getValueKind());
  }

  @Test
  public void testEventsWithoutOccurrences() {
    TextFileSource source = new TextFileSource();
    source.setName("events.csv");
    List<String> columns = List.of("eventID", "eventDate", "locality", "recordedBy", "identifiedBy", "catalogNumber");
    List<String[]> sample = List.of(
        new String[] {"a", "2025-03-26", "Fulltofta", "Tim", "Tim", "12"},
        new String[] {"b", "2025-03-27", "Ystad", "Tim | Collector B", "Tim", "13"},
        new String[] {"b", "2025-03-27", "Ystad", "Collector C", "Tim", "14"});
    Map<String, DataPackageTablesAction.Suggestion> byId = DataPackageTablesAction.suggest(schema(), source, columns, sample)
        .stream().collect(Collectors.toMap(DataPackageTablesAction.Suggestion::getId, x -> x));

    // no occurrence, no identification: the rows are events, keyed by eventID
    assertFalse(byId.containsKey("occurrence"));
    assertFalse(byId.containsKey("identification"));
    DataPackageTablesAction.Suggestion ev = byId.get("event");
    assertEquals("manage.tables.why.event.rows", ev.getWhyKey());
    assertEquals(0, ev.getMapping().getField("event_pk").getIndex());
    assertEquals(2, ev.getRows());
    assertEquals(2, ev.getMapping().getField("locality").getIndex());
    // recorders differ inside b: not on the event row, but each name linked to its event
    assertNull(ev.getMapping().getField("recordedBy").getIndex());
    DataPackageTablesAction.Suggestion roles = byId.get("event-agent-role-recordedBy");
    assertEquals("manage.tables.why.role.event.rows", roles.getWhyKey());
    assertEquals(DataPackageMapping.WHOLE_ROW, roles.getMapping().getMergeKey());
    assertEquals(4, roles.getRows());
    // the identifiers are linked to the specimens (there are catalogue numbers), not to an occurrence
    DataPackageTablesAction.Suggestion agent = byId.get("agent");
    assertEquals(List.of(3, 4), agent.getMapping().getSplitColumns());
    assertEquals(3, agent.getRows());
    assertFalse(byId.containsKey("occurrence-agent-role-identifiedBy"));
    assertEquals(DataPackageValueKind.LINK,
        byId.get("material-agent-role-identifiedBy").getMapping().getField("materialEntity_fk").getValueKind());
    // specimens linked to their event only
    DataPackageTablesAction.Suggestion mat = byId.get("material");
    assertEquals("manage.tables.why.material.event", mat.getWhyKey());
    assertEquals(DataPackageValueKind.LINK, mat.getMapping().getField("collectionEvent_fk").getValueKind());
    assertFalse(mat.getMapping().getField("evidenceForOccurrence_fk").isMapped());
    assertEquals(3, mat.getRows());
  }

  @Test
  public void testNoSuggestionsWithoutOccurrenceOrEventId() {
    TextFileSource source = new TextFileSource();
    source.setName("nokey.csv");
    List<String> columns = List.of("eventDate", "locality", "recordedBy");
    List<String[]> sample = List.<String[]>of(new String[] {"2025-03-26", "Fulltofta", "Tim"});
    assertTrue(DataPackageTablesAction.suggest(schema(), source, columns, sample).isEmpty());
    assertFalse(DataPackageTablesAction.canSplit(columns));
  }

  /**
   * No occurrenceID or eventID, but a materialEntityID: the rows are specimens. Events from the date and place, the
   * recorders on the event, the identifiers on the specimen, which keeps its own identification.
   */
  @Test
  public void testSpecimensWithoutOccurrences() {
    TextFileSource source = new TextFileSource();
    source.setName("specimens.csv");
    List<String> columns = List.of("materialEntityID", "eventDate", "locality", "scientificName", "recordedBy",
        "identifiedBy", "preparations");
    List<String[]> sample = List.of(
        new String[] {"M1", "2024-05-01", "Lund", "Pica pica", "Collector A", "Identifier C", "ethanol"},
        new String[] {"M2", "2024-05-01", "Lund", "Corvus corax", "Collector A", "Identifier C", "dried"},
        new String[] {"M3", "2024-06-01", "Ystad", "Parus major", "Collector B", "Identifier D", "dried"});
    assertTrue(DataPackageTablesAction.canSplit(columns));
    Map<String, DataPackageTablesAction.Suggestion> byId = DataPackageTablesAction.suggest(schema(), source, columns, sample)
        .stream().collect(Collectors.toMap(DataPackageTablesAction.Suggestion::getId, x -> x));

    assertFalse(byId.containsKey("occurrence"));
    DataPackageTablesAction.Suggestion mat = byId.get("material");
    assertEquals("manage.tables.why.material.rows", mat.getWhyKey());
    assertEquals(3, mat.getRows());
    DataPackageMapping m = mat.getMapping();
    assertEquals(0, m.getField("materialEntity_pk").getIndex());
    assertEquals(DataPackageValueKind.LINK, m.getField("collectionEvent_fk").getValueKind());
    assertNull(m.getField("evidenceForOccurrence_fk").getValueKind());
    // the specimen keeps its identification
    assertEquals(3, m.getField("scientificName").getIndex());
    assertEquals(5, m.getField("identifiedBy").getIndex());

    DataPackageTablesAction.Suggestion ev = byId.get("event");
    assertEquals("manage.tables.why.event.made", ev.getWhyKey());
    assertEquals(2, ev.getRows());

    assertTrue(byId.containsKey("event-agent-role-recordedBy"));
    DataPackageTablesAction.Suggestion identifiers = byId.get("material-agent-role-identifiedBy");
    assertEquals("manage.tables.why.role.material", identifiers.getWhyKey());
    assertEquals(3, identifiers.getRows());
    assertEquals(DataPackageValueKind.LINK, identifiers.getMapping().getField("materialEntity_fk").getValueKind());
    assertEquals("identifier", identifiers.getMapping().getField("agentRole").getDefaultValue());

    DataPackageTablesAction.Suggestion id = byId.get("identification");
    assertFalse(id.isChecked());
    assertEquals("manage.tables.why.identification.material", id.getWhyKey());
    assertEquals("{materialEntityID}-id", id.getMapping().getField("identification_pk").getTemplate());
    assertEquals(DataPackageValueKind.LINK, id.getMapping().getField("materialEntity_fk").getValueKind());
    assertNull(id.getMapping().getField("occurrence_fk").getValueKind());
    assertTrue(DataPackageTablesAction.unused(columns,
        byId.values().stream().map(DataPackageTablesAction.Suggestion::getMapping).toList()).isEmpty());
  }

  /**
   * Catalogue numbers and no date or place: the specimen key is made from the institution and the catalogue number,
   * there's no event, so the recorders are linked to the specimen.
   */
  @Test
  public void testCatalogueNumbersWithoutDateOrPlace() {
    TextFileSource source = new TextFileSource();
    source.setName("catalogue.csv");
    List<String> columns = List.of("institutionCode", "catalogNumber", "scientificName", "recordedBy");
    List<String[]> sample = List.of(
        new String[] {"NHMD", "12", "Pica pica", "Collector A | Collector B"},
        new String[] {"NHMD", "13", "Corvus corax", "Collector A"});
    Map<String, DataPackageTablesAction.Suggestion> byId = DataPackageTablesAction.suggest(schema(), source, columns, sample)
        .stream().collect(Collectors.toMap(DataPackageTablesAction.Suggestion::getId, x -> x));

    assertFalse(byId.containsKey("occurrence"));
    assertFalse(byId.containsKey("event"));
    DataPackageTablesAction.Suggestion mat = byId.get("material");
    assertEquals("manage.tables.why.material.rows.noEvent", mat.getWhyKey());
    assertEquals("{institutionCode}:{catalogNumber}", mat.getMapping().getField("materialEntity_pk").getTemplate());
    assertNull(mat.getMapping().getField("collectionEvent_fk").getValueKind());

    DataPackageTablesAction.Suggestion recorders = byId.get("material-agent-role-recordedBy");
    assertEquals("recorder", recorders.getMapping().getField("agentRole").getDefaultValue());
    assertEquals(3, recorders.getRows());
    assertEquals("{institutionCode}:{catalogNumber}-id",
        byId.get("identification").getMapping().getField("identification_pk").getTemplate());
  }

  @Test
  public void testParentEventLinkedWhenItIsAnEventOfTheSource() {
    TextFileSource source = new TextFileSource();
    source.setName("parents.csv");
    List<String> columns = List.of("occurrenceID", "eventID", "parentEventID", "scientificName");
    List<String[]> sample = List.of(
        new String[] {"o1", "SITE", "", "Parus major"},
        new String[] {"o2", "E1", "SITE", "Parus major"},
        new String[] {"o3", "E1", "SITE", "Sitta europaea"},
        new String[] {"o4", "E2", " SITE ", "Parus major"});
    DataPackageTablesAction.Suggestion ev = event(source, columns, sample);
    assertEquals(2, ev.getMapping().getField("parentEvent_fk").getIndex());
    assertNull(ev.getParentMissing());
    assertTrue(ev.getWarnings().isEmpty(), ev.getWarnings().toString());
  }

  @Test
  public void testParentEventWithoutItsOwnRowNotLinked() {
    TextFileSource source = new TextFileSource();
    source.setName("parents.csv");
    List<String> columns = List.of("occurrenceID", "eventID", "parentEventID", "scientificName");
    List<String[]> sample = List.of(
        new String[] {"o1", "E1", "SITE-A", "Parus major"},
        new String[] {"o2", "E2", "SITE-B", "Parus major"},
        new String[] {"o3", "E3", "E1", "Parus major"});
    DataPackageTablesAction.Suggestion ev = event(source, columns, sample);
    // a link to a parent that isn't a row of the event table would break publishing
    assertFalse(ev.getMapping().getField("parentEvent_fk").isMapped());
    assertEquals("SITE-A, SITE-B", ev.getParentMissing());
  }

  @Test
  public void testParentEventDifferingInsideAnEventNotLinked() {
    TextFileSource source = new TextFileSource();
    source.setName("parents.csv");
    List<String> columns = List.of("occurrenceID", "eventID", "parentEventID", "scientificName");
    List<String[]> sample = List.of(
        new String[] {"o1", "P1", "", "Parus major"},
        new String[] {"o2", "P2", "", "Parus major"},
        new String[] {"o3", "E1", "P1", "Parus major"},
        new String[] {"o4", "E1", "P2", "Parus major"});
    DataPackageTablesAction.Suggestion ev = event(source, columns, sample);
    assertFalse(ev.getMapping().getField("parentEvent_fk").isMapped());
    assertTrue(ev.getWarnings().get(0).startsWith("parentEventID|E1"), ev.getWarnings().toString());
    assertNull(ev.getParentMissing());
  }

  @Test
  public void testDnaTablesFromAFlatSource() {
    TextFileSource source = new TextFileSource();
    source.setName("edna.csv");
    List<String> columns = List.of("occurrenceID", "eventID", "scientificName", "organismQuantity", "organismQuantityType",
        "DNA_sequence", "target_gene", "pcr_primer_forward");
    List<String[]> sample = List.of(
        new String[] {"O1", "E1", "Salmo trutta", "120", "DNA sequence reads", "ACGT", "COI", "GGTCAAC"},
        new String[] {"O2", "E1", "Esox lucius", "7", "DNA sequence reads", "TTGA", "COI", "GGTCAAC"},
        new String[] {"O3", "E2", "Salmo trutta", "33", "DNA sequence reads", "ACGT", "COI", "GGTCAAC"});
    Map<String, DataPackageTablesAction.Suggestion> byId = byId(source, columns, sample);

    // one sequence per different sequence, keyed by a code made from it
    DataPackageTablesAction.Suggestion seq = byId.get("nucleotide-sequence");
    assertEquals(2, seq.getRows());
    assertEquals(DataPackageValueKind.ID, seq.getMapping().getField("nucleotideSequence_pk").getValueKind());
    assertEquals(5, seq.getMapping().getField("nucleotideSequence_pk").getIndex());
    assertEquals(5, seq.getMapping().getField("sequence").getIndex());

    // one protocol per different set of protocol values; the sequence isn't one of them
    DataPackageTablesAction.Suggestion protocol = byId.get("molecular-protocol");
    assertEquals(1, protocol.getRows());
    DataPackageFieldMapping prPk = protocol.getMapping().getField("molecularProtocol_pk");
    assertEquals(DataPackageValueKind.CODE, prPk.getValueKind());
    assertEquals("{target_gene} | {pcr_primer_forward}", prPk.getTemplate());
    assertNull(protocol.getMapping().getField("sequence").getIndex());
    assertEquals("manage.tables.why.protocol", protocol.getWhyKey());

    // one analysis per row, keyed by the occurrence, linked to the sequence, protocol and event, with its reads
    DataPackageTablesAction.Suggestion analysis = byId.get("nucleotide-analysis");
    assertEquals(3, analysis.getRows());
    DataPackageMapping an = analysis.getMapping();
    assertEquals(DataPackageValueKind.TEMPLATE, an.getField("nucleotideAnalysis_pk").getValueKind());
    assertEquals("{occurrenceID}-dna", an.getField("nucleotideAnalysis_pk").getTemplate());
    assertEquals(DataPackageValueKind.LINK, an.getField("molecularProtocol_fk").getValueKind());
    assertEquals(DataPackageValueKind.LINK, an.getField("nucleotideSequence_fk").getValueKind());
    assertEquals(DataPackageValueKind.LINK, an.getField("event_fk").getValueKind());
    assertEquals(3, an.getField("readCount").getIndex());
    assertTrue(analysis.getNotes().isEmpty());

    // the identification links the occurrence to them, so it's ticked
    DataPackageTablesAction.Suggestion id = byId.get("identification");
    assertTrue(id.isChecked());
    assertEquals("manage.tables.why.identification.dna", id.getWhyKey());
    assertEquals(DataPackageValueKind.LINK, id.getMapping().getField("nucleotideAnalysis_fk").getValueKind());
    assertEquals(DataPackageValueKind.LINK, id.getMapping().getField("nucleotideSequence_fk").getValueKind());
    // the occurrence table is still there, and nothing is left unused
    assertTrue(byId.containsKey("occurrence"));
    assertEquals(List.of(), DataPackageTablesAction.unused(columns,
        byId.values().stream().map(DataPackageTablesAction.Suggestion::getMapping).toList()));
  }

  @Test
  public void testDnaOnlySource() {
    TextFileSource source = new TextFileSource();
    source.setName("dna");
    List<String> columns = List.of("occurrenceID", "DNA_sequence", "env_medium");
    List<String[]> sample = List.of(
        new String[] {"741911:UM_ASV000003", "ACGT", "water"},
        new String[] {"741911:UM_ASV000004", "TTGA", "water"});
    assertTrue(DataPackageTablesAction.isDnaOnly(schema(), columns, 0, 1));
    Map<String, DataPackageTablesAction.Suggestion> byId = byId(source, columns, sample);

    // only the DNA tables and the identification linking them to the occurrences of another source
    assertEquals(Set.of("nucleotide-sequence", "molecular-protocol", "nucleotide-analysis", "identification"), byId.keySet());
    DataPackageMapping id = byId.get("identification").getMapping();
    assertEquals("manage.tables.why.identification.dnaOnly", byId.get("identification").getWhyKey());
    assertEquals("{occurrenceID}-dna-id", id.getField("identification_pk").getTemplate());
    assertNull(id.getField("occurrence_fk").getValueKind());
    assertEquals(0, id.getField("occurrence_fk").getIndex());
    assertEquals(DataPackageValueKind.LINK, id.getField("nucleotideAnalysis_fk").getValueKind());
    assertEquals(2, byId.get("identification").getRows());
    // no event to link to
    assertNull(byId.get("nucleotide-analysis").getMapping().getField("event_fk").getIndex());
  }

  @Test
  public void testDnaOnlySourceWithoutProtocolColumns() {
    TextFileSource source = new TextFileSource();
    source.setName("dna");
    List<String> columns = List.of("occurrenceID", "DNA_sequence");
    List<String[]> sample = List.of(new String[] {"O1", "ACGT"}, new String[] {"O2", "TTGA"});
    DataPackageTablesAction.Suggestion protocol = byId(source, columns, sample).get("molecular-protocol");
    // one protocol for every row, its ID asked for
    assertEquals("manage.tables.why.protocol.one", protocol.getWhyKey());
    assertEquals(1, protocol.getRows());
    assertEquals("molecularProtocol_pk", protocol.getAsks().get(0).getField());
    assertEquals("dna", protocol.getAsks().get(0).getValue());
  }

  @Test
  public void testSourceWithOccurrenceDataIsNotDnaOnly() {
    assertFalse(DataPackageTablesAction.isDnaOnly(schema(), List.of("occurrenceID", "DNA_sequence", "scientificName"), 0, 1));
    // the links to events and samples don't count
    assertTrue(DataPackageTablesAction.isDnaOnly(schema(), List.of("occurrenceID", "DNA_sequence", "eventID"), 0, 1));
  }

  @Test
  public void testDnaRowsSharingAnOccurrence() {
    TextFileSource source = new TextFileSource();
    source.setName("dna");
    List<String> columns = List.of("occurrenceID", "DNA_sequence");
    List<String[]> sample = List.of(new String[] {"O1", "ACGT"}, new String[] {"O1", "TTGA"});
    Map<String, DataPackageTablesAction.Suggestion> byId = byId(source, columns, sample);
    // "{occurrenceID}-dna" wouldn't be different on every row: a code made from the occurrence and the sequence
    DataPackageTablesAction.Suggestion analysis = byId.get("nucleotide-analysis");
    assertEquals(DataPackageValueKind.CODE, analysis.getMapping().getField("nucleotideAnalysis_pk").getValueKind());
    assertEquals("{occurrenceID} | {DNA_sequence}", analysis.getMapping().getField("nucleotideAnalysis_pk").getTemplate());
    // the card names its columns only
    assertEquals("occurrenceID + DNA_sequence", DataPackageTablesAction.templateColumns("{occurrenceID} | {DNA_sequence}"));
    assertEquals("manage.tables.note.analysis.notUnique", analysis.getNotes().get(0)[0]);
    assertEquals(DataPackageValueKind.CODE, byId.get("identification").getMapping().getField("identification_pk").getValueKind());
  }

  @Test
  public void testDnaTablesSkipRowsWithoutASequence() {
    TextFileSource source = new TextFileSource();
    source.setName("mixed");
    List<String> columns = List.of("occurrenceID", "scientificName", "DNA_sequence", "target_gene");
    List<String[]> sample = List.of(
        new String[] {"O1", "Salmo trutta", "ACGT", "COI"},
        new String[] {"O2", "Esox lucius", "", ""},
        new String[] {"O3", "Salmo trutta", "TTGA", "COI"});
    Map<String, DataPackageTablesAction.Suggestion> byId = byId(source, columns, sample);
    // the DNA tables and the identification linking to them only read the rows with a sequence
    for (String t : List.of("nucleotide-sequence", "molecular-protocol", "nucleotide-analysis", "identification")) {
      RecordFilter filter = byId.get(t).getMapping().getFilter();
      assertEquals(RecordFilter.Comparator.IsNotNULL, filter.getComparator(), t);
      assertEquals(2, filter.getColumn(), t);
      assertEquals("", filter.getParam(), t);
    }
    assertEquals(2, byId.get("nucleotide-sequence").getRows());
    assertEquals(1, byId.get("molecular-protocol").getRows());
    assertEquals(2, byId.get("nucleotide-analysis").getRows());
    assertEquals(2, byId.get("identification").getRows());
    assertEquals("manage.tables.note.dna.filtered", byId.get("nucleotide-analysis").getNotes().get(0)[0]);
    assertEquals("manage.tables.note.identification.dnaRows", byId.get("identification").getNotes().get(0)[0]);
    // the occurrences are all there
    assertNull(byId.get("occurrence").getMapping().getFilter().getComparator());
    assertEquals(3, byId.get("occurrence").getRows());
  }

  @Test
  public void testNoDnaTablesWithoutAnySequence() {
    TextFileSource source = new TextFileSource();
    source.setName("occurrences");
    List<String> columns = List.of("occurrenceID", "scientificName", "DNA_sequence");
    List<String[]> sample = List.of(new String[] {"O1", "Salmo trutta", ""}, new String[] {"O2", "Esox lucius", " "});
    assertFalse(byId(source, columns, sample).containsKey("nucleotide-analysis"));
  }

  @Test
  public void testAlreadyLinkedIdentificationsAreNotAddedAgain() throws Exception {
    DataPackageMapping identification = occurrenceSourceMappings();
    identification.getField("nucleotideAnalysis_fk").setValueKind(DataPackageValueKind.TEMPLATE);
    identification.getField("nucleotideAnalysis_fk").setTemplate("{occurrenceID}-dna");
    DataPackageTablesAction action = dnaAction(List.<String[]>of(new String[] {"O1", "ACGT"}));
    action.checkDnaLinks();
    DataPackageTablesAction.Suggestion id = suggestion(action, "identification");
    assertFalse(id.isChecked());
    assertEquals("manage.tables.note.identification.linked", id.getNotes().get(0)[0]);
    assertNull(action.getIdentificationToLinkSource());

    // linked to the analyses of their own source, e.g. a flat file with DNA: not to these
    identification = occurrenceSourceMappings();
    identification.getField("nucleotideAnalysis_fk").setValueKind(DataPackageValueKind.LINK);
    action = dnaAction(List.<String[]>of(new String[] {"O1", "ACGT"}));
    action.checkDnaLinks();
    assertTrue(suggestion(action, "identification").isChecked());
  }

  @Test
  public void testLinkNeedsASequenceForEveryOccurrence() throws Exception {
    occurrenceSourceMappings();
    // O2 has a DNA row, but without a sequence: no analysis to link to
    DataPackageTablesAction action = dnaAction(List.of(new String[] {"O1", "ACGT"}, new String[] {"O2", ""}));
    action.checkDnaLinks();
    DataPackageTablesAction.Suggestion id = suggestion(action, "identification");
    assertTrue(id.isChecked());
    String[] cantLink = note(id, "manage.tables.note.identification.cantLink");
    assertEquals("O2", cantLink[2]);
    assertNull(action.getIdentificationToLinkSource());

    occurrenceSourceMappings();
    action = dnaAction(List.of(new String[] {"O1", "ACGT"}, new String[] {"O2", "TTGA"}));
    action.checkDnaLinks();
    id = suggestion(action, "identification");
    assertFalse(id.isChecked());
    note(id, "manage.tables.note.identification.linkInstead");
    assertEquals("occ", action.getIdentificationToLinkSource());
  }

  // ---------- the link check: a DNA-only source "dna", and the occurrences with their identifications in "occ" ----------

  private static final String DWC_DP = "http://rs.tdwg.org/dwc/dwc-dp";
  private Resource resource;
  private TextFileSource occSource;

  /**
   * Maps the occurrences of "occ" keyed by their occurrenceID, with identifications.
   *
   * @return the identification mapping
   */
  private DataPackageMapping occurrenceSourceMappings() {
    resource = new Resource();
    // only the mappings of the resource's data package count
    resource.setDataPackageIdentifier(DWC_DP);
    occSource = new TextFileSource();
    occSource.setName("occ");
    DataPackageMapping occ = tableMapping(occSource, "occurrence");
    occ.getField("occurrence_pk").setIndex(0);
    DataPackageMapping id = tableMapping(occSource, "identification");
    id.getField("occurrence_fk").setValueKind(DataPackageValueKind.LINK);
    resource.addDataPackageMapping(occ);
    resource.addDataPackageMapping(id);
    return id;
  }

  /**
   * @param dnaRows the rows of "dna": occurrenceID, DNA_sequence. "occ" has occurrences O1 and O2
   */
  private DataPackageTablesAction dnaAction(List<String[]> dnaRows) throws Exception {
    TextFileSource dna = new TextFileSource();
    dna.setName("dna");
    List<String> columns = List.of("occurrenceID", "DNA_sequence");
    SourceManager sourceManager = mock(SourceManager.class);
    when(sourceManager.columns(occSource)).thenReturn(List.of("occurrenceID", "scientificName"));
    when(sourceManager.rowIterator(occSource)).thenAnswer(
        i -> rows(List.of(new String[] {"O1", "Salmo trutta"}, new String[] {"O2", "Esox lucius"})));
    when(sourceManager.rowIterator(dna)).thenAnswer(i -> rows(dnaRows));
    DataPackageTablesAction action = new DataPackageTablesAction(mock(SimpleTextProvider.class), mock(AppConfig.class),
        mock(RegistrationManager.class), mock(ResourceManager.class), mock(DataPackageSchemaManager.class), sourceManager);
    action.resource = resource;
    FieldUtils.writeField(action, "source", dna, true);
    FieldUtils.writeField(action, "columns", columns, true);
    @SuppressWarnings("unchecked")
    List<DataPackageTablesAction.Suggestion> suggestions =
        (List<DataPackageTablesAction.Suggestion>) FieldUtils.readField(action, "suggestions", true);
    suggestions.addAll(DataPackageTablesAction.suggest(schema(), dna, columns, dnaRows));
    return action;
  }

  private static ClosableReportingIterator<String[]> rows(List<String[]> rows) {
    Iterator<String[]> it = rows.iterator();
    @SuppressWarnings("unchecked")
    ClosableReportingIterator<String[]> iter = mock(ClosableReportingIterator.class);
    when(iter.hasNext()).thenAnswer(i -> it.hasNext());
    when(iter.next()).thenAnswer(i -> it.next());
    return iter;
  }

  private static String[] note(DataPackageTablesAction.Suggestion s, String key) {
    return s.getNotes().stream().filter(n -> key.equals(n[0])).findFirst()
        .orElseThrow(() -> new AssertionError("no note " + key + " in " + Arrays.deepToString(s.getNotes().toArray())));
  }

  private static DataPackageTablesAction.Suggestion suggestion(DataPackageTablesAction action, String id) {
    return action.getSuggestions().stream().filter(s -> id.equals(s.getId())).findFirst().orElseThrow();
  }

  private static DataPackageMapping tableMapping(TextFileSource source, String table) {
    DataPackageSchema schema = schema();
    schema.setIdentifier(DWC_DP);
    DataPackageMapping m = new DataPackageMapping();
    m.setSource(source);
    m.setDataPackageSchema(schema);
    m.setDataPackageTableSchemaName(new DataPackageTableSchemaName(table));
    List<DataPackageFieldMapping> fields = new ArrayList<>();
    for (DataPackageField f : schema.tableSchemaByName(table).getFields()) {
      DataPackageFieldMapping fm = new DataPackageFieldMapping();
      fm.setField(f);
      fields.add(fm);
    }
    m.setFields(fields);
    return m;
  }

  private static Map<String, DataPackageTablesAction.Suggestion> byId(TextFileSource source, List<String> columns,
                                                                     List<String[]> sample) {
    return DataPackageTablesAction.suggest(schema(), source, columns, sample).stream()
        .collect(Collectors.toMap(DataPackageTablesAction.Suggestion::getId, x -> x));
  }

  private static DataPackageTablesAction.Suggestion event(TextFileSource source, List<String> columns,
                                                          List<String[]> sample) {
    return DataPackageTablesAction.suggest(schema(), source, columns, sample).stream()
        .filter(x -> "event".equals(x.getId())).findFirst().orElseThrow();
  }

  /**
   * The parts of DwC-DP 1.0 the suggestions use: recorders on the event, identifiers on the occurrence, material.
   */
  private static DataPackageSchema schema() {
    DataPackageTableSchema event = table("event", "event_pk", List.of("event_pk", "eventID", "eventCategory", "eventDate",
        "locality", "recordedBy", "recordedBy_fk", "recordedByID", "parentEvent_fk"), Set.of("event_pk", "eventCategory"));
    event.setForeignKeys(List.of(fk("parentEvent_fk", "", "event_pk")));
    DataPackageTableSchema occurrence = table("occurrence", "occurrence_pk",
        List.of("occurrence_pk", "occurrenceID", "event_fk", "occurrenceStatus", "scientificName", "organismQuantity", "organismQuantityType",
            "identifiedBy", "identifiedByID"), Set.of("occurrence_pk", "event_fk", "occurrenceStatus"));
    occurrence.setForeignKeys(List.of(fk("event_fk", "event", "event_pk")));
    DataPackageTableSchema agent = table("agent", "agent_pk", List.of("agent_pk", "agentID", "preferredAgentName"), Set.of("agent_pk"));
    DataPackageTableSchema role = table("occurrence-agent-role", null,
        List.of("occurrence_fk", "agent_fk", "agentRole", "agentRoleOrder"), Set.of("occurrence_fk", "agent_fk", "agentRoleOrder"));
    role.setForeignKeys(List.of(fk("occurrence_fk", "occurrence", "occurrence_pk"), fk("agent_fk", "agent", "agent_pk")));
    DataPackageTableSchema eventRole = table("event-agent-role", null,
        List.of("event_fk", "agent_fk", "agentRole", "agentRoleOrder"), Set.of("event_fk", "agent_fk", "agentRoleOrder"));
    eventRole.setForeignKeys(List.of(fk("event_fk", "event", "event_pk"), fk("agent_fk", "agent", "agent_pk")));
    DataPackageTableSchema material = table("material", "materialEntity_pk",
        List.of("materialEntity_pk", "materialEntityID", "collectionEvent_fk", "evidenceForOccurrence_fk", "institutionCode",
            "collectionCode", "catalogNumber", "preparations", "scientificName", "identifiedBy"), Set.of("materialEntity_pk"));
    material.setForeignKeys(List.of(fk("collectionEvent_fk", "event", "event_pk"),
        fk("evidenceForOccurrence_fk", "occurrence", "occurrence_pk")));
    DataPackageTableSchema materialRole = table("material-agent-role", null,
        List.of("materialEntity_fk", "agent_fk", "agentRole", "agentRoleOrder"),
        Set.of("materialEntity_fk", "agent_fk", "agentRoleOrder"));
    materialRole.setForeignKeys(List.of(fk("materialEntity_fk", "material", "materialEntity_pk"),
        fk("agent_fk", "agent", "agent_pk")));
    DataPackageTableSchema identification = table("identification", "identification_pk",
        List.of("identification_pk", "occurrence_fk", "materialEntity_fk", "nucleotideAnalysis_fk", "nucleotideSequence_fk",
            "scientificName"), Set.of("identification_pk"));
    identification.setForeignKeys(List.of(fk("occurrence_fk", "occurrence", "occurrence_pk"),
        fk("materialEntity_fk", "material", "materialEntity_pk"),
        fk("nucleotideAnalysis_fk", "nucleotide-analysis", "nucleotideAnalysis_pk"),
        fk("nucleotideSequence_fk", "nucleotide-sequence", "nucleotideSequence_pk")));
    DataPackageTableSchema sequence = table("nucleotide-sequence", "nucleotideSequence_pk",
        List.of("nucleotideSequence_pk", "nucleotideSequenceID", "sequence"), Set.of("nucleotideSequence_pk"));
    // as in 1.0, the protocol has a sequence field too
    DataPackageTableSchema protocol = table("molecular-protocol", "molecularProtocol_pk",
        List.of("molecularProtocol_pk", "molecularProtocolID", "target_gene", "pcr_primer_forward", "env_medium", "sequence"),
        Set.of("molecularProtocol_pk"));
    DataPackageTableSchema analysis = table("nucleotide-analysis", "nucleotideAnalysis_pk",
        List.of("nucleotideAnalysis_pk", "event_fk", "molecularProtocol_fk", "nucleotideSequence_fk", "materialEntity_fk",
            "readCount", "processedTotalReadCount"), Set.of("nucleotideAnalysis_pk", "molecularProtocol_fk"));
    analysis.setForeignKeys(List.of(fk("event_fk", "event", "event_pk"),
        fk("molecularProtocol_fk", "molecular-protocol", "molecularProtocol_pk"),
        fk("nucleotideSequence_fk", "nucleotide-sequence", "nucleotideSequence_pk"),
        fk("materialEntity_fk", "material", "materialEntity_pk")));
    DataPackageTableSchema survey = table("survey", "survey_pk",
        List.of("survey_pk", "surveyID", "event_fk", "sampleSizeValue", "sampleSizeUnit", "identifiedBy"),
        Set.of("survey_pk", "event_fk"));
    survey.setForeignKeys(List.of(fk("event_fk", "event", "event_pk")));
    return DataPackageSchema.builder().name("dwc-dp").version("1.0")
        .tableSchemas(Set.of(event, occurrence, agent, role, eventRole, material, materialRole, identification, survey,
            sequence, protocol, analysis))
        .build();
  }

  private static DataPackageTableSchema table(String name, String pk, List<String> fields, Set<String> required) {
    DataPackageTableSchema t = new DataPackageTableSchema();
    t.setName(name);
    t.setPrimaryKey(pk);
    List<DataPackageField> fs = new ArrayList<>();
    for (String f : fields) {
      DataPackageField field = new DataPackageField();
      field.setName(f);
      if (required.contains(f)) {
        DataPackageFieldConstraints c = new DataPackageFieldConstraints();
        c.setRequired(true);
        field.setConstraints(c);
      }
      fs.add(field);
    }
    t.setFields(fs);
    return t;
  }

  private static DataPackageTableSchemaForeignKey fk(String field, String table, String targetField) {
    DataPackageTableSchemaForeignKey fk = new DataPackageTableSchemaForeignKey();
    fk.setFields(field);
    DataPackageFieldReference ref = new DataPackageFieldReference();
    ref.setResource(table);
    ref.setFields(targetField);
    fk.setReference(ref);
    return fk;
  }
}
