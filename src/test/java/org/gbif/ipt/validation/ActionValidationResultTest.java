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
package org.gbif.ipt.validation;

import org.gbif.ipt.validation.ActionValidationResult.FieldError;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

public class ActionValidationResultTest {

  private static FieldError only(String field) {
    ActionValidationResult result = new ActionValidationResult();
    result.addFieldError(field, "Description is required.");
    assertEquals(1, result.getFieldErrors().size());
    return result.getFieldErrors().get(0);
  }

  @Test
  public void fieldInAListIsNamedLikeTheEditorItem() {
    FieldError e = only("eml.geospatialCoverages[0].description");
    assertEquals("manage.metadata.geocoverage.area", e.getItemKey());
    assertEquals(1, e.getItemNumber());
    assertEquals("Description is required.", e.getMessage());
    assertEquals("eml.geospatialCoverages[0].description", e.getField());
  }

  @Test
  public void nestedListIsNamedByItsOuterItem() {
    FieldError e = only("eml.project.relatedProjects[2].personnel[0].lastName");
    assertEquals("manage.metadata.project.relatedProject.numbered", e.getItemKey());
    assertEquals(3, e.getItemNumber());

    FieldError party = only("eml.parties[4].agent.email[1]");
    assertEquals("eml.party.numbered", party.getItemKey());
    assertEquals(5, party.getItemNumber());
  }

  @Test
  public void dottedListPathsMatchWhole() {
    assertEquals("manage.metadata.citations.reference",
        only("eml.bibliographicCitationSet.bibliographicCitations[1].identifier").getItemKey());
    assertEquals("manage.metadata.project.personnel.numbered",
        only("eml.project.personnel[0].lastName").getItemKey());
    assertEquals("manage.metadata.project.award.numbered", only("eml.project.awards[0].title").getItemKey());
  }

  @Test
  public void fieldNotInAListHasNoItem() {
    FieldError e = only("eml.title");
    assertNull(e.getItemKey());
    assertEquals(0, e.getItemNumber());
  }

  @Test
  public void unknownListHasNoItem() {
    assertNull(only("eml.somethingNew[0].name").getItemKey());
    assertNull(only(null).getItemKey());
  }
}
