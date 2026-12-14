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
package org.gbif.ipt.service.admin.impl;

import org.gbif.ipt.config.AppConfig;
import org.gbif.ipt.config.ConfigWarnings;
import org.gbif.ipt.config.DataDir;
import org.gbif.ipt.model.Extension;
import org.gbif.ipt.service.RegistryException;
import org.gbif.ipt.service.admin.DataPackageSchemaManager;
import org.gbif.ipt.service.admin.ExtensionManager;
import org.gbif.ipt.service.admin.VocabulariesManager;
import org.gbif.ipt.struts2.SimpleTextProvider;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class RegistryStartupStepsTest {

  private DataDir dataDir;
  private VocabulariesManager vocabManager;
  private ExtensionManager extensionManager;
  private DataPackageSchemaManager schemaManager;
  private ConfigWarnings warnings;
  private RegistryStartupSteps steps;

  @BeforeEach
  public void setup() {
    dataDir = mock(DataDir.class);
    when(dataDir.isConfigured()).thenReturn(true);
    vocabManager = mock(VocabulariesManager.class);
    extensionManager = mock(ExtensionManager.class);
    schemaManager = mock(DataPackageSchemaManager.class);
    warnings = new ConfigWarnings();
    steps = new RegistryStartupSteps(mock(AppConfig.class), dataDir, vocabManager, extensionManager, schemaManager,
        warnings, mock(SimpleTextProvider.class));
  }

  @Test
  public void testDefaultVocabulariesFailureIsKeptNotThrown() throws Exception {
    doThrow(new RegistryException(RegistryException.Type.SITE_DOWN, "http://registry", "down"))
        .when(vocabManager).installOrUpdateDefaults();

    assertFalse(steps.installDefaultVocabularies());
    assertTrue(warnings.hasStepErrors(ConfigWarnings.DEFAULT_VOCABULARIES));
  }

  @Test
  public void testRetryClearsTheStepsThatSucceed() {
    warnings.addStepError(ConfigWarnings.DEFAULT_VOCABULARIES, "Registry down");
    warnings.addStepError(ConfigWarnings.REGISTRY_EXTENSIONS, "Registry down");
    warnings.addStartupError("Resources directory cannot be read");
    // an admin installed the core extensions since
    when(extensionManager.listCore()).thenReturn(List.of(new Extension()));

    steps.runFailedSteps();

    assertFalse(warnings.hasStepErrors(ConfigWarnings.DEFAULT_VOCABULARIES));
    assertFalse(warnings.hasStepErrors(ConfigWarnings.REGISTRY_EXTENSIONS));
    // not a Registry step: stays until restart
    assertTrue(warnings.hasStartupErrors());
  }

  @Test
  public void testRetryRunsOnlyTheFailedSteps() throws Exception {
    warnings.addStepError(ConfigWarnings.DEFAULT_DATA_PACKAGE_SCHEMAS, "Registry down");

    steps.runFailedSteps();

    verify(schemaManager).installOrUpdateDefaults();
    verify(vocabManager, never()).load();
    verify(vocabManager, never()).installOrUpdateDefaults();
    verify(extensionManager, never()).installCoreTypes();
  }

  @Test
  public void testNothingRunsBeforeSetup() throws Exception {
    when(dataDir.isConfigured()).thenReturn(false);
    warnings.addStepError(ConfigWarnings.REGISTRY_VOCABULARIES, "Registry down");

    steps.runFailedSteps();

    verify(vocabManager, never()).load();
    assertTrue(warnings.hasStepErrors(ConfigWarnings.REGISTRY_VOCABULARIES));
  }
}
