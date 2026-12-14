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

import org.gbif.ipt.action.BaseAction;
import org.gbif.ipt.model.Resource;
import org.gbif.ipt.model.datapackage.metadata.camtrap.CamtrapMetadata;
import org.gbif.ipt.model.datapackage.metadata.col.Agent;
import org.gbif.ipt.model.datapackage.metadata.col.ColMetadata;
import org.gbif.ipt.service.InvalidMetadataException;
import org.gbif.ipt.service.manage.impl.JsonServiceImpl;
import org.gbif.ipt.service.manage.impl.MetadataReaderImpl;
import org.gbif.ipt.service.manage.impl.YamlServiceImpl;
import org.gbif.utils.file.FileUtils;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class DataPackageMetadataValidatorTest {

  private final DataPackageMetadataValidator validator = new DataPackageMetadataValidator();

  /**
   * A ColDP without metadata (e.g. just created) can't be published.
   */
  @Test
  public void testBlankColDpMetadataIsInvalid() {
    Resource resource = new Resource();
    resource.setDataPackageMetadata(new ColMetadata());

    assertFalse(validator.isValid(resource));
  }

  /**
   * ColDP metadata errors name the field, and its value if it's a single one.
   */
  @Test
  public void testColDpMetadataErrors() {
    BaseAction action = mock(BaseAction.class);
    when(action.getText(anyString(), any(String[].class)))
        .thenAnswer(invocation -> invocation.getArgument(0) + " "
            + String.join(" | ", invocation.getArgument(1, String[].class)));
    ColMetadata metadata = new ColMetadata();
    metadata.setTitle("Gracillariidae");
    metadata.setLicense("CC-BY");
    Agent contributor = new Agent();
    contributor.setCountry("Belgium");
    metadata.setContributor(List.of(contributor));

    List<String> errors = validator.metadataErrors(action, metadata);

    assertEquals(List.of(
        "validation.datapackage.metadata.coldp.invalid.value contributor[0].country | size must be between 2 and 2 | Belgium",
        "validation.datapackage.metadata.coldp.invalid issued | must not be null"), errors);
  }

  /**
   * A ColDP's license is one GBIF supports, however it's written.
   */
  @Test
  public void testColDpLicenseNotGbifSupported() {
    BaseAction action = mock(BaseAction.class);
    when(action.getText(anyString(), any(String[].class)))
        .thenAnswer(invocation -> invocation.getArgument(0) + " "
            + String.join(" | ", invocation.getArgument(1, String[].class)));
    ColMetadata metadata = new ColMetadata();
    metadata.setTitle("Gracillariidae");

    metadata.setLicense("CC BY-SA 4.0");
    assertTrue(validator.metadataErrors(action, metadata).contains(
        "validation.datapackage.metadata.coldp.invalid.value license | "
            + "validation.datapackage.metadata.coldp.license.gbif.unsupported license | CC BY-SA 4.0"));

    for (String license : List.of("CC0", "CC BY 4.0", "CC-BY-NC-4.0")) {
      metadata.setLicense(license);
      assertTrue(validator.metadataErrors(action, metadata).stream().noneMatch(e -> e.contains(" license ")),
          license);
    }
  }

  /**
   * A valid Camtrap DP metadata file has no errors.
   */
  @Test
  public void testCamtrapMetadataFileErrorsNone() throws Exception {
    BaseAction action = mock(BaseAction.class);

    assertEquals(List.of(), validator.metadataErrors(action, camtrapMetadata()));
  }

  /**
   * Camtrap DP metadata errors name the field, from any section, and its value escaped, as there are no form fields
   * to show them on.
   */
  @Test
  public void testCamtrapMetadataFileErrors() throws Exception {
    BaseAction action = mock(BaseAction.class);
    when(action.getText(anyString())).thenAnswer(invocation -> invocation.getArgument(0));
    when(action.getText(anyString(), any(String[].class)))
        .thenAnswer(invocation -> invocation.getArgument(0) + " "
            + String.join(" | ", invocation.getArgument(1, String[].class)));
    CamtrapMetadata metadata = camtrapMetadata();
    metadata.setTitle(null);
    metadata.getProject().setSamplingDesign(null);
    metadata.getTaxonomic().get(0).getVernacularNames().put("<b>", "x");

    assertEquals(List.of(
        "validation.datapackage.metadata.coldp.invalid project.samplingDesign | validation.input.required project.samplingDesign",
        "validation.datapackage.metadata.coldp.invalid title | validation.input.required title",
        "validation.datapackage.metadata.coldp.invalid.value taxonomic[0].vernacularNames | "
            + "validation.camtrap.metadata.taxonomic.vernacularNames | &lt;b&gt;"),
        validator.metadataErrors(action, metadata));
    assertThrows(InvalidMetadataException.class, () -> validator.validateFile(action, metadata));
    verify(action, times(3)).addActionError(anyString());
  }

  /**
   * @return the test Camtrap DP metadata, made valid: its first source's path isn't a URL
   */
  private CamtrapMetadata camtrapMetadata() throws Exception {
    CamtrapMetadata metadata = new MetadataReaderImpl(new JsonServiceImpl(), new YamlServiceImpl())
        .readValue(FileUtils.getClasspathFile("frictionless/camtrap/datapackage.json"), CamtrapMetadata.class);
    metadata.getSources().get(0).setPath("https://example.org/source1");
    return metadata;
  }

  @Test
  public void testColDpMetadataIsValid() throws Exception {
    Resource resource = new Resource();
    resource.setDataPackageMetadata(new MetadataReaderImpl(new JsonServiceImpl(), new YamlServiceImpl())
        .readValue(FileUtils.getClasspathFile("frictionless/coldp/plazi/metadata.json"), ColMetadata.class));

    assertTrue(validator.isValid(resource));
  }
}
