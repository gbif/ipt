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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import lombok.Getter;
import lombok.Value;

@Getter
public class ActionValidationResult {

  private final List<FieldError> fieldErrors = new ArrayList<>();
  private final List<String> actionErrors = new ArrayList<>();
  private final List<String> warnings = new ArrayList<>();

  public void addFieldError(String field, String msg) {
    fieldErrors.add(FieldError.of(field, msg));
  }

  public void addActionError(String msg) {
    actionErrors.add(msg);
  }

  public void addWarning(String msg) {
    warnings.add(msg);
  }

  public boolean hasFieldErrors() {
    return !fieldErrors.isEmpty();
  }

  public boolean hasActionErrors() {
    return !actionErrors.isEmpty();
  }

  public boolean hasErrors() {
    return !fieldErrors.isEmpty() || !actionErrors.isEmpty();
  }

  /**
   * A field error, and which item of a list it is about, named the way the metadata editor names it ("Area 2",
   * "Step 1"). The message already names the field; the form path (eml.geospatialCoverages[1].description) isn't shown.
   */
  @Value
  public static class FieldError {

    /** List paths and the text keys the editor titles their items with ({0} is the number, from 1). */
    private static final Map<String, String> ITEM_KEYS = Map.ofEntries(
        Map.entry("eml.geospatialCoverages", "manage.metadata.geocoverage.area"),
        Map.entry("eml.taxonomicCoverages", "manage.metadata.taxcoverage.group"),
        Map.entry("eml.temporalCoverages", "manage.metadata.tempcoverage.period"),
        Map.entry("eml.keywords", "manage.metadata.basic.keywords.set"),
        // People and Organizations is one list; the report names the person when it can (MetadataReport)
        Map.entry("eml.parties", "eml.party.numbered"),
        Map.entry("eml.project.personnel", "manage.metadata.project.personnel.numbered"),
        Map.entry("eml.project.awards", "manage.metadata.project.award.numbered"),
        Map.entry("eml.project.relatedProjects", "manage.metadata.project.relatedProject.numbered"),
        Map.entry("eml.methodSteps", "manage.metadata.methods.step"),
        Map.entry("eml.bibliographicCitationSet.bibliographicCitations", "manage.metadata.citations.reference"),
        Map.entry("eml.physicalData", "manage.metadata.physical.format"),
        Map.entry("eml.alternateIdentifiers", "manage.metadata.alternateIdentifiers.identifier"),
        Map.entry("eml.collections", "manage.metadata.collections.collection"),
        Map.entry("eml.jgtiCuratorialUnits", "manage.metadata.collections.unit"));

    /** The first list index in a path: the item the error is about (a related project, not its personnel). */
    private static final Pattern FIRST_INDEX = Pattern.compile("^([^\\[]+)\\[(\\d+)]");

    String field;
    String message;
    /** The text key that names the item, or null when the field isn't in a list. */
    String itemKey;
    /** The item's number as the editor shows it, from 1; 0 when the field isn't in a list. */
    int itemNumber;

    static FieldError of(String field, String message) {
      if (field != null) {
        Matcher m = FIRST_INDEX.matcher(field);
        if (m.find() && ITEM_KEYS.containsKey(m.group(1))) {
          return new FieldError(field, message, ITEM_KEYS.get(m.group(1)), Integer.parseInt(m.group(2)) + 1);
        }
      }
      return new FieldError(field, message, null, 0);
    }
  }
}
