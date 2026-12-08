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
package org.gbif.ipt.model;

import org.gbif.dwc.terms.DcTerm;
import org.gbif.dwc.terms.DwcTerm;
import org.gbif.dwc.terms.UnknownTerm;
import org.gbif.ipt.config.Constants;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.gbif.ipt.IptBaseTest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class ExtensionMappingTest extends IptBaseTest {

  @Test
  public void testFieldsOrderedAlphabetically() {
    Set<PropertyMapping> fields = new TreeSet<>();

    // initialize PropertyMapping for DwC month term
    PropertyMapping field0 = new PropertyMapping();
    field0.setTerm(DwcTerm.month);
    field0.setIndex(0);
    fields.add(field0);

    // initialize PropertyMapping for DwC BasisOfRecord term
    PropertyMapping field = new PropertyMapping();
    field.setTerm(DwcTerm.basisOfRecord);
    field.setIndex(1);
    fields.add(field);

    // initialize PropertyMapping for DwC CollectionCode term
    PropertyMapping field2 = new PropertyMapping();
    field2.setTerm(DwcTerm.collectionCode);
    field2.setIndex(2);
    fields.add(field2);

    // initialize PropertyMapping for DwC CatalogNumber term
    PropertyMapping field3 = new PropertyMapping();
    field3.setTerm(DwcTerm.catalogNumber);
    field3.setIndex(3);
    fields.add(field3);

    // initialize PropertyMapping for DwC CatalogNumber term
    PropertyMapping field4 = new PropertyMapping();
    field4.setTerm(DwcTerm.acceptedNameUsage);
    field4.setIndex(4);
    fields.add(field4);

    // initialize PropertyMapping for DC Modified term
    PropertyMapping field5 = new PropertyMapping();
    field5.setTerm(DcTerm.modified);
    field5.setIndex(5);
    fields.add(field5);

    ExtensionMapping mapping = new ExtensionMapping();
    mapping.setFields(fields);

    assertEquals(6, mapping.getFields().size());
    // http://purl.org/dc/terms/modified comes before http://rs.tdwg.org/dwc/terms/...
    assertEquals(DcTerm.modified, ((PropertyMapping)mapping.getFields().toArray()[0]).getTerm());
    assertEquals(DwcTerm.acceptedNameUsage, ((PropertyMapping)mapping.getFields().toArray()[1]).getTerm());
    assertEquals(DwcTerm.basisOfRecord, ((PropertyMapping)mapping.getFields().toArray()[2]).getTerm());
    assertEquals(DwcTerm.catalogNumber, ((PropertyMapping)mapping.getFields().toArray()[3]).getTerm());
    assertEquals(DwcTerm.collectionCode, ((PropertyMapping)mapping.getFields().toArray()[4]).getTerm());
    assertEquals(DwcTerm.month, ((PropertyMapping)mapping.getFields().toArray()[5]).getTerm());
  }

  /**
   * Fields whose term the extension doesn't define, in column order, with names taken from their URIs (#3382).
   */
  @Test
  public void testUndefinedFields() {
    Extension extension = new Extension();
    extension.setRowType(Constants.DWC_ROWTYPE_OCCURRENCE);
    extension.addProperty(new ExtensionProperty(DwcTerm.occurrenceID.qualifiedName()));
    ExtensionMapping mapping = new ExtensionMapping();
    mapping.setExtension(extension);

    PropertyMapping defined = new PropertyMapping();
    defined.setTerm(DwcTerm.occurrenceID);
    defined.setIndex(0);
    mapping.getFields().add(defined);
    String uri = DwcTerm.materialSampleID.qualifiedName();
    PropertyMapping undefined = new PropertyMapping();
    undefined.setTerm(UnknownTerm.build(uri, uri));
    undefined.setIndex(5);
    mapping.getFields().add(undefined);
    PropertyMapping constant = new PropertyMapping();
    constant.setTerm(DwcTerm.sex);
    constant.setDefaultValue("female");
    mapping.getFields().add(constant);

    assertEquals(List.of(undefined, constant), mapping.getUndefinedFields());
    assertEquals(List.of("materialSampleID", "sex"), mapping.getUndefinedTermNames());
    assertEquals("type", ExtensionMapping.termName(UnknownTerm.build("http://purl.org/dc/terms#type", "x")));

    assertEquals(List.of(), new ExtensionMapping().getUndefinedFields());
  }
}
