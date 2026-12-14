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
package org.gbif.ipt.utils;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.xml.parsers.ParserConfigurationException;

import org.gbif.ipt.IptBaseTest;
import org.gbif.ipt.config.Constants;
import org.gbif.ipt.model.MetadataFiles;
import org.gbif.ipt.model.Resource;
import org.gbif.ipt.model.VersionHistory;
import org.gbif.ipt.model.voc.PublicationStatus;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.xml.sax.SAXException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ResourceUtilsTest extends IptBaseTest {

  /**
   * @see org.gbif.ipt.service.manage.impl.ResourceManagerImplTest#testReconstructVersion()
   */
  @Disabled("See ResourceManagerImplTest#testReconstructVersion()")
  public void testReconstructVersion() throws Exception {
  }

  /**
   * A DwC-DP version is read from its EML, also when its datapackage.json is given too, and without EML it can't be
   * reconstructed: there's no fallback to datapackage.json (#3383).
   */
  @Test
  public void testReconstructDwcDpVersionFromEml(@TempDir Path dir) throws URISyntaxException, IOException {
    File eml = new File(ResourceUtilsTest.class.getResource("/data/eml.xml").toURI());
    File datapackage = Files.writeString(dir.resolve("datapackage-1.json"), "{}").toFile();
    BigDecimal version = new BigDecimal("1");
    VersionHistory history = new VersionHistory(version, PublicationStatus.PUBLIC);

    Resource reconstructed = ResourceUtils.reconstructVersion(version, "dp", Constants.DWC_DP,
        Constants.DATA_PACKAGE_DWC_DP_IDENTIFIER, null, null, history,
        MetadataFiles.builder().eml(eml).datapackage(datapackage).build(), null);
    assertEquals("WII Herbarium Dataset", reconstructed.getTitle());

    MetadataFiles withoutEml = MetadataFiles.builder().eml(dir.resolve("eml-1.xml").toFile()).datapackage(datapackage)
        .build();
    assertThrows(IllegalArgumentException.class, () -> ResourceUtils.reconstructVersion(version, "dp",
        Constants.DWC_DP, Constants.DATA_PACKAGE_DWC_DP_IDENTIFIER, null, null, history, withoutEml, null));
  }

  @Test
  public void testAssertVersionOrder() throws ParserConfigurationException, SAXException, IOException {
    // true cases
    BigDecimal b = new BigDecimal("1.10");
    BigDecimal a = new BigDecimal("1.9");
    assertTrue(ResourceUtils.assertVersionOrder(b, a));

    b = new BigDecimal("2.0");
    a = new BigDecimal("1.300");
    assertTrue(ResourceUtils.assertVersionOrder(b, a));

    b = new BigDecimal("2.10");
    a = new BigDecimal("1.9999");
    assertTrue(ResourceUtils.assertVersionOrder(b, a));

    // false cases
    b = new BigDecimal("1.0");
    a = new BigDecimal("1.0");
    assertFalse(ResourceUtils.assertVersionOrder(b, a));

    b = new BigDecimal("1.0");
    a = new BigDecimal("1.11");
    assertFalse(ResourceUtils.assertVersionOrder(b, a));

    b = new BigDecimal("1.900");
    a = new BigDecimal("2.0");
    assertFalse(ResourceUtils.assertVersionOrder(b, a));
  }
}
