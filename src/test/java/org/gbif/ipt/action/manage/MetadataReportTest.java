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

import org.gbif.ipt.action.manage.MetadataReport.Item;
import org.gbif.ipt.action.manage.MetadataReport.Problem;
import org.gbif.ipt.action.manage.MetadataReport.Section;
import org.gbif.ipt.config.Constants;
import org.gbif.ipt.validation.ActionValidationResult;
import org.gbif.metadata.eml.ipt.model.Agent;
import org.gbif.metadata.eml.ipt.model.Eml;
import org.gbif.metadata.eml.ipt.model.KeywordSet;
import org.gbif.metadata.eml.ipt.model.Party;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

public class MetadataReportTest {

  private static Section only(ActionValidationResult result, Eml eml) {
    Map<String, ActionValidationResult> results = new LinkedHashMap<>();
    results.put("BASIC_SECTION", new ActionValidationResult());
    results.put("CONTACTS_SECTION", result);
    List<Section> sections = MetadataReport.of(results, eml);
    assertEquals(1, sections.size(), "sections without errors are left out");
    assertEquals("CONTACTS_SECTION", sections.get(0).getSection());
    return sections.get(0);
  }

  private static Eml emlWithParties(Agent... agents) {
    Eml eml = new Eml();
    List<Party> parties = new ArrayList<>();
    for (Agent a : agents) {
      parties.add(new Party(a));
    }
    eml.setParties(parties);
    return eml;
  }

  @Test
  public void aRuleOnSeveralFieldsOfOnePersonIsOneProblem() {
    Agent named = new Agent();
    named.setLastName("Smith");
    Agent nobody = new Agent();
    nobody.addEmail("x@example.org");
    ActionValidationResult r = new ActionValidationResult();
    r.addFieldError("eml.parties[1].agent.lastName", "Name rule");
    r.addFieldError("eml.parties[1].agent.organisation", "Name rule");
    r.addFieldError("eml.parties[1].agent.position", "Name rule");
    r.addFieldError("eml.parties[1].agent.phone[0]", "Phone is invalid.");
    r.addActionError("Name rule");

    Section s = only(r, emlWithParties(named, nobody));
    assertEquals(List.of(), s.getProblems(), "the section error repeats the person's, so it isn't listed again");
    assertEquals(1, s.getItems().size());
    Item item = s.getItems().get(0);
    assertNull(item.getName(), "nothing to name the person by");
    assertEquals("eml.party.numbered", item.getKey());
    assertEquals(2, item.getNumber());
    assertEquals(List.of(new Problem("Name rule", 1), new Problem("Phone is invalid.", 1)), item.getProblems());
  }

  @Test
  public void theSameProblemOfDifferentThingsInAnItemIsCounted() {
    ActionValidationResult r = new ActionValidationResult();
    r.addFieldError("eml.project.relatedProjects[0].personnel[0].lastName", "Last name needed");
    r.addFieldError("eml.project.relatedProjects[0].personnel[1].lastName", "Last name needed");
    r.addFieldError("eml.project.relatedProjects[0].title", "Title is required.");

    Item item = only(r, new Eml()).getItems().get(0);
    assertEquals("manage.metadata.project.relatedProject.numbered", item.getKey());
    assertEquals(1, item.getNumber());
    assertEquals(List.of(new Problem("Last name needed", 2), new Problem("Title is required.", 1)),
        item.getProblems());
  }

  @Test
  public void sectionProblemsComeFromFieldsOutsideListsAndOtherSectionErrors() {
    ActionValidationResult r = new ActionValidationResult();
    r.addFieldError("eml.title", "Title is required.");
    r.addActionError("At least one contact is required");
    r.addActionError("At least one contact is required");

    Section s = only(r, new Eml());
    assertEquals(List.of(new Problem("Title is required.", 1), new Problem("At least one contact is required", 1)),
        s.getProblems());
    assertEquals(List.of(), s.getItems());
  }

  @Test
  public void peopleAreNamedAsOnTheirCards() {
    Agent full = new Agent();
    full.setSalutation("Dr.");
    full.setFirstName("Jane");
    full.setLastName(" Doe ");
    assertEquals("Dr. Jane Doe", MetadataReport.displayName(full));

    Agent blankName = new Agent();
    blankName.setFirstName("  ");
    blankName.setOrganisation("Museum");
    assertEquals("Museum", MetadataReport.displayName(blankName));

    Agent position = new Agent();
    position.addPosition(" ");
    position.addPosition("Curator");
    assertEquals("Curator", MetadataReport.displayName(position));

    assertNull(MetadataReport.displayName(new Agent()));
    assertNull(MetadataReport.displayName(null));
  }

  @Test
  public void aNamedPersonIsShownByName() {
    Agent org = new Agent();
    org.setOrganisation("X");
    ActionValidationResult r = new ActionValidationResult();
    r.addFieldError("eml.parties[0].agent.organisation", "Organization: minimum length 2.");

    Item item = only(r, emlWithParties(org)).getItems().get(0);
    assertEquals("X", item.getName());
  }

  @Test
  public void keywordSetsAreNumberedAsTheEditorShowsThem() {
    Eml eml = new Eml();
    List<KeywordSet> sets = new ArrayList<>();
    sets.add(new KeywordSet(List.of("Occurrence"), Constants.THESAURUS_DATASET_TYPE));
    sets.add(new KeywordSet(List.of("birds"), "My vocabulary"));
    sets.add(new KeywordSet(List.of("Specimen"), Constants.THESAURUS_DATASET_SUBTYPE.toUpperCase()));
    sets.add(new KeywordSet(List.of("frogs"), ""));
    eml.setKeywords(sets);

    ActionValidationResult r = new ActionValidationResult();
    r.addFieldError("eml.keywords[3].keywordThesaurus", "Thesaurus is required.");
    Map<String, ActionValidationResult> results = Map.of("BASIC_SECTION", r);
    Item item = MetadataReport.of(results, eml).get(0).getItems().get(0);
    assertEquals("manage.metadata.basic.keywords.set", item.getKey());
    assertEquals(2, item.getNumber(), "the dataset type and subtype sets aren't counted");
  }
}
