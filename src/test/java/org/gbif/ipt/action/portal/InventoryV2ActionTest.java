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
package org.gbif.ipt.action.portal;

import org.gbif.ipt.action.portal.InventoryV2Action.ArchiveFormatType;
import org.gbif.ipt.action.portal.InventoryV2Action.DatasetItemV2;
import org.gbif.ipt.action.portal.InventoryV2Action.MetadataFormatType;
import org.gbif.ipt.action.portal.InventoryV2Action.ResourceFormatType;
import org.gbif.ipt.config.AppConfig;
import org.gbif.ipt.config.Constants;
import org.gbif.ipt.config.DataDir;
import org.gbif.ipt.model.Resource;
import org.gbif.ipt.model.VersionHistory;
import org.gbif.ipt.model.voc.PublicationStatus;
import org.gbif.ipt.service.manage.ResourceManager;

import java.io.File;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Date;
import java.util.List;

import org.apache.struts2.interceptor.parameter.StrutsParameter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class InventoryV2ActionTest {

  private static final BigDecimal VERSION = new BigDecimal("1");

  private AppConfig cfg;
  private ResourceManager resourceManager;
  private Resource dwcDp;
  private Resource camtrap;

  @TempDir
  Path dir;

  @BeforeEach
  public void setup() throws Exception {
    File eml = new File(InventoryV2ActionTest.class.getResource("/data/eml.xml").toURI());
    File datapackage = Files.writeString(dir.resolve("datapackage-1.json"), "{\"title\": \"Camtrap title\"}").toFile();

    DataDir dataDir = mock(DataDir.class);
    when(dataDir.resourceEmlFile(anyString(), any(BigDecimal.class))).thenReturn(eml);
    when(dataDir.resourceDatapackageMetadataFile(anyString(), anyString(), any(BigDecimal.class)))
        .thenReturn(datapackage);

    cfg = mock(AppConfig.class);
    when(cfg.getDataDir()).thenReturn(dataDir);
    when(cfg.getResourceArchiveUrl(anyString())).thenAnswer(i -> "archive.do?r=" + i.getArgument(0));
    when(cfg.getResourceEmlUrl(anyString())).thenAnswer(i -> "eml.do?r=" + i.getArgument(0));
    when(cfg.getResourceDataPackageMetadataUrl(anyString())).thenAnswer(i -> "metadata.do?r=" + i.getArgument(0));

    dwcDp = publishedResource("dp", Constants.DWC_DP, Constants.DATA_PACKAGE_DWC_DP_IDENTIFIER);
    camtrap = publishedResource("ct", Constants.CAMTRAP_DP, Constants.DATA_PACKAGE_CAMTRAP_DP_IDENTIFIER);

    resourceManager = mock(ResourceManager.class);
    when(resourceManager.listPublishedPublicVersions()).thenReturn(List.of(dwcDp, camtrap));
  }

  private Resource publishedResource(String shortname, String coreType, String dataPackageIdentifier) {
    Resource resource = new Resource();
    resource.setShortname(shortname);
    resource.setCoreType(coreType);
    resource.setDataPackageIdentifier(dataPackageIdentifier);
    VersionHistory history = new VersionHistory(VERSION, PublicationStatus.PUBLIC);
    history.setReleased(new Date());
    resource.addVersionHistory(history);
    return resource;
  }

  @Test
  public void testDwcDpItemHasArchiveAndEml() {
    InventoryV2Action action = new InventoryV2Action(cfg, resourceManager);
    action.populateInventory(List.of(dwcDp));

    DatasetItemV2 item = action.getInventory().get(0);
    assertEquals(ResourceFormatType.DWC_DP, item.getFormat());
    assertEquals(1, item.getArchive().size());
    assertEquals(ArchiveFormatType.DWC_DP, item.getArchive().get(0).getType());
    assertEquals("archive.do?r=dp", item.getArchive().get(0).getUrl());
    assertEquals(1, item.getMetadata().size());
    assertEquals(MetadataFormatType.EML, item.getMetadata().get(0).getType());
    assertEquals("eml.do?r=dp", item.getMetadata().get(0).getUrl());
    assertEquals("WII Herbarium Dataset", item.getTitle());
  }

  @Test
  public void testCamtrapItemKeepsFrictionlessMetadata() {
    InventoryV2Action action = new InventoryV2Action(cfg, resourceManager);
    action.populateInventory(List.of(camtrap));

    DatasetItemV2 item = action.getInventory().get(0);
    assertEquals(ResourceFormatType.CAMTRAP_DP, item.getFormat());
    assertEquals(MetadataFormatType.FRICTIONLESS, item.getMetadata().get(0).getType());
    assertEquals("metadata.do?r=ct", item.getMetadata().get(0).getUrl());
  }

  @Test
  public void testTypeFilter() {
    assertEquals(List.of("dp"), shortnamesForType("dwc-dp"));
    assertEquals(List.of("dp"), shortnamesForType("dwcdp"));
    assertEquals(List.of("ct"), shortnamesForType("camtrap"));
    assertEquals(List.of("dp", "ct"), shortnamesForType("datapackage"));
  }

  @Test
  public void testStatusNeverListsPrivateOrDeleted() {
    InventoryV2Action action = new InventoryV2Action(cfg, resourceManager);
    action.setStatus("private");
    action.execute();
    verify(resourceManager, never()).list(any(PublicationStatus.class));
    assertEquals(2, action.getInventory().size());

    action = new InventoryV2Action(cfg, resourceManager);
    action.setStatus("registered");
    action.execute();
    verify(resourceManager).list(PublicationStatus.REGISTERED);
  }

  @Test
  public void testFiltersAreRequestParameters() throws NoSuchMethodException {
    // Struts sets only annotated setters: without it ?type= and ?status= are silently ignored
    assertNotNull(InventoryV2Action.class.getMethod("setType", String.class).getAnnotation(StrutsParameter.class));
    assertNotNull(InventoryV2Action.class.getMethod("setStatus", String.class).getAnnotation(StrutsParameter.class));
  }

  private List<String> shortnamesForType(String type) {
    InventoryV2Action action = new InventoryV2Action(cfg, resourceManager);
    action.setType(type);
    action.execute();
    return action.getInventory().stream().map(DatasetItemV2::getId).toList();
  }
}
