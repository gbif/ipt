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
package org.gbif.ipt.config;

import org.gbif.ipt.model.Extension;
import org.gbif.ipt.service.RegistryException;
import org.gbif.ipt.service.admin.ExtensionManager;
import org.gbif.ipt.service.registry.RegistryManager;

import java.util.Date;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class ExtensionMonitorTest {

  @Test
  public void testNewerRegisteredVersionMarksExtensionNotLatest() {
    Extension installed = extension("http://rs.tdwg.org/dwc/terms/Occurrence", new Date(1_000L));
    installed.setLatest(true);
    Extension registered = extension("http://rs.tdwg.org/dwc/terms/Occurrence", new Date(2_000L));

    monitor(List.of(installed), List.of(registered)).checkOnce();

    assertFalse(installed.isLatest());
  }

  @Test
  public void testSameVersionStaysLatest() {
    Extension installed = extension("http://rs.tdwg.org/dwc/terms/Occurrence", new Date(1_000L));
    installed.setLatest(true);
    Extension registered = extension("http://rs.tdwg.org/dwc/terms/Occurrence", new Date(1_000L));

    monitor(List.of(installed), List.of(registered)).checkOnce();

    assertTrue(installed.isLatest());
  }

  /**
   * The Registry can't be reached: the error is logged and the monitor keeps running, instead of its thread ending.
   */
  @Test
  public void testRegistryErrorDoesNotEndTheMonitor() {
    ExtensionManager extensionManager = mock(ExtensionManager.class);
    RegistryManager registryManager = mock(RegistryManager.class);
    when(registryManager.getLatestExtensions())
        .thenThrow(new RegistryException(RegistryException.Type.IO_ERROR, "https://api.gbif.org", "unreachable"));

    assertDoesNotThrow(() -> new ExtensionMonitor(extensionManager, registryManager).checkSafely());
  }

  private static ExtensionMonitor monitor(List<Extension> installed, List<Extension> registered) {
    ExtensionManager extensionManager = mock(ExtensionManager.class);
    when(extensionManager.list()).thenReturn(installed);
    RegistryManager registryManager = mock(RegistryManager.class);
    when(registryManager.getLatestExtensions()).thenReturn(registered);
    return new ExtensionMonitor(extensionManager, registryManager);
  }

  private static Extension extension(String rowType, Date issued) {
    Extension extension = new Extension();
    extension.setRowType(rowType);
    extension.setIssued(issued);
    return extension;
  }
}
