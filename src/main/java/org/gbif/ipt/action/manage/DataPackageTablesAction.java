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
import org.gbif.ipt.model.DataPackageFieldMapping;
import org.gbif.ipt.model.DataPackageMapping;
import org.gbif.ipt.model.DataPackageRowMode;
import org.gbif.ipt.model.DataPackageSchema;
import org.gbif.ipt.model.DataPackageTableSchema;
import org.gbif.ipt.model.DataPackageTableSchemaForeignKey;
import org.gbif.ipt.model.DataPackageTableSchemaName;
import org.gbif.ipt.model.DataPackageValueKind;
import org.gbif.ipt.model.RecordFilter;
import org.gbif.ipt.model.Source;
import org.gbif.ipt.service.admin.DataPackageSchemaManager;
import org.gbif.ipt.service.admin.RegistrationManager;
import org.gbif.ipt.service.manage.ResourceManager;
import org.gbif.ipt.service.manage.SourceManager;
import org.gbif.ipt.struts2.RequirePost;
import org.gbif.ipt.struts2.SimpleTextProvider;
import org.gbif.ipt.task.DataPackageRowBuilder;
import org.gbif.utils.file.ClosableReportingIterator;

import jakarta.inject.Inject;
import java.io.Serial;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.math.NumberUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import lombok.Getter;

/**
 * "Split into tables" (reached from "Map tables"): suggests DwC-DP mappings of one flat source, one per table, from
 * what's in the data, and creates the ones the user ticks. Each is an ordinary data package mapping: its rows are made
 * by a rule ({@link DataPackageRowMode}) and its keys and links by generated values ({@link DataPackageValueKind}).
 */
public class DataPackageTablesAction extends ManagerBaseAction {

  @Serial
  private static final long serialVersionUID = 2793162873912405881L;

  private static final Logger LOG = LogManager.getLogger(DataPackageTablesAction.class);

  // rows shown per suggestion
  private static final int PREVIEW_ROWS = 3;
  // how many rows the suggestions read
  static final int SAMPLE_ROWS = 10_000;

  static final String OCCURRENCE = "occurrence";
  static final String EVENT = "event";
  static final String AGENT = "agent";
  static final String OCCURRENCE_AGENT_ROLE = "occurrence-agent-role";
  static final String EVENT_AGENT_ROLE = "event-agent-role";
  static final String IDENTIFICATION = "identification";
  static final String MATERIAL = "material";
  static final String MATERIAL_AGENT_ROLE = "material-agent-role";
  static final String SURVEY = "survey";
  static final String NUCLEOTIDE_SEQUENCE = "nucleotide-sequence";
  static final String MOLECULAR_PROTOCOL = "molecular-protocol";
  static final String NUCLEOTIDE_ANALYSIS = "nucleotide-analysis";
  // the "Link the existing identifications" choice, ticked like a suggestion
  static final String LINK_IDENTIFICATION = "link-identification";
  static final String MATERIAL_SAMPLE_ID = "materialSampleID";
  static final String RECORDED_BY = "recordedBy";
  // DwC-DP 1.0 links an event to its parent by key; the schema gives parentEvent_fk as a version of dwc:parentEventID
  static final String PARENT_EVENT_ID = "parentEventID";
  static final String PARENT_EVENT_FK = "parentEvent_fk";

  // DwC agent-name terms, the role of the person in each, and the term with their IDs in the same order
  private static final Map<String, String> NAME_COLUMNS = new LinkedHashMap<>();
  private static final Map<String, String> ID_COLUMNS = new LinkedHashMap<>();

  static {
    NAME_COLUMNS.put(RECORDED_BY, "recorder");
    NAME_COLUMNS.put("identifiedBy", "identifier");
    ID_COLUMNS.put(RECORDED_BY, "recordedByID");
    ID_COLUMNS.put("identifiedBy", "identifiedByID");
  }

  // a source with one of these columns describes specimens: each row is also a material
  private static final List<String> MATERIAL_TERMS = List.of("materialEntityID", "catalogNumber");
  // the material key when there's no materialEntityID, from the ones present, e.g. "NHMD:INV:12345"
  private static final List<String> MATERIAL_KEY_TERMS = List.of("institutionCode", "collectionCode", "catalogNumber");

  // the date and place terms an event key is made from when there's no eventID, best first
  private static final List<List<String>> DATE_TERMS = List.of(List.of("eventDate"), List.of("year", "month", "day"),
      List.of("verbatimEventDate"));
  private static final List<List<String>> PLACE_TERMS = List.of(List.of("locationID"),
      List.of("decimalLatitude", "decimalLongitude"), List.of("locality"), List.of("verbatimLocality"));

  // the sequence column: DNA_sequence of the DNA derived data extension, which defines it as dwc:sequence
  private static final List<String> SEQUENCE_TERMS = List.of("DNA_sequence", "sequence");
  // DNA derived data gives read counts as an organism quantity, and the sample's total reads as its size, in this unit
  private static final String DNA_READS = "DNA sequence reads";
  // the columns a DNA file has to say what its rows belong to, besides the occurrenceID
  private static final List<String> DNA_LINK_TERMS = List.of("eventID", MATERIAL_SAMPLE_ID);

  private static final Pattern PLACEHOLDER = Pattern.compile("\\{([^{}]+)}");
  // between the columns of a code's text: spaces alone are trimmed and merged, so "COI" with an empty column after it
  // would be the same text as "COI" after an empty column before it
  private static final String CODE_SEPARATOR = " | ";

  private final DataPackageSchemaManager schemaManager;
  private final SourceManager sourceManager;

  @Getter
  private Source source;
  @Getter
  private DataPackageSchema dataPackageSchema;
  @Getter
  private List<String> columns = new ArrayList<>();
  @Getter
  private int sampleRows;
  // source columns no suggested table reads: their data isn't published unless mapped by hand
  @Getter
  private List<String> unusedColumns = new ArrayList<>();
  @Getter
  private final List<Suggestion> suggestions = new ArrayList<>();
  // why there are no suggestions, a text key
  @Getter
  private String unavailable;
  // DNA data only: another source's identification mapping that can link to the analyses, by its occurrenceID column
  @Getter
  private DataPackageMapping identificationToLink;
  private String identificationToLinkColumn;

  /**
   * A required field the source doesn't have, which the user fills in with one value for every row.
   */
  @Getter
  public static class Ask {
    private final String field;
    private final String value;

    Ask(String field, String value) {
      this.field = field;
      this.value = value;
    }
  }

  /**
   * A suggested mapping, with why it's suggested and how many rows it makes from the rows read.
   */
  @Getter
  public static class Suggestion {
    private final String id;
    private final DataPackageMapping mapping;
    private boolean checked;
    // already mapped the same way from this source: unticked, so a second run doesn't add a copy
    private boolean existing;
    private final String whyKey;
    private final String[] whyParams;
    private final List<String> warnings = new ArrayList<>();
    private final List<Ask> asks = new ArrayList<>();
    // fields given a fixed value because of the data (occurrenceStatus "detected"), with the column that shows why
    private final Map<String, String> filledFromData = new LinkedHashMap<>();
    private int rows;
    // parent events that aren't events of the rows read, so parentEvent_fk isn't mapped: some of them, comma separated
    private String parentMissing;
    // the first rows it makes from the rows read, to show what the table looks like
    private final List<String> previewFields = new ArrayList<>();
    private final List<String[]> preview = new ArrayList<>();
    private String role;
    // notes and warnings in words: a text key, then its parameters
    private final List<String[]> notes = new ArrayList<>();
    private final List<String[]> cautions = new ArrayList<>();

    Suggestion(String id, DataPackageMapping mapping, boolean checked, String whyKey, String... whyParams) {
      this.id = id;
      this.mapping = mapping;
      this.checked = checked;
      this.whyKey = whyKey;
      this.whyParams = whyParams;
    }

    public String getTable() {
      return mapping.getDataPackageTableSchemaName().getName();
    }
  }

  @Inject
  public DataPackageTablesAction(
      SimpleTextProvider textProvider,
      AppConfig cfg,
      RegistrationManager registrationManager,
      ResourceManager resourceManager,
      DataPackageSchemaManager schemaManager,
      SourceManager sourceManager) {
    super(textProvider, cfg, registrationManager, resourceManager);
    this.schemaManager = schemaManager;
    this.sourceManager = sourceManager;
  }

  @Override
  public void prepare() {
    super.prepare();
    if (resource == null) {
      return;
    }
    String name = StringUtils.trimToNull(req.getParameter("source"));
    source = name == null ? null : resource.getSource(name);
    if (source == null) {
      notFound("manage.404.source.title", "manage.404.source.body", resource.getShortname(), StringUtils.defaultString(name));
      return;
    }
    dataPackageSchema = resource.getDataPackageIdentifier() == null ? null : schemaManager.get(resource.getDataPackageIdentifier());
    suggest();
    markExisting();
    checkDnaLinks();
  }

  /**
   * Reads the first rows of the source and suggests the mappings.
   */
  void suggest() {
    suggestions.clear();
    if (dataPackageSchema == null || dataPackageSchema.tableSchemaByName(OCCURRENCE) == null) {
      unavailable = "manage.tables.unavailable.schema";
      return;
    }
    if (!source.isReadable()) {
      unavailable = "manage.tables.unavailable.source";
      return;
    }
    columns = sourceManager.columns(source);
    List<String[]> sample = read();
    sampleRows = sample.size();
    suggestions.addAll(suggest(dataPackageSchema, source, columns, sample));
    if (suggestions.isEmpty()) {
      unavailable = "manage.tables.unavailable.noRowKey";
    }
    unusedColumns = unused(columns, suggestions.stream().map(Suggestion::getMapping).toList());
  }

  /**
   * @return the columns none of the mappings reads: by its column, its list columns or a template
   */
  static List<String> unused(List<String> columns, List<DataPackageMapping> mappings) {
    Set<String> used = new HashSet<>();
    for (DataPackageMapping m : mappings) {
      if (m.getSplitColumns() != null) {
        m.getSplitColumns().stream().filter(c -> c != null && c >= 0 && c < columns.size()).forEach(c -> used.add(columns.get(c)));
      }
      for (DataPackageFieldMapping fm : m.getFields()) {
        if (fm.getIndex() != null && fm.getIndex() >= 0 && fm.getIndex() < columns.size()) {
          used.add(columns.get(fm.getIndex()));
        }
        if (fm.getPairColumns() != null) {
          fm.getPairColumns().stream().filter(c -> c != null && c >= 0 && c < columns.size())
              .forEach(c -> used.add(columns.get(c)));
        }
        if ((fm.getValueKind() == DataPackageValueKind.TEMPLATE || fm.getValueKind() == DataPackageValueKind.CODE)
            && fm.getTemplate() != null) {
          Matcher matcher = PLACEHOLDER.matcher(fm.getTemplate());
          while (matcher.find()) {
            used.add(matcher.group(1));
          }
        }
      }
    }
    return columns.stream().filter(c -> StringUtils.isNotBlank(c) && !used.contains(c)).toList();
  }

  /**
   * @return the intro text key: the source read as one row per occurrence, without occurrences per event, and without
   * events too per specimen
   */
  public String getIntroKey() {
    if (suggestions.isEmpty() || suggestions.stream().anyMatch(s -> OCCURRENCE.equals(s.getId()))) {
      return "manage.tables.intro";
    }
    if (suggestions.stream().anyMatch(s -> NUCLEOTIDE_ANALYSIS.equals(s.getId()))) {
      return "manage.tables.intro.dna";
    }
    boolean specimenRows = suggestions.stream()
        .anyMatch(s -> MATERIAL.equals(s.getId()) && s.getWhyKey().startsWith("manage.tables.why.material.rows"));
    return specimenRows
        ? "manage.tables.intro.material" : "manage.tables.intro.event";
  }

  private List<String[]> read() {
    List<String[]> sample = new ArrayList<>();
    try (ClosableReportingIterator<String[]> iter = sourceManager.rowIterator(source)) {
      while (iter.hasNext() && sample.size() < SAMPLE_ROWS) {
        String[] in = iter.next();
        if (in != null && in.length > 0 && !iter.hasRowError()) {
          sample.add(in);
        }
      }
    } catch (Exception e) {
      LOG.warn("Couldn't read source {} for the table suggestions: {}", source.getName(), e.getMessage());
    }
    return sample;
  }

  /**
   * The suggestions for a flat source: rules taken from the data only. Package visible for tests.
   */
  static List<Suggestion> suggest(DataPackageSchema schema, Source source, List<String> columns, List<String[]> sample) {
    List<Suggestion> result = new ArrayList<>();
    DataPackageTableSchema occTable = schema.tableSchemaByName(OCCURRENCE);
    DataPackageTableSchema eventTable = schema.tableSchemaByName(EVENT);
    DataPackageTableSchema agentTable = schema.tableSchemaByName(AGENT);
    DataPackageTableSchema roleTable = schema.tableSchemaByName(OCCURRENCE_AGENT_ROLE);
    DataPackageTableSchema eventRoleTable = schema.tableSchemaByName(EVENT_AGENT_ROLE);
    DataPackageTableSchema identificationTable = schema.tableSchemaByName(IDENTIFICATION);
    DataPackageTableSchema materialTable = schema.tableSchemaByName(MATERIAL);
    DataPackageTableSchema materialRoleTable = schema.tableSchemaByName(MATERIAL_AGENT_ROLE);
    DataPackageTableSchema surveyTable = schema.tableSchemaByName(SURVEY);

    // each row is an occurrence; without an occurrenceID part of an event; without an eventID too a specimen, keyed by
    // its materialEntityID or catalogue number. The key of the row's own record must come from the data, a made-up one
    // would change when the data is corrected
    int occCol = occTable == null ? -1 : column(columns, "occurrenceID");
    int eventCol = column(columns, "eventID");
    boolean withOcc = occCol >= 0;
    boolean specimens = materialTable != null && MATERIAL_TERMS.stream().anyMatch(t -> column(columns, t) >= 0);
    boolean materialRows = !withOcc && eventCol < 0 && specimens;
    // a materialSampleID without specimen keys: a sample several rows share, e.g. the bulk sample a DNA analysis
    // found many taxa in
    int sampleCol = column(columns, MATERIAL_SAMPLE_ID);
    boolean samples = materialTable != null && !specimens && sampleCol >= 0;
    // DNA sequences of occurrences: their own tables. A file with nothing else, like a DNA derived data extension file,
    // only gets those: its occurrences come from another source
    int seqCol = sequenceColumn(columns);
    boolean dna = withOcc && seqCol >= 0 && !withSequence(sample, seqCol).isEmpty()
        && schema.tableSchemaByName(NUCLEOTIDE_SEQUENCE) != null
        && schema.tableSchemaByName(MOLECULAR_PROTOCOL) != null && schema.tableSchemaByName(NUCLEOTIDE_ANALYSIS) != null;
    if (dna && isDnaOnly(schema, columns, occCol, seqCol)) {
      result.addAll(dnaOnly(schema, source, columns, sample, occCol, seqCol));
      countRows(result, columns, sample);
      return result;
    }
    if (!withOcc && !materialRows && (eventTable == null || eventCol < 0)) {
      return result;
    }
    // without occurrences the specimens' people are linked to the material
    boolean peopleOnMaterial = !withOcc && specimens && materialRoleTable != null;
    Map<String, Integer> nameCols = new LinkedHashMap<>();
    for (String term : NAME_COLUMNS.keySet()) {
      int c = column(columns, term);
      // without occurrences or specimens only the recorders have something to be linked to: the event
      if (c >= 0 && (withOcc || peopleOnMaterial || RECORDED_BY.equals(term))) {
        nameCols.put(term, c);
      }
    }
    // the people's IDs, in lists matching the names: recordedByID for recordedBy
    Map<String, Integer> idCols = new LinkedHashMap<>();
    for (String term : nameCols.keySet()) {
      int c = column(columns, ID_COLUMNS.get(term));
      if (c >= 0) {
        idCols.put(term, c);
      }
    }
    Set<Integer> peopleCols = new HashSet<>(nameCols.values());
    peopleCols.addAll(idCols.values());

    // the event key: the eventID column, otherwise the date and place columns (one event per date and place),
    // otherwise none (every row in one event)
    List<Integer> eventKeyCols = eventCol >= 0 ? List.of(eventCol) : dateAndPlace(columns);
    // an occurrence needs its event, a specimen doesn't: specimens without a date or place get none
    boolean withEvent = eventTable != null && !(materialRows && eventKeyCols.isEmpty());

    // event: the columns with one value inside every event go there; the ones that differ stay out
    Set<Integer> eventCols = new LinkedHashSet<>();
    Map<String, List<String>> varying = new LinkedHashMap<>();
    Map<String, List<String[]>> groups = new LinkedHashMap<>();
    if (withEvent) {
      Set<String> eventFields = fieldNames(eventTable);
      groups.putAll(groups(sample, eventKeyCols));
      for (int c = 0; c < columns.size(); c++) {
        if (c == occCol || c == eventCol || !matchesField(columns.get(c), eventFields)) {
          continue;
        }
        List<String> differ = differInside(groups, c);
        if (differ.isEmpty()) {
          eventCols.add(c);
        } else if (!peopleCols.contains(c)) {
          // people that differ inside an event aren't lost: they're linked to each occurrence instead (roles below)
          varying.put(columns.get(c), differ);
        }
      }
    }
    // in DwC-DP 1.0 the recorders belong to the event: there when they're the same inside every event
    Integer recordedByCol = nameCols.get(RECORDED_BY);
    List<String> recordersDiffer = recordedByCol == null || !withEvent ? List.of() : differInside(groups, recordedByCol);
    // without occurrences they're on the event even when they differ inside it: each name and event once
    boolean recordersOnEvent = recordedByCol != null && withEvent && eventRoleTable != null
        && (eventCols.contains(recordedByCol) || !withOcc);
    if (!recordersOnEvent) {
      // recorders per occurrence: their names and IDs don't go to the event
      eventCols.remove(recordedByCol);
      eventCols.remove(idCols.get(RECORDED_BY));
    }

    // occurrence: one per row
    DataPackageMapping occ = withOcc ? mapping(schema, source, occTable) : null;
    if (withOcc) {
      List<String> occColumns = new ArrayList<>(columns);
      for (Integer c : eventCols) {
        occColumns.set(c, "");
      }
      if (withEvent && eventCol >= 0) {
        occColumns.set(eventCol, "");
      }
      DataPackageMappingAction.automap(occ.getFields(), occColumns);
      setColumn(occ, occTable.getPrimaryKey(), occCol);
      if (withEvent) {
        setKind(occ, foreignKeyTo(occTable, EVENT), DataPackageValueKind.LINK);
      }
      Suggestion occS = new Suggestion(OCCURRENCE, occ, true, "manage.tables.why.occurrence",
          columns.get(occCol));
      fillFromData(occS, sample, columns);
      addAsks(occS);
      result.add(occS);
    }

    if (withEvent) {
      DataPackageMapping ev = mapping(schema, source, eventTable);
      ev.setRowMode(DataPackageRowMode.DISTINCT);
      ev.setMergeKey(eventTable.getPrimaryKey());
      List<String> evColumns = new ArrayList<>();
      for (int c = 0; c < columns.size(); c++) {
        evColumns.add(eventCols.contains(c) || c == eventCol ? columns.get(c) : "");
      }
      DataPackageMappingAction.automap(ev.getFields(), evColumns);
      List<String> evNames = eventCols.stream().map(columns::get).toList();
      String inside = evNames.isEmpty() ? "-" : String.join(", ", evNames);
      DataPackageFieldMapping evPk = ev.getField(eventTable.getPrimaryKey());
      Suggestion evS;
      if (eventCol >= 0) {
        setColumn(ev, eventTable.getPrimaryKey(), eventCol);
        evS = new Suggestion(EVENT, ev, true, withOcc ? "manage.tables.why.event" : "manage.tables.why.event.rows",
            columns.get(eventCol), inside);
      } else if (!eventKeyCols.isEmpty()) {
        // a readable key from the date and place, e.g. "2024-07-01 Ystad"; occurrence links with the same rule
        if (evPk != null) {
          evPk.setIndex(null);
          evPk.setValueKind(DataPackageValueKind.TEMPLATE);
          evPk.setTemplate(eventKeyCols.stream().map(c -> "{" + columns.get(c) + "}").collect(Collectors.joining(" ")));
        }
        evS = new Suggestion(EVENT, ev, true, "manage.tables.why.event.made",
            String.join(", ", eventKeyCols.stream().map(columns::get).toList()), inside);
      } else {
        // nothing to tell events apart: every row in one event, its ID asked for (the source name until then)
        if (evPk != null) {
          evPk.setIndex(null);
          evPk.setDefaultValue(source.getName());
        }
        evS = new Suggestion(EVENT, ev, true, "manage.tables.why.event.one", inside);
        evS.getAsks().add(new Ask(eventTable.getPrimaryKey(), source.getName()));
      }
      if (eventCol >= 0) {
        evS.parentMissing = linkParentEvent(ev, sample, columns, eventCol, groups, varying);
      }
      varying.forEach((col, keys) -> evS.getWarnings().add(col + "|" + String.join(", ", keys.subList(0, Math.min(3, keys.size())))));
      addAsks(evS);
      result.add(evS);
    }

    if (agentTable != null && !nameCols.isEmpty()) {
      String separator = separator(sample, nameCols.values());
      DataPackageMapping ag = mapping(schema, source, agentTable);
      ag.setRowMode(DataPackageRowMode.ITEMS);
      ag.setSplitColumns(new ArrayList<>(nameCols.values()));
      ag.setSeparator(DataPackageRowBuilder.DEFAULT_SEPARATOR.equals(separator) ? null : separator);
      ag.setMergeKey(agentTable.getPrimaryKey());
      setKind(ag, agentTable.getPrimaryKey(), DataPackageValueKind.ID);
      setKind(ag, "preferredAgentName", DataPackageValueKind.ITEM);
      DataPackageFieldMapping agentId = ag.getField("agentID");
      boolean withIds = agentId != null && !idCols.isEmpty();
      if (withIds) {
        // the ID at the same place as the name: recordedByID for recordedBy, identifiedByID for identifiedBy
        setKind(ag, "agentID", DataPackageValueKind.PAIRED);
        agentId.setPairColumns(nameCols.keySet().stream().map(idCols::get).toList());
      }
      Suggestion agS = new Suggestion(AGENT, ag, true, withIds ? "manage.tables.why.agent.ids" : "manage.tables.why.agent",
          String.join(", ", nameCols.keySet().stream().map(t -> columns.get(nameCols.get(t))).toList()), separator,
          String.join(", ", idCols.values().stream().map(columns::get).toList()));
      addAsks(agS);
      result.add(agS);

      // a role row per name: recorders on the event when they're the same inside every event, otherwise per occurrence;
      // without occurrences the specimen's people, and its recorders when there's no event, on the material
      for (Map.Entry<String, Integer> e : nameCols.entrySet()) {
        boolean onEvent = recordersOnEvent && RECORDED_BY.equals(e.getKey());
        boolean onMaterial = !onEvent && peopleOnMaterial;
        DataPackageTableSchema table = onEvent ? eventRoleTable
            : onMaterial ? materialRoleTable
            : withOcc ? roleTable : null;
        if (table == null) {
          continue;
        }
        String roleName = NAME_COLUMNS.get(e.getKey());
        DataPackageMapping role = mapping(schema, source, table);
        role.setRowMode(DataPackageRowMode.ITEMS);
        role.setSplitColumns(List.of(e.getValue()));
        role.setSeparator(ag.getSeparator());
        String linkedTo = onEvent ? EVENT : onMaterial ? MATERIAL : OCCURRENCE;
        setKind(role, foreignKeyTo(table, linkedTo), DataPackageValueKind.LINK);
        setKind(role, foreignKeyTo(table, AGENT), DataPackageValueKind.LINK);
        setDefault(role, "agentRole", roleName);
        setKind(role, "agentRoleOrder", DataPackageValueKind.POSITION);
        String id = table.getName() + "-" + e.getKey();
        Suggestion roleS;
        if (onMaterial) {
          roleS = new Suggestion(id, role, true, "manage.tables.why.role.material", columns.get(e.getValue()),
              roleName);
        } else if (onEvent && recordersDiffer.isEmpty()) {
          // every occurrence of the event repeats its recorders: each row once
          role.setMergeKey(DataPackageMapping.WHOLE_ROW);
          roleS = new Suggestion(id, role, true, "manage.tables.why.role.event", columns.get(e.getValue()), roleName);
        } else if (onEvent) {
          role.setMergeKey(DataPackageMapping.WHOLE_ROW);
          roleS = new Suggestion(id, role, true, "manage.tables.why.role.event.rows", columns.get(e.getValue()), roleName);
        } else if (RECORDED_BY.equals(e.getKey()) && !recordersDiffer.isEmpty()) {
          roleS = new Suggestion(id, role, true, "manage.tables.why.role.varies", columns.get(e.getValue()), roleName,
              String.join(", ", recordersDiffer.subList(0, Math.min(3, recordersDiffer.size()))));
        } else {
          roleS = new Suggestion(id, role, true, "manage.tables.why.role", columns.get(e.getValue()), roleName);
        }
        roleS.role = roleName;
        addAsks(roleS);
        result.add(roleS);
      }
    }

    // material: each row is also a specimen when there's a materialEntityID or catalogNumber
    int materialIdCol = column(columns, "materialEntityID");
    List<Integer> keyCols = MATERIAL_KEY_TERMS.stream().map(t -> column(columns, t)).filter(c -> c >= 0).toList();
    String materialKey = null;
    if (specimens) {
      DataPackageMapping mat = mapping(schema, source, materialTable);
      // the columns occurrence and event don't take: the identification stays with the occurrence, if there is one
      Set<Integer> taken = taken(occ, occCol, eventCol, eventCols);
      List<String> matColumns = new ArrayList<>();
      for (int c = 0; c < columns.size(); c++) {
        matColumns.add(taken.contains(c) && c != materialIdCol ? "" : columns.get(c));
      }
      DataPackageMappingAction.automap(mat.getFields(), matColumns);
      String key;
      if (materialIdCol >= 0) {
        setColumn(mat, materialTable.getPrimaryKey(), materialIdCol);
        key = columns.get(materialIdCol);
      } else {
        DataPackageFieldMapping pk = mat.getField(materialTable.getPrimaryKey());
        key = keyCols.stream().map(c -> "{" + columns.get(c) + "}").collect(Collectors.joining(":"));
        if (pk != null) {
          pk.setIndex(null);
          pk.setValueKind(DataPackageValueKind.TEMPLATE);
          pk.setTemplate(key);
        }
      }
      if (withOcc) {
        setKind(mat, foreignKeyTo(materialTable, OCCURRENCE), DataPackageValueKind.LINK);
      }
      if (withEvent) {
        setKind(mat, foreignKeyTo(materialTable, EVENT), DataPackageValueKind.LINK);
      }
      String why = withOcc ? "manage.tables.why.material" : !materialRows ? "manage.tables.why.material.event"
          : withEvent ? "manage.tables.why.material.rows" : "manage.tables.why.material.rows.noEvent";
      Suggestion matS = new Suggestion(MATERIAL, mat, true, why,
          String.join(", ", MATERIAL_TERMS.stream().filter(t -> column(columns, t) >= 0).toList()), key);
      addAsks(matS);
      result.add(matS);
      // as a template: the column in braces, or the key template itself
      materialKey = materialIdCol >= 0 ? "{" + key + "}" : key;
    } else if (samples) {
      // one material per sample, with the columns that are the same inside every sample and that occurrence and
      // event don't take (the identification differs from row to row and stays with the occurrence)
      Map<String, List<String[]>> sampleGroups = groups(sample, List.of(sampleCol));
      Set<Integer> taken = taken(occ, occCol, eventCol, eventCols);
      Set<String> materialFields = fieldNames(materialTable);
      List<String> matColumns = new ArrayList<>();
      List<String> inside = new ArrayList<>();
      for (int c = 0; c < columns.size(); c++) {
        boolean use = c != sampleCol && !taken.contains(c) && matchesField(columns.get(c), materialFields)
            && differInside(sampleGroups, c).isEmpty();
        matColumns.add(use ? columns.get(c) : "");
        if (use) {
          inside.add(columns.get(c));
        }
      }
      DataPackageMapping mat = mapping(schema, source, materialTable);
      DataPackageMappingAction.automap(mat.getFields(), matColumns);
      mat.setRowMode(DataPackageRowMode.DISTINCT);
      mat.setMergeKey(materialTable.getPrimaryKey());
      setColumn(mat, materialTable.getPrimaryKey(), sampleCol);
      setColumn(mat, "materialEntityID", sampleCol);
      // linked to its event when it has one: merging would keep the first row's event of a sample taken in several
      boolean oneEvent = eventKeyCols.stream().allMatch(c -> differInside(sampleGroups, c).isEmpty());
      if (withEvent && oneEvent) {
        setKind(mat, foreignKeyTo(materialTable, EVENT), DataPackageValueKind.LINK);
      }
      Suggestion matS = new Suggestion(MATERIAL, mat, true,
          oneEvent ? "manage.tables.why.material.sample" : "manage.tables.why.material.sample.events",
          columns.get(sampleCol), inside.isEmpty() ? "-" : String.join(", ", inside));
      addAsks(matS);
      result.add(matS);
    }

    // the identification history: of the occurrence, or of the specimen when the rows are specimens
    String idOf = withOcc ? "{" + columns.get(occCol) + "}" : materialRows ? materialKey : null;
    if (identificationTable != null && idOf != null) {
      DataPackageMapping id = mapping(schema, source, identificationTable);
      // the row's own key column isn't automapped: the identification links to its row instead
      List<String> idColumns = new ArrayList<>(columns);
      int anchorCol = withOcc ? occCol : materialIdCol;
      if (anchorCol >= 0) {
        idColumns.set(anchorCol, "");
      }
      DataPackageMappingAction.automap(id.getFields(), idColumns);
      DataPackageFieldMapping pk = id.getField(identificationTable.getPrimaryKey());
      if (pk != null) {
        pk.setIndex(null);
        pk.setValueKind(DataPackageValueKind.TEMPLATE);
        pk.setTemplate(idOf + "-id");
      }
      setKind(id, foreignKeyTo(identificationTable, withOcc ? OCCURRENCE : MATERIAL), DataPackageValueKind.LINK);
      // with samples it's what says which sample each occurrence was found in: ticked
      boolean ofSample = withOcc && samples;
      if (ofSample) {
        setKind(id, foreignKeyTo(identificationTable, MATERIAL), DataPackageValueKind.LINK);
      }
      // with DNA it's what links the occurrence to the analysis and sequence it was identified from: ticked
      if (dna) {
        setKind(id, foreignKeyTo(identificationTable, NUCLEOTIDE_ANALYSIS), DataPackageValueKind.LINK);
        setKind(id, foreignKeyTo(identificationTable, NUCLEOTIDE_SEQUENCE), DataPackageValueKind.LINK);
      }
      Suggestion idS = dna
          ? new Suggestion(IDENTIFICATION, id, true, "manage.tables.why.identification.dna")
          : ofSample
          ? new Suggestion(IDENTIFICATION, id, true, "manage.tables.why.identification.sample", columns.get(sampleCol))
          : new Suggestion(IDENTIFICATION, id, false,
              withOcc ? "manage.tables.why.identification" : "manage.tables.why.identification.material");
      addAsks(idS);
      result.add(idS);
    }

    // survey: one per event, with the survey columns that are the same inside every event and that the other tables
    // don't take, e.g. sampleSizeValue
    if (surveyTable != null && withEvent) {
      Set<Integer> taken = taken(occ, occCol, eventCol, eventCols);
      result.stream().filter(sg -> MATERIAL.equals(sg.getId())).findFirst().ifPresent(sg -> sg.getMapping().getFields()
          .stream().map(DataPackageFieldMapping::getIndex).filter(Objects::nonNull).forEach(taken::add));
      Set<String> surveyFields = fieldNames(surveyTable);
      List<String> svColumns = new ArrayList<>();
      List<String> inside = new ArrayList<>();
      for (int c = 0; c < columns.size(); c++) {
        boolean use = !taken.contains(c) && !peopleCols.contains(c) && matchesField(columns.get(c), surveyFields)
            && differInside(groups, c).isEmpty();
        svColumns.add(use ? columns.get(c) : "");
        if (use) {
          inside.add(columns.get(c));
        }
      }
      if (!inside.isEmpty()) {
        DataPackageMapping sv = mapping(schema, source, surveyTable);
        DataPackageMappingAction.automap(sv.getFields(), svColumns);
        sv.setRowMode(DataPackageRowMode.DISTINCT);
        sv.setMergeKey(surveyTable.getPrimaryKey());
        // the event's key: one survey per event
        DataPackageFieldMapping svPk = sv.getField(surveyTable.getPrimaryKey());
        DataPackageFieldMapping evPk = result.stream().filter(sg -> EVENT.equals(sg.getId())).findFirst()
            .map(sg -> sg.getMapping().getField(eventTable.getPrimaryKey())).orElse(null);
        if (svPk != null && evPk != null) {
          svPk.setIndex(evPk.getIndex());
          svPk.setValueKind(evPk.getValueKind());
          svPk.setTemplate(evPk.getTemplate());
          svPk.setDefaultValue(evPk.getDefaultValue());
        }
        setKind(sv, foreignKeyTo(surveyTable, EVENT), DataPackageValueKind.LINK);
        Suggestion svS = new Suggestion(SURVEY, sv, true, "manage.tables.why.survey", String.join(", ", inside));
        addAsks(svS);
        result.add(svS);
      }
    }

    // the DNA tables, from the columns the other tables don't take
    if (dna) {
      List<String> unused = unused(columns, result.stream().map(Suggestion::getMapping).toList());
      Set<Integer> taken = new HashSet<>();
      for (int c = 0; c < columns.size(); c++) {
        if (StringUtils.isNotBlank(columns.get(c)) && !unused.contains(columns.get(c))) {
          taken.add(c);
        }
      }
      List<Suggestion> dnaTables = dnaTables(schema, source, columns, sample, occCol, seqCol, taken);
      DataPackageMapping an = dnaTables.get(dnaTables.size() - 1).getMapping();
      DataPackageTableSchema anTable = an.getTableSchema();
      if (withEvent) {
        setKind(an, foreignKeyTo(anTable, EVENT), DataPackageValueKind.LINK);
      }
      if (result.stream().anyMatch(sg -> MATERIAL.equals(sg.getId()))) {
        setKind(an, foreignKeyTo(anTable, MATERIAL), DataPackageValueKind.LINK);
      }
      linkReadCounts(an, columns, withSequence(sample, seqCol));
      // the identification of a row without a sequence would point to an analysis that isn't made: only rows with one,
      // the other occurrences keep their names in the occurrence table
      Suggestion idS = result.stream().filter(sg -> IDENTIFICATION.equals(sg.getId())).findFirst().orElse(null);
      if (idS != null && withSequence(sample, seqCol).size() < sample.size()) {
        onlyWithSequence(idS, seqCol, columns.get(seqCol), "manage.tables.note.identification.dnaRows");
      }
      result.addAll(dnaTables);
    }

    countRows(result, columns, sample);
    return result;
  }

  /**
   * Counts the rows each suggestion makes from the rows read.
   */
  private static void countRows(List<Suggestion> result, List<String> columns, List<String[]> sample) {
    List<DataPackageMapping> all = result.stream().map(Suggestion::getMapping).toList();
    for (Suggestion s : result) {
      s.rows = countRows(s, all, columns, sample);
    }
  }

  /**
   * @return the sequence column: DNA_sequence or sequence, -1 if none
   */
  static int sequenceColumn(List<String> columns) {
    return SEQUENCE_TERMS.stream().map(t -> column(columns, t)).filter(c -> c >= 0).findFirst().orElse(-1);
  }

  /**
   * @return true when the source has DNA data only: besides the occurrenceID and the sequence, columns of the DNA
   * tables, an eventID or materialSampleID to link to, and columns no table has, but nothing of the occurrence, its
   * event, identification or material
   */
  static boolean isDnaOnly(DataPackageSchema schema, List<String> columns, int occCol, int seqCol) {
    Set<String> dnaFields = new HashSet<>();
    for (String t : List.of(NUCLEOTIDE_SEQUENCE, MOLECULAR_PROTOCOL, NUCLEOTIDE_ANALYSIS)) {
      dnaFields.addAll(fieldNames(schema.tableSchemaByName(t)));
    }
    Set<String> otherFields = new HashSet<>();
    for (String t : List.of(OCCURRENCE, EVENT, IDENTIFICATION, MATERIAL)) {
      DataPackageTableSchema table = schema.tableSchemaByName(t);
      if (table != null) {
        otherFields.addAll(fieldNames(table));
      }
    }
    for (int c = 0; c < columns.size(); c++) {
      String name = columns.get(c);
      if (c == occCol || c == seqCol || matchesField(name, dnaFields)
          || DNA_LINK_TERMS.stream().anyMatch(t -> column(List.of(StringUtils.defaultString(name)), t) == 0)) {
        continue;
      }
      if (matchesField(name, otherFields)) {
        return false;
      }
    }
    return true;
  }

  /**
   * The DNA tables of rows with a sequence: the sequence, written once however many rows have it; the protocol it was
   * found with, one per different protocol; and the analysis linking the two, one per row and keyed by the
   * occurrenceID, so a mapping of the occurrences from another source can link to it with the same rule. The analysis
   * is last.
   *
   * @param taken the columns other tables take: not read for the protocol
   */
  private static List<Suggestion> dnaTables(DataPackageSchema schema, Source source, List<String> columns,
                                            List<String[]> sample, int occCol, int seqCol, Set<Integer> taken) {
    List<Suggestion> result = new ArrayList<>();
    DataPackageTableSchema seqTable = schema.tableSchemaByName(NUCLEOTIDE_SEQUENCE);
    DataPackageTableSchema protoTable = schema.tableSchemaByName(MOLECULAR_PROTOCOL);
    DataPackageTableSchema anTable = schema.tableSchemaByName(NUCLEOTIDE_ANALYSIS);
    String occ = columns.get(occCol);
    String seq = columns.get(seqCol);
    List<String[]> dnaRows = withSequence(sample, seqCol);
    boolean someWithout = dnaRows.size() < sample.size();

    // nucleotide-sequence: one per different sequence, keyed by a code made from it
    DataPackageMapping sq = mapping(schema, source, seqTable);
    sq.setRowMode(DataPackageRowMode.DISTINCT);
    sq.setMergeKey(seqTable.getPrimaryKey());
    DataPackageFieldMapping sqPk = sq.getField(seqTable.getPrimaryKey());
    if (sqPk != null) {
      sqPk.setIndex(seqCol);
      sqPk.setValueKind(DataPackageValueKind.ID);
    }
    setColumn(sq, "sequence", seqCol);
    Suggestion sqS = new Suggestion(NUCLEOTIDE_SEQUENCE, sq, true, "manage.tables.why.sequence", seq);
    addAsks(sqS);
    result.add(sqS);

    // molecular-protocol: the protocol columns, one row per different set of their values. Keyed by a
    // molecularProtocolID column, otherwise by a code made from them; without any, one protocol for every row
    Set<String> protoFields = fieldNames(protoTable);
    int protoIdCol = column(columns, "molecularProtocolID");
    List<Integer> protoCols = new ArrayList<>();
    for (int c = 0; c < columns.size(); c++) {
      if (c != occCol && c != seqCol && c != protoIdCol && !taken.contains(c) && matchesField(columns.get(c), protoFields)) {
        protoCols.add(c);
      }
    }
    DataPackageMapping pr = mapping(schema, source, protoTable);
    List<String> prColumns = new ArrayList<>();
    for (int c = 0; c < columns.size(); c++) {
      prColumns.add(protoCols.contains(c) ? columns.get(c) : "");
    }
    DataPackageMappingAction.automap(pr.getFields(), prColumns);
    pr.setRowMode(DataPackageRowMode.DISTINCT);
    pr.setMergeKey(protoTable.getPrimaryKey());
    DataPackageFieldMapping prPk = pr.getField(protoTable.getPrimaryKey());
    String protoNames = protoCols.stream().map(columns::get).collect(Collectors.joining(", "));
    Suggestion prS;
    if (protoIdCol >= 0) {
      setColumn(pr, protoTable.getPrimaryKey(), protoIdCol);
      setColumn(pr, "molecularProtocolID", protoIdCol);
      prS = new Suggestion(MOLECULAR_PROTOCOL, pr, true, "manage.tables.why.protocol.id", columns.get(protoIdCol),
          protoNames.isEmpty() ? "-" : protoNames);
    } else if (!protoCols.isEmpty()) {
      if (prPk != null) {
        prPk.setIndex(null);
        prPk.setValueKind(DataPackageValueKind.CODE);
        prPk.setTemplate(codeTemplate(protoCols.stream().map(columns::get).toList()));
      }
      prS = new Suggestion(MOLECULAR_PROTOCOL, pr, true, "manage.tables.why.protocol", protoNames);
    } else {
      // nothing to tell protocols apart: one for every row, its ID asked for (the source name until then)
      if (prPk != null) {
        prPk.setIndex(null);
        prPk.setDefaultValue(source.getName());
      }
      prS = new Suggestion(MOLECULAR_PROTOCOL, pr, true, "manage.tables.why.protocol.one");
      prS.getAsks().add(new Ask(protoTable.getPrimaryKey(), source.getName()));
    }
    addAsks(prS);
    result.add(prS);

    // nucleotide-analysis: one per row, linking the sequence to its protocol, keyed "{occurrenceID}-dna". With more
    // than one row per occurrence that isn't different on every row: then a code made from the occurrence and sequence
    DataPackageMapping an = mapping(schema, source, anTable);
    List<String> anColumns = new ArrayList<>();
    for (int c = 0; c < columns.size(); c++) {
      anColumns.add(c == occCol || c == seqCol || protoCols.contains(c) || taken.contains(c) ? "" : columns.get(c));
    }
    DataPackageMappingAction.automap(an.getFields(), anColumns);
    DataPackageFieldMapping anPk = an.getField(anTable.getPrimaryKey());
    boolean onePerOcc = isUnique(dnaRows, occCol);
    if (anPk != null) {
      anPk.setIndex(null);
      anPk.setValueKind(onePerOcc ? DataPackageValueKind.TEMPLATE : DataPackageValueKind.CODE);
      anPk.setTemplate(analysisKey(occ, seq, onePerOcc));
    }
    setKind(an, foreignKeyTo(anTable, MOLECULAR_PROTOCOL), DataPackageValueKind.LINK);
    setKind(an, foreignKeyTo(anTable, NUCLEOTIDE_SEQUENCE), DataPackageValueKind.LINK);
    Suggestion anS = new Suggestion(NUCLEOTIDE_ANALYSIS, an, true, "manage.tables.why.analysis");
    if (!onePerOcc) {
      anS.getNotes().add(new String[] {"manage.tables.note.analysis.notUnique", occ, seq});
    }
    addAsks(anS);
    result.add(anS);
    // rows without a sequence have no DNA data: left out, or they'd make rows without a key
    if (someWithout) {
      result.forEach(sg -> onlyWithSequence(sg, seqCol, seq, "manage.tables.note.dna.filtered"));
    }
    return result;
  }

  /**
   * @return the rows that have a sequence
   */
  static List<String[]> withSequence(List<String[]> sample, int seqCol) {
    return sample.stream().filter(r -> DataPackageRowBuilder.clean(value(r, seqCol)) != null).toList();
  }

  /**
   * Leaves out the rows without a sequence, as the filter of the mapping page does.
   */
  private static void onlyWithSequence(Suggestion s, int seqCol, String seq, String noteKey) {
    RecordFilter filter = new RecordFilter();
    filter.setColumn(seqCol);
    filter.setComparator(RecordFilter.Comparator.IsNotNULL);
    // publishing applies a filter with a value only, as the mapping page saves it
    filter.setParam("");
    filter.setFilterTime(RecordFilter.FilterTime.BeforeTranslation);
    s.getMapping().setFilter(filter);
    s.getNotes().add(new String[] {noteKey, seq});
  }

  /**
   * @return the template of the analysis key: "{occurrenceID}-dna" with one row per occurrence, otherwise the
   * occurrence and sequence, for a code
   */
  static String analysisKey(String occ, String seq, boolean onePerOcc) {
    return onePerOcc ? "{" + occ + "}-dna" : codeTemplate(List.of(occ, seq));
  }

  /**
   * @return the text of a code made from columns, e.g. "{target_gene} | {pcr_primer_forward}"
   */
  static String codeTemplate(List<String> columnNames) {
    return columnNames.stream().map(n -> "{" + n + "}").collect(Collectors.joining(CODE_SEPARATOR));
  }

  /**
   * @return the columns a template names, e.g. "target_gene + pcr_primer_forward"
   */
  static String templateColumns(String template) {
    List<String> names = new ArrayList<>();
    Matcher matcher = PLACEHOLDER.matcher(StringUtils.defaultString(template));
    while (matcher.find()) {
      names.add(matcher.group(1));
    }
    return String.join(" + ", names);
  }

  /**
   * The suggestions for a source with DNA data only: the DNA tables, linked to the events and samples it names, and
   * an identification linking each occurrence to its analysis and sequence.
   */
  private static List<Suggestion> dnaOnly(DataPackageSchema schema, Source source, List<String> columns,
                                          List<String[]> sample, int occCol, int seqCol) {
    List<Suggestion> result = dnaTables(schema, source, columns, sample, occCol, seqCol, Set.of());
    DataPackageMapping an = result.get(result.size() - 1).getMapping();
    DataPackageTableSchema anTable = an.getTableSchema();
    // the events and samples of the occurrences, mapped from another source: by the column itself
    int eventCol = column(columns, "eventID");
    if (eventCol >= 0) {
      setColumn(an, foreignKeyTo(anTable, EVENT), eventCol);
    }
    int sampleCol = column(columns, MATERIAL_SAMPLE_ID);
    if (sampleCol >= 0) {
      setColumn(an, foreignKeyTo(anTable, MATERIAL), sampleCol);
    }
    List<String[]> dnaRows = withSequence(sample, seqCol);
    linkReadCounts(an, columns, dnaRows);

    DataPackageTableSchema idTable = schema.tableSchemaByName(IDENTIFICATION);
    if (idTable != null) {
      String occ = columns.get(occCol);
      boolean onePerOcc = isUnique(dnaRows, occCol);
      DataPackageMapping id = mapping(schema, source, idTable);
      DataPackageFieldMapping pk = id.getField(idTable.getPrimaryKey());
      if (pk != null) {
        pk.setValueKind(onePerOcc ? DataPackageValueKind.TEMPLATE : DataPackageValueKind.CODE);
        pk.setTemplate(onePerOcc ? "{" + occ + "}-dna-id" : analysisKey(occ, columns.get(seqCol), false));
      }
      setColumn(id, foreignKeyTo(idTable, OCCURRENCE), occCol);
      setKind(id, foreignKeyTo(idTable, NUCLEOTIDE_ANALYSIS), DataPackageValueKind.LINK);
      setKind(id, foreignKeyTo(idTable, NUCLEOTIDE_SEQUENCE), DataPackageValueKind.LINK);
      Suggestion idS = new Suggestion(IDENTIFICATION, id, true, "manage.tables.why.identification.dnaOnly", occ);
      addAsks(idS);
      if (dnaRows.size() < sample.size()) {
        onlyWithSequence(idS, seqCol, columns.get(seqCol), "manage.tables.note.dna.filtered");
      }
      result.add(idS);
    }
    return result;
  }

  /**
   * readCount from organismQuantity and processedTotalReadCount from sampleSizeValue, when every row gives them in
   * DNA sequence reads.
   */
  private static void linkReadCounts(DataPackageMapping an, List<String> columns, List<String[]> sample) {
    readsFrom(an, "readCount", columns, sample, "organismQuantity", "organismQuantityType");
    readsFrom(an, "processedTotalReadCount", columns, sample, "sampleSizeValue", "sampleSizeUnit");
  }

  private static void readsFrom(DataPackageMapping an, String field, List<String> columns, List<String[]> sample,
                                String valueTerm, String unitTerm) {
    int valueCol = column(columns, valueTerm);
    int unitCol = column(columns, unitTerm);
    DataPackageFieldMapping fm = an.getField(field);
    if (fm == null || fm.isMapped() || valueCol < 0 || unitCol < 0 || sample.isEmpty()) {
      return;
    }
    if (sample.stream().allMatch(r -> DNA_READS.equalsIgnoreCase(StringUtils.trimToEmpty(value(r, unitCol))))) {
      setColumn(an, field, valueCol);
    }
  }

  /**
   * @return true if no two rows have the same non-empty value in the column
   */
  private static boolean isUnique(List<String[]> sample, int col) {
    Set<String> seen = new HashSet<>();
    for (String[] row : sample) {
      String v = DataPackageRowBuilder.clean(value(row, col));
      if (v != null && !seen.add(v)) {
        return false;
      }
    }
    return true;
  }

  /**
   * @return the rows grouped by their key in the key columns, as publishing merges them; a row with an empty key is a
   * group of its own (publishing doesn't merge it), without key columns all rows are one group
   */
  private static Map<String, List<String[]>> groups(List<String[]> sample, List<Integer> keyCols) {
    Map<String, List<String[]>> groups = new LinkedHashMap<>();
    for (int i = 0; i < sample.size(); i++) {
      String[] row = sample.get(i);
      String key = eventKey(row, keyCols);
      if (!keyCols.isEmpty() && StringUtils.isBlank(key)) {
        key = "\u0000" + i;
      }
      groups.computeIfAbsent(key, k -> new ArrayList<>()).add(row);
    }
    return groups;
  }

  /**
   * @return the columns occurrence and event take: their keys and the columns mapped to them
   */
  private static Set<Integer> taken(DataPackageMapping occ, int occCol, int eventCol, Set<Integer> eventCols) {
    Set<Integer> taken = new HashSet<>(eventCols);
    if (occ != null) {
      taken.add(occCol);
      occ.getFields().stream().map(DataPackageFieldMapping::getIndex).filter(Objects::nonNull).forEach(taken::add);
    }
    if (eventCol >= 0) {
      taken.add(eventCol);
    }
    return taken;
  }

  /**
   * Maps parentEvent_fk from the parentEventID column when every parent is an event of the rows read: the event key is
   * the eventID itself, and a parent without a row of its own would break the link. A parent that differs inside an
   * event is reported like any other event column.
   *
   * @return some of the parents that aren't events of the rows read, comma separated, or null
   */
  private static String linkParentEvent(DataPackageMapping ev, List<String[]> sample, List<String> columns, int eventCol,
                                        Map<String, List<String[]>> groups, Map<String, List<String>> varying) {
    int parentCol = column(columns, PARENT_EVENT_ID);
    if (parentCol < 0 || ev.getField(PARENT_EVENT_FK) == null) {
      return null;
    }
    List<String> differ = differInside(groups, parentCol);
    if (!differ.isEmpty()) {
      varying.put(columns.get(parentCol), differ);
    }
    List<String> missing = missingParents(sample, eventCol, parentCol);
    if (differ.isEmpty() && missing.isEmpty()) {
      setColumn(ev, PARENT_EVENT_FK, parentCol);
    }
    return missing.isEmpty() ? null : String.join(", ", missing.subList(0, Math.min(3, missing.size())));
  }

  /**
   * @return the parentEventID values that aren't an eventID of the rows read, in the order they're met
   */
  private static List<String> missingParents(List<String[]> sample, int eventCol, int parentCol) {
    Set<String> events = new HashSet<>();
    for (String[] row : sample) {
      events.add(DataPackageRowBuilder.clean(value(row, eventCol)));
    }
    Set<String> missing = new LinkedHashSet<>();
    for (String[] row : sample) {
      String parent = DataPackageRowBuilder.clean(value(row, parentCol));
      if (StringUtils.isNotEmpty(parent) && !events.contains(parent)) {
        missing.add(parent);
      }
    }
    return new ArrayList<>(missing);
  }

  /**
   * @return the keys of the events a column has more than one value inside, empty if it's the same inside every event
   */
  private static List<String> differInside(Map<String, List<String[]>> groups, int col) {
    List<String> differ = new ArrayList<>();
    for (Map.Entry<String, List<String[]>> g : groups.entrySet()) {
      if (g.getValue().stream().map(r -> DataPackageRowBuilder.clean(value(r, col))).distinct().count() > 1) {
        differ.add(StringUtils.defaultIfEmpty(g.getKey(), "-"));
      }
    }
    return differ;
  }

  /**
   * occurrenceStatus is required: "detected" when every row has a count above 0, otherwise it's asked for.
   */
  private static void fillFromData(Suggestion occ, List<String[]> sample, List<String> columns) {
    DataPackageFieldMapping status = occ.getMapping().getField("occurrenceStatus");
    if (status == null || status.isMapped() || sample.isEmpty()) {
      return;
    }
    int quantity = column(columns, "organismQuantity");
    if (quantity < 0) {
      quantity = column(columns, "individualCount");
    }
    if (quantity < 0) {
      return;
    }
    final int q = quantity;
    boolean allCounted = sample.stream().allMatch(r -> NumberUtils.toDouble(value(r, q), 0) > 0);
    if (allCounted) {
      status.setDefaultValue("detected");
      occ.getFilledFromData().put("occurrenceStatus", columns.get(q));
    }
  }

  /**
   * Required fields still unmapped are asked for.
   */
  private static void addAsks(Suggestion s) {
    for (DataPackageFieldMapping fm : s.getMapping().getFields()) {
      if (fm.getField() != null && fm.getField().isRequired() && !fm.isMapped()) {
        s.getAsks().add(new Ask(fm.getField().getName(), ""));
      }
    }
  }

  /**
   * Counts the rows a suggestion makes from the rows read, and keeps the first ones to show.
   */
  private static int countRows(Suggestion s, List<DataPackageMapping> all, List<String> columns,
                               List<String[]> sample) {
    DataPackageMapping m = s.getMapping();
    List<String> out = m.getFields().stream().filter(DataPackageFieldMapping::isMapped)
        .map(fm -> fm.getField().getName()).toList();
    s.previewFields.clear();
    s.previewFields.addAll(out);
    s.preview.clear();
    DataPackageRowBuilder builder = new DataPackageRowBuilder(m, out, all, columns);
    RecordFilter filter = m.getFilter();
    boolean filtering = filter != null && filter.getColumn() != null && filter.getComparator() != null
        && filter.getParam() != null;
    Set<String> keys = new HashSet<>();
    int rows = 0;
    for (String[] in : sample) {
      if (filtering && !filter.matches(in)) {
        continue;
      }
      for (String[] r : builder.build(in)) {
        String key = builder.isMerging() ? builder.mergeKey(r) : null;
        // rows without a key don't merge
        if (key == null || keys.add(key)) {
          rows++;
          if (s.preview.size() < PREVIEW_ROWS) {
            s.preview.add(r);
          }
        }
      }
    }
    return rows;
  }

  @Override
  @RequirePost
  public String save() {
    if (notFound) {
      return NOT_FOUND;
    }
    String[] use = req.getParameterValues("use");
    Set<String> ticked = use == null ? Set.of() : Set.of(use);
    int created = 0;
    for (Suggestion s : suggestions) {
      if (!ticked.contains(s.getId())) {
        continue;
      }
      DataPackageMapping m = s.getMapping();
      for (Ask ask : s.getAsks()) {
        String value = StringUtils.trimToNull(req.getParameter("ask_" + s.getId() + "_" + ask.getField()));
        if (value != null) {
          setDefault(m, ask.getField(), value);
        }
      }
      m.setFieldsMapped((int) m.getFields().stream().filter(DataPackageFieldMapping::isMapped).count());
      m.setLastModified(new Date());
      resource.addDataPackageMapping(m);
      created++;
    }
    boolean linked = ticked.contains(LINK_IDENTIFICATION) && linkIdentification();
    if (created > 0 || linked) {
      resource.setMappingsModified(new Date());
      saveResource();
    }
    // only linking: no "Mappings created: 0" next to it
    if (created > 0 || !linked) {
      addActionMessage(getAlertText("manage.tables.created", String.valueOf(created)));
    }
    if (linked) {
      addActionMessage(getAlertText("manage.tables.linked", identificationToLink.getSource().getName()));
    }
    return SUCCESS;
  }

  /**
   * Links the identifications of the other source to the analyses: nucleotideAnalysis_fk made from its occurrenceID
   * column with the rule of the analysis key.
   *
   * @return true if linked
   */
  private boolean linkIdentification() {
    DataPackageMapping m = identificationToLink;
    DataPackageTableSchema t = m == null ? null : m.getTableSchema();
    DataPackageFieldMapping fm = t == null ? null : m.getField(foreignKeyTo(t, NUCLEOTIDE_ANALYSIS));
    if (fm == null) {
      return false;
    }
    fm.setIndex(null);
    fm.setDefaultValue(null);
    fm.setValueKind(DataPackageValueKind.TEMPLATE);
    fm.setTemplate(analysisKey(identificationToLinkColumn, null, true));
    m.setFieldsMapped((int) m.getFields().stream().filter(DataPackageFieldMapping::isMapped).count());
    m.setLastModified(new Date());
    return true;
  }

  /**
   * DNA data only: its rows belong to occurrences mapped from another source, found by occurrenceID. Warns when no
   * occurrence mapping takes its key from an occurrenceID column. When one does and its source has an identification
   * mapping, offers to link those identifications to the analyses instead of adding new ones, but only if every
   * occurrence there has a row here: the others would point to no analysis.
   */
  void checkDnaLinks() {
    Suggestion idS = suggestion(IDENTIFICATION);
    Suggestion anS = suggestion(NUCLEOTIDE_ANALYSIS);
    if (suggestion(OCCURRENCE) != null || anS == null || idS == null) {
      return;
    }
    // the other sources whose occurrences are keyed by their occurrenceID column, with that column
    Map<String, Integer> occKeys = new LinkedHashMap<>();
    Map<String, List<String>> sourceColumns = new LinkedHashMap<>();
    for (DataPackageMapping m : resource.getDataPackageMappings()) {
      if (!isTable(m, OCCURRENCE) || m.getSource() == null || source.getName().equals(m.getSource().getName())) {
        continue;
      }
      DataPackageTableSchema t = m.getTableSchema();
      DataPackageFieldMapping pk = t == null ? null : m.getField(t.getPrimaryKey());
      if (pk == null || pk.getValueKind() != null || pk.getIndex() == null) {
        continue;
      }
      List<String> cols = sourceColumns.computeIfAbsent(m.getSource().getName(), n -> sourceManager.columns(m.getSource()));
      if (pk.getIndex() >= 0 && pk.getIndex() == column(cols, "occurrenceID")) {
        occKeys.put(m.getSource().getName(), pk.getIndex());
      }
    }
    if (occKeys.isEmpty()) {
      idS.getCautions().add(new String[] {"manage.tables.caution.noOccurrence"});
      return;
    }
    // the occurrences' own identifications already point to analyses of another source, e.g. linked the last time:
    // another identification here would give each occurrence two. A LINK points to the analyses of their own source
    for (DataPackageMapping m : resource.getDataPackageMappings()) {
      DataPackageTableSchema t = m.getTableSchema();
      if (isTable(m, IDENTIFICATION) && t != null && m.getSource() != null && occKeys.containsKey(m.getSource().getName())) {
        DataPackageFieldMapping fk = m.getField(foreignKeyTo(t, NUCLEOTIDE_ANALYSIS));
        if (fk != null && fk.isMapped() && fk.getValueKind() != DataPackageValueKind.LINK) {
          idS.checked = false;
          idS.getNotes().add(new String[] {"manage.tables.note.identification.linked", m.getSource().getName()});
          return;
        }
      }
    }
    // the analysis key must be the occurrenceID's, for another source to make it
    DataPackageTableSchema anTable = anS.getMapping().getTableSchema();
    DataPackageFieldMapping anPk = anTable == null ? null : anS.getMapping().getField(anTable.getPrimaryKey());
    if (anPk == null || anPk.getValueKind() != DataPackageValueKind.TEMPLATE) {
      return;
    }
    DataPackageMapping candidate = null;
    for (DataPackageMapping m : resource.getDataPackageMappings()) {
      DataPackageTableSchema t = m.getTableSchema();
      if (isTable(m, IDENTIFICATION) && t != null && m.getSource() != null && occKeys.containsKey(m.getSource().getName())) {
        DataPackageFieldMapping fk = m.getField(foreignKeyTo(t, NUCLEOTIDE_ANALYSIS));
        DataPackageFieldMapping occFk = m.getField(foreignKeyTo(t, OCCURRENCE));
        boolean toOccurrence = occFk != null && (occFk.getValueKind() == DataPackageValueKind.LINK
            || (occFk.getValueKind() == null && Objects.equals(occFk.getIndex(), occKeys.get(m.getSource().getName()))));
        if (fk != null && !fk.isMapped() && toOccurrence) {
          candidate = m;
          break;
        }
      }
    }
    if (candidate == null) {
      return;
    }
    String other = candidate.getSource().getName();
    int otherCol = occKeys.get(other);
    // only the rows with a sequence make an analysis
    Set<String> here = values(source, column(columns, "occurrenceID"), sequenceColumn(columns));
    Set<String> there = values(candidate.getSource(), otherCol, -1);
    if (here == null || there == null || there.isEmpty()) {
      return;
    }
    List<String> missing = there.stream().filter(v -> !here.contains(v)).limit(3).toList();
    if (missing.isEmpty()) {
      identificationToLink = candidate;
      identificationToLinkColumn = sourceColumns.get(other).get(otherCol);
      idS.checked = false;
      idS.getNotes().add(new String[] {"manage.tables.note.identification.linkInstead", other});
    } else {
      idS.getNotes().add(new String[] {"manage.tables.note.identification.cantLink", other, String.join(", ", missing)});
    }
  }

  /**
   * @param requiredCol a column the row must have a value in, -1 for none
   *
   * @return the clean values of a source column, every row read; null if the source can't be read
   */
  private Set<String> values(Source s, int col, int requiredCol) {
    Set<String> out = new HashSet<>();
    try (ClosableReportingIterator<String[]> iter = sourceManager.rowIterator(s)) {
      while (iter.hasNext()) {
        String[] row = iter.next();
        String v = row == null || iter.hasRowError()
            || (requiredCol >= 0 && DataPackageRowBuilder.clean(value(row, requiredCol)) == null)
            ? null : DataPackageRowBuilder.clean(value(row, col));
        if (v != null) {
          out.add(v);
        }
      }
    } catch (Exception e) {
      LOG.warn("Couldn't read source {} to link identifications to analyses: {}", s.getName(), e.getMessage());
      return null;
    }
    return out;
  }

  private Suggestion suggestion(String id) {
    return suggestions.stream().filter(sg -> id.equals(sg.getId())).findFirst().orElse(null);
  }

  private static boolean isTable(DataPackageMapping m, String table) {
    return m.getDataPackageTableSchemaName() != null && table.equals(m.getDataPackageTableSchemaName().getName());
  }

  /**
   * @return a note or caution in words: its text key, then the parameters
   */
  public String text(String[] note) {
    return getText(note[0], Arrays.copyOfRange(note, 1, note.length));
  }

  /**
   * @return the other source of the identifications that can be linked to the analyses, null if none
   */
  public String getIdentificationToLinkSource() {
    return identificationToLink == null ? null : identificationToLink.getSource().getName();
  }

  // ---------- helpers ----------

  private static DataPackageMapping mapping(DataPackageSchema schema, Source source, DataPackageTableSchema table) {
    DataPackageMapping m = new DataPackageMapping();
    m.setSource(source);
    m.setDataPackageSchema(schema);
    m.setVersion(schema.getVersion());
    m.setDataPackageTableSchemaName(new DataPackageTableSchemaName(table.getName()));
    m.setFilter(new RecordFilter());
    List<DataPackageFieldMapping> fields = new ArrayList<>();
    for (DataPackageField f : table.getFields()) {
      DataPackageFieldMapping fm = new DataPackageFieldMapping();
      fm.setField(f);
      fields.add(fm);
    }
    m.setFields(fields);
    return m;
  }

  private static Set<String> fieldNames(DataPackageTableSchema table) {
    Set<String> names = new HashSet<>();
    table.getFields().forEach(f -> names.add(DataPackageMappingAction.normalizeName(f.getName())));
    return names;
  }

  private static boolean matchesField(String column, Set<String> normalizedFields) {
    return StringUtils.isNotBlank(column) && normalizedFields.contains(DataPackageMappingAction.normalizeName(column));
  }

  /**
   * @return true when the columns give the split something to start from: an occurrenceID, an eventID, or the
   * materialEntityID or catalogNumber of specimens
   */
  static boolean canSplit(List<String> columns) {
    return column(columns, "occurrenceID") >= 0 || column(columns, "eventID") >= 0
        || MATERIAL_TERMS.stream().anyMatch(t -> column(columns, t) >= 0);
  }

  /**
   * @return the index of the column named like the term, -1 if none
   */
  static int column(List<String> columns, String term) {
    String n = DataPackageMappingAction.normalizeName(term);
    for (int i = 0; i < columns.size(); i++) {
      if (StringUtils.isNotBlank(columns.get(i)) && n.equals(DataPackageMappingAction.normalizeName(columns.get(i)))) {
        return i;
      }
    }
    return -1;
  }

  /**
   * @return the columns of the first date terms the source has, eventTime, and the first place terms it has
   */
  static List<Integer> dateAndPlace(List<String> columns) {
    List<Integer> key = new ArrayList<>(firstPresent(columns, DATE_TERMS));
    int time = column(columns, "eventTime");
    if (time >= 0) {
      key.add(time);
    }
    key.addAll(firstPresent(columns, PLACE_TERMS));
    return key;
  }

  private static List<Integer> firstPresent(List<String> columns, List<List<String>> choices) {
    for (List<String> terms : choices) {
      List<Integer> cols = terms.stream().map(t -> column(columns, t)).toList();
      if (cols.stream().allMatch(c -> c >= 0)) {
        return cols;
      }
    }
    return List.of();
  }

  private static String eventKey(String[] row, List<Integer> keyCols) {
    // as the key template fills it in, so the groups are the events publishing makes
    String key = keyCols.stream().map(c -> StringUtils.defaultString(value(row, c))).collect(Collectors.joining(" "));
    // and as it is written: "E1 " is E1, an empty key is none
    return StringUtils.defaultString(DataPackageRowBuilder.clean(key));
  }

  private static String value(String[] row, int c) {
    return c >= 0 && c < row.length ? row[c] : null;
  }

  /**
   * @return the separator the name lists use: "|" or ";" when found, "|" otherwise
   */
  private static String separator(List<String[]> sample, Collection<Integer> cols) {
    for (String sep : List.of("|", ";")) {
      for (String[] row : sample) {
        for (Integer c : cols) {
          if (StringUtils.contains(value(row, c), sep)) {
            return sep;
          }
        }
      }
    }
    return DataPackageRowBuilder.DEFAULT_SEPARATOR;
  }

  /**
   * @return the field of the table that links to the other table, null if none
   */
  static String foreignKeyTo(DataPackageTableSchema table, String target) {
    if (table.getForeignKeys() == null) {
      return null;
    }
    for (DataPackageTableSchemaForeignKey fk : table.getForeignKeys()) {
      if (fk.getReference() != null && target.equals(fk.getReference().getResource()) && fk.getFields() != null
          && !fk.getFields().contains(",")) {
        return fk.getFields().trim();
      }
    }
    return null;
  }

  private static void setColumn(DataPackageMapping m, String field, int column) {
    DataPackageFieldMapping fm = field == null ? null : m.getField(field);
    if (fm != null) {
      fm.setIndex(column);
      fm.setValueKind(null);
    }
  }

  private static void setKind(DataPackageMapping m, String field, DataPackageValueKind kind) {
    DataPackageFieldMapping fm = field == null ? null : m.getField(field);
    if (fm != null) {
      fm.setIndex(null);
      fm.setDefaultValue(null);
      fm.setValueKind(kind);
    }
  }

  private static void setDefault(DataPackageMapping m, String field, String value) {
    DataPackageFieldMapping fm = m.getField(field);
    if (fm != null) {
      fm.setDefaultValue(value);
    }
  }

  /**
   * @return the text of a "why" with its parameters
   */
  public String why(Suggestion s) {
    return getText(s.getWhyKey(), s.getWhyParams());
  }

  /**
   * @return the rule of a mapping, for display: "one row per source row" and so on
   */
  public String rule(DataPackageMapping m) {
    DataPackageRowMode mode = m.getRowModeOrDefault();
    return switch (mode) {
      case ROW -> getText("manage.tables.rule.ROW");
      // named by where the key comes from: "one row per different eventID", not by the key field; protocols by what
      // they are, their key is made from too many columns to name
      case DISTINCT -> isProtocolCode(m, m.getMergeKey())
          ? getText("manage.tables.rule.protocol")
          : getText("manage.tables.rule.DISTINCT", new String[] {keySource(m)});
      case ITEMS -> {
        List<String> lists = m.getSplitColumns() == null ? List.of()
            : m.getSplitColumns().stream().map(c -> c < columns.size() ? columns.get(c) : "#" + c).toList();
        yield getText(m.isWholeRowMerge() ? "manage.tables.rule.ITEMS.identical"
            : m.getEffectiveMergeKey() != null ? "manage.tables.rule.ITEMS.merged" : "manage.tables.rule.ITEMS",
            new String[] {String.join(", ", lists)});
      }
    };
  }

  private String keySource(DataPackageMapping m) {
    DataPackageFieldMapping fm = m.getMergeKey() == null ? null : m.getField(m.getMergeKey());
    if (fm != null && fm.getValueKind() == null && fm.getIndex() != null && fm.getIndex() < columns.size()) {
      return columns.get(fm.getIndex());
    }
    if (fm != null && fm.getValueKind() == DataPackageValueKind.ID && fm.getIndex() != null
        && fm.getIndex() < columns.size()) {
      return columns.get(fm.getIndex());
    }
    if (fm != null && fm.getValueKind() == DataPackageValueKind.TEMPLATE && fm.getTemplate() != null) {
      return fm.getTemplate().replaceAll("[{}]", "").trim().replaceAll("\\s+", " + ");
    }
    if (fm != null && fm.getValueKind() == DataPackageValueKind.CODE && fm.getTemplate() != null) {
      return templateColumns(fm.getTemplate());
    }
    return StringUtils.defaultString(m.getMergeKey());
  }

  /**
   * @return the tables each suggested table links to, for the overview above the suggestions
   */
  public Map<String, Set<String>> getLinks() {
    Map<String, Set<String>> links = new LinkedHashMap<>();
    for (Suggestion sg : suggestions) {
      Set<String> to = links.computeIfAbsent(sg.getTable(), t -> new LinkedHashSet<>());
      for (String f : sg.getPreviewFields()) {
        String target = linkTable(sg.getMapping(), f);
        if (!target.isEmpty() && !target.equals(sg.getTable())) {
          to.add(target);
        }
      }
    }
    return links;
  }

  /**
   * @return the table a field links to, or "" when it isn't a link
   */
  public String linkTable(DataPackageMapping m, String field) {
    String target = linkTarget(m, field);
    return target.contains(".") ? target.substring(0, target.lastIndexOf('.')) : target;
  }

  /**
   * @return true for the field that names each row of the table
   */
  public boolean isKey(DataPackageMapping m, String field) {
    DataPackageTableSchema t = m.getTableSchema();
    return t != null && field.equals(t.getPrimaryKey());
  }

  /**
   * @return where a field's value comes from, in words, for display
   */
  public String fieldRule(DataPackageMapping m, String field) {
    DataPackageFieldMapping fm = m.getField(field);
    if (fm == null) {
      return "";
    }
    if (fm.getValueKind() == null) {
      if (fm.getIndex() != null && fm.getIndex() < columns.size()) {
        return getText("manage.tables.field.column", new String[] {columns.get(fm.getIndex())});
      }
      return StringUtils.isNotBlank(fm.getDefaultValue())
          ? getText("manage.tables.field.fixed", new String[] {fm.getDefaultValue()}) : "";
    }
    String lists = m.getSplitColumns() == null ? ""
        : m.getSplitColumns().stream().map(c -> c < columns.size() ? columns.get(c) : "#" + c)
            .collect(Collectors.joining(", "));
    return switch (fm.getValueKind()) {
      case ITEM -> getText("manage.tables.field.item", new String[] {lists});
      case POSITION -> getText("manage.tables.field.position");
      case ID -> getText("manage.tables.field.id", new String[] {fm.getIndex() != null && fm.getIndex() < columns.size()
          ? columns.get(fm.getIndex()) : getText("manage.tables.field.listItem")});
      case LINK -> getText("manage.tables.field.link", new String[] {linkTable(m, field)});
      case TEMPLATE -> getText("manage.tables.field.template", new String[] {StringUtils.defaultString(fm.getTemplate())});
      case CODE -> isProtocolCode(m, field) ? getText("manage.tables.field.code.protocol")
          : getText("manage.tables.field.id", new String[] {templateColumns(fm.getTemplate())});
      case PAIRED -> getText("manage.tables.field.paired", new String[] {fm.getPairColumns() == null ? ""
          : fm.getPairColumns().stream().filter(Objects::nonNull).map(c -> c < columns.size() ? columns.get(c) : "#" + c)
              .collect(Collectors.joining(", "))});
    };
  }

  /**
   * @return true for the protocol key made from the protocol columns, which the text on the card lists
   */
  private static boolean isProtocolCode(DataPackageMapping m, String field) {
    DataPackageFieldMapping fm = field == null ? null : m.getField(field);
    return isTable(m, MOLECULAR_PROTOCOL) && fm != null && fm.getValueKind() == DataPackageValueKind.CODE;
  }

  private static String linkTarget(DataPackageMapping m, String field) {
    DataPackageTableSchema t = m.getTableSchema();
    if (t != null && t.getForeignKeys() != null) {
      for (DataPackageTableSchemaForeignKey fk : t.getForeignKeys()) {
        if (fk.getFields() != null && field.equals(fk.getFields().trim()) && fk.getReference() != null) {
          return StringUtils.defaultIfBlank(fk.getReference().getResource(), t.getName()) + "."
              + StringUtils.trimToEmpty(fk.getReference().getFields());
        }
      }
    }
    return "";
  }

  /**
   * Unticks the suggestions this source already has a mapping for: the same table, and for one row per list item the
   * same list columns (the recorder and identifier roles are two mappings of one table).
   */
  void markExisting() {
    for (Suggestion s : suggestions) {
      DataPackageMapping sm = s.getMapping();
      for (DataPackageMapping m : resource.getDataPackageMappings()) {
        if (m.getSource() != null && source.getName().equals(m.getSource().getName())
            && m.getDataPackageTableSchemaName() != null
            && s.getTable().equals(m.getDataPackageTableSchemaName().getName())
            && (sm.getRowMode() != DataPackageRowMode.ITEMS || m.getRowMode() != DataPackageRowMode.ITEMS
                || Objects.equals(sm.getSplitColumns(), m.getSplitColumns()))) {
          s.existing = true;
          s.checked = false;
          break;
        }
      }
    }
  }
}
