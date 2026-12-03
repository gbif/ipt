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

import org.gbif.ipt.action.BaseAction;
import org.gbif.ipt.config.AppConfig;
import org.gbif.ipt.config.ConfigWarnings;
import org.gbif.ipt.config.DataDir;
import org.gbif.ipt.service.InvalidConfigException;
import org.gbif.ipt.service.RegistryException;
import org.gbif.ipt.service.admin.DataPackageSchemaManager;
import org.gbif.ipt.service.admin.ExtensionManager;
import org.gbif.ipt.service.admin.VocabulariesManager;
import org.gbif.ipt.struts2.SimpleTextProvider;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * The startup steps that need the GBIF Registry. A step that fails is kept in {@link ConfigWarnings} under its key
 * and tried again on one background thread, 1 minute later and then less and less often (up to once an hour), until
 * it succeeds. A step that succeeds clears its errors, so the startup problems go away without a restart.
 */
public class RegistryStartupSteps {

  private static final Logger LOG = LogManager.getLogger(RegistryStartupSteps.class);

  // minutes before each retry; the last one repeats
  private static final List<Integer> RETRY_MINUTES = List.of(1, 2, 5, 10, 30, 60);

  private final DataDir dataDir;
  private final VocabulariesManager vocabManager;
  private final ExtensionManager extensionManager;
  private final DataPackageSchemaManager schemaManager;
  private final ConfigWarnings warnings;
  private final AppConfig cfg;
  // allows the class to retrieve i18n texts via getText()
  private final BaseAction baseAction;

  private ScheduledExecutorService executor;
  // the retry about to run, counted from 0; -1 when none is scheduled
  private int retry = -1;

  public RegistryStartupSteps(AppConfig cfg, DataDir dataDir, VocabulariesManager vocabManager,
      ExtensionManager extensionManager, DataPackageSchemaManager schemaManager, ConfigWarnings warnings,
      SimpleTextProvider textProvider) {
    this.cfg = cfg;
    this.dataDir = dataDir;
    this.vocabManager = vocabManager;
    this.extensionManager = extensionManager;
    this.schemaManager = schemaManager;
    this.warnings = warnings;
    this.baseAction = new BaseAction(textProvider, cfg, null);
  }

  /**
   * Installs or updates the default vocabularies. Unlike the vocabulary manager's own method, a failure is kept as
   * a startup problem instead of thrown, so the rest of the startup goes on.
   *
   * @return true if it succeeded
   */
  public boolean installDefaultVocabularies() {
    try {
      vocabManager.installOrUpdateDefaults();
      warnings.clearStepErrors(ConfigWarnings.DEFAULT_VOCABULARIES);
      return true;
    } catch (RegistryException e) {
      String cause = RegistryException.logRegistryException(e, baseAction);
      String consequence =
          baseAction.getText("admin.extensions.vocabularies.couldnt.load", new String[] {cfg.getRegistryUrl()});
      LOG.error("{} {}", cause, consequence);
      warnings.replaceStepErrors(ConfigWarnings.DEFAULT_VOCABULARIES, Arrays.asList(cause, consequence));
      return false;
    } catch (RuntimeException e) {
      String msg = "Failed to install or update the default vocabularies: " + e.getMessage();
      LOG.error(msg, e);
      warnings.replaceStepErrors(ConfigWarnings.DEFAULT_VOCABULARIES, Collections.singletonList(msg));
      return false;
    }
  }

  /**
   * Schedules a retry of the failed steps, unless one is scheduled already or nothing failed.
   */
  public synchronized void retryFailedSteps() {
    if (retry >= 0 || !hasFailedSteps()) {
      return;
    }
    if (executor == null) {
      executor = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "registry-startup-retry");
        // never keeps the IPT from shutting down
        t.setDaemon(true);
        return t;
      });
    }
    retry = 0;
    schedule();
  }

  /**
   * Stops the background thread (Spring destroy-method).
   */
  public synchronized void stop() {
    if (executor != null) {
      executor.shutdownNow();
      executor = null;
    }
    retry = -1;
  }

  private void schedule() {
    int minutes = RETRY_MINUTES.get(Math.min(retry, RETRY_MINUTES.size() - 1));
    executor.schedule(this::retryAndReschedule, minutes, TimeUnit.MINUTES);
    LOG.info("Startup steps that need the GBIF Registry will be tried again in {} min", minutes);
  }

  private void retryAndReschedule() {
    try {
      runFailedSteps();
    } catch (RuntimeException e) {
      LOG.error("Trying the failed startup steps again failed", e);
    }
    synchronized (this) {
      if (executor == null || executor.isShutdown()) {
        return;
      }
      if (hasFailedSteps()) {
        retry++;
        schedule();
      } else {
        LOG.info("All startup steps that need the GBIF Registry have succeeded");
        retry = -1;
        // nothing left to do: the thread ends after this task
        executor.shutdown();
        executor = null;
      }
    }
  }

  /**
   * Runs the failed steps once, in startup order.
   */
  void runFailedSteps() {
    // before setup there's nothing to load
    if (!dataDir.isConfigured()) {
      return;
    }
    if (warnings.hasStepErrors(ConfigWarnings.REGISTRY_VOCABULARIES)) {
      vocabManager.load();
    }
    if (warnings.hasStepErrors(ConfigWarnings.DEFAULT_VOCABULARIES)) {
      installDefaultVocabularies();
    }
    if (warnings.hasStepErrors(ConfigWarnings.DEFAULT_DATA_PACKAGE_SCHEMAS)) {
      schemaManager.installOrUpdateDefaults();
    }
    // setup installs the core extensions and the supported schemas; an admin may have installed them since
    if (warnings.hasStepErrors(ConfigWarnings.REGISTRY_EXTENSIONS)) {
      if (extensionManager.listCore().isEmpty()) {
        try {
          extensionManager.installCoreTypes();
        } catch (InvalidConfigException e) {
          LOG.error("Core extensions still not installed: {}", e.getMessage());
        }
      } else {
        warnings.clearStepErrors(ConfigWarnings.REGISTRY_EXTENSIONS);
      }
    }
    if (warnings.hasStepErrors(ConfigWarnings.REGISTRY_DATA_PACKAGE_SCHEMAS)) {
      if (schemaManager.list().isEmpty()) {
        try {
          schemaManager.installSupportedDataPackageSchemas();
        } catch (InvalidConfigException e) {
          LOG.error("Supported data package schemas still not installed: {}", e.getMessage());
        }
      } else {
        warnings.clearStepErrors(ConfigWarnings.REGISTRY_DATA_PACKAGE_SCHEMAS);
      }
    }
  }

  private boolean hasFailedSteps() {
    return warnings.hasStepErrors(ConfigWarnings.REGISTRY_VOCABULARIES)
        || warnings.hasStepErrors(ConfigWarnings.DEFAULT_VOCABULARIES)
        || warnings.hasStepErrors(ConfigWarnings.DEFAULT_DATA_PACKAGE_SCHEMAS)
        || warnings.hasStepErrors(ConfigWarnings.REGISTRY_EXTENSIONS)
        || warnings.hasStepErrors(ConfigWarnings.REGISTRY_DATA_PACKAGE_SCHEMAS);
  }
}
