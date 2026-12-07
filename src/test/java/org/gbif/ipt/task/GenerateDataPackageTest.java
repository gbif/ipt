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
package org.gbif.ipt.task;


import org.gbif.ipt.config.AppConfig;
import org.gbif.ipt.config.DataDir;
import org.gbif.ipt.model.DataPackageField;
import org.gbif.ipt.model.DataPackageFieldMapping;
import org.gbif.ipt.model.DataPackageMapping;
import org.gbif.ipt.model.DataPackageSchema;
import org.gbif.ipt.model.DataPackageTableSchema;
import org.gbif.ipt.model.DataPackageTableSchemaName;
import org.gbif.ipt.model.Resource;
import org.gbif.ipt.model.Source;
import org.gbif.ipt.service.manage.SourceManager;
import org.gbif.utils.file.ClosableReportingIterator;

import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipFile;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.gbif.ipt.config.Constants.CAMTRAP_DP;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class GenerateDataPackageTest {

  @TempDir
  private Path tempDir;

  @Test
  @SuppressWarnings("unchecked")
  public void generatedCsvMatchesDeclaredEncoding() throws Exception {
    String name = "encoding";
    Resource resource = new Resource();
    resource.setShortname(name);
    resource.setCoreType(CAMTRAP_DP);
    resource.setDataPackageIdentifier(CAMTRAP_DP);
    resource.setDataPackageMetadataVersion(BigDecimal.ONE);

    DataDir dataDir = DataDir.buildFromString(tempDir.toString());
    Files.writeString(dataDir.resourceDatapackageMetadataFile(name, CAMTRAP_DP).toPath(),
        "{\"name\":\"encoding\",\"resources\":[]}");
    Path schemaPath = tempDir.resolve("schema.json");
    Files.writeString(schemaPath, """
        {"fields":[{"name":"deploymentID","type":"string"},{"name":"locationName","type":"string"}]}
        """);
    DataPackageField deploymentId = DataPackageField.builder().name("deploymentID").build();
    DataPackageField locationName = DataPackageField.builder().name("locationName").build();
    DataPackageTableSchema table = DataPackageTableSchema.builder()
        .name("deployments").fields(List.of(deploymentId, locationName))
        .url(schemaPath.toUri().toURL()).build();
    DataPackageSchema schema = DataPackageSchema.builder()
        .name(CAMTRAP_DP).identifier(CAMTRAP_DP).tableSchemas(Set.of(table)).build();

    Source source = mock(Source.class);
    SourceManager sourceManager = mock(SourceManager.class);
    ClosableReportingIterator<String[]> rows = mock(ClosableReportingIterator.class);
    when(sourceManager.rowIterator(source)).thenReturn(rows);
    when(rows.hasNext()).thenReturn(true, true, false);
    when(rows.next()).thenReturn(new String[] {"01", "Do\u00f1ana"}, new String[] {"02", "Park"});
    resource.addDataPackageMapping(DataPackageMapping.builder()
        .dataPackageSchema(schema).dataPackageTableSchemaName(new DataPackageTableSchemaName(table.getName()))
        .source(source).fields(List.of(new DataPackageFieldMapping(0, deploymentId),
            new DataPackageFieldMapping(1, locationName))).build());

    GenerateDataPackage task =
        new GenerateDataPackage(resource, (shortname, report) -> {}, dataDir, sourceManager, mock(AppConfig.class), null);
    assertEquals(2, task.call().get("deployments"));

    try (ZipFile zip = new ZipFile(dataDir.resourceDataPackageFile(name, BigDecimal.ONE));
        var descriptor = zip.getInputStream(zip.getEntry("datapackage.json"));
        var csv = zip.getInputStream(zip.getEntry("deployments.csv"))) {
      String encoding = new ObjectMapper().readTree(descriptor).path("resources").get(0).path("encoding").asText();
      assertEquals(StandardCharsets.UTF_8.name(), encoding);
      assertEquals(List.of("deploymentID,locationName", "01,Do\u00f1ana", "02,Park"),
          new String(csv.readAllBytes(), Charset.forName(encoding)).lines().toList());
    }
  }
}
