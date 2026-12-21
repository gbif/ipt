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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Problems found while starting the IPT, shown to admins until they are gone.
 * <p>
 * Errors of a step that can succeed later are kept under the step's key, and the step clears them when it succeeds.
 * Errors added without a key stay until restart. Failures during normal use belong on the page they happen on, not here.
 */
public class ConfigWarnings {

  private static final Logger LOG = LogManager.getLogger(ConfigWarnings.class);

  /** Proxy configured in ipt.properties. */
  public static final String PROXY = "proxy";
  /** Vocabulary list from the registry, needed to load the installed vocabularies. */
  public static final String REGISTRY_VOCABULARIES = "registry.vocabularies";
  /** Extension list from the registry, needed to install the core extensions. */
  public static final String REGISTRY_EXTENSIONS = "registry.extensions";
  /** Data package schema list from the registry, needed to install the supported schemas. */
  public static final String REGISTRY_DATA_PACKAGE_SCHEMAS = "registry.dataPackageSchemas";
  /** Vocabulary files in the data directory that couldn't be read. */
  public static final String VOCABULARY_FILES = "vocabularies.files";
  /** Latest versions of the default vocabularies, installed or updated at startup. */
  public static final String DEFAULT_VOCABULARIES = "vocabularies.defaults";
  /** Supported versions of the default data package schemas, installed or updated at startup. */
  public static final String DEFAULT_DATA_PACKAGE_SCHEMAS = "dataPackageSchemas.defaults";
  /** Public URL corrected at startup, until the registration is updated with it. */
  public static final String BASE_URL = "baseUrl";

  private static final String NO_KEY = "";

  // messages by step key, in the order the steps first failed; no duplicate messages within a step
  private final Map<String, Set<String>> startupErrors = new LinkedHashMap<>();

  public void addStartupError(Exception e) {
    if (e.getMessage() != null) {
      add(NO_KEY, e.getMessage());
    }
    LOG.warn(e);
  }

  public void addStartupError(String message) {
    add(NO_KEY, message);
  }

  public void addStartupError(String message, Exception e) {
    add(NO_KEY, message);
    LOG.warn(message, e);
  }

  /**
   * Adds an error of a startup step that can succeed later, see {@link #clearStepErrors(String)}.
   */
  public void addStepError(String key, String message) {
    add(key, message);
  }

  /**
   * Adds an error of a startup step that can succeed later, see {@link #clearStepErrors(String)}.
   */
  public void addStepError(String key, String message, Exception e) {
    add(key, message);
    LOG.warn(message, e);
  }

  private synchronized void add(String key, String message) {
    if (message != null) {
      startupErrors.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(message);
    }
  }

  /**
   * @return a copy of all startup errors, without duplicates
   */
  public synchronized List<String> getStartupErrors() {
    Set<String> all = new LinkedHashSet<>();
    startupErrors.values().forEach(all::addAll);
    return new ArrayList<>(all);
  }

  public synchronized boolean hasStartupErrors() {
    return !startupErrors.isEmpty();
  }

  /**
   * Replaces the errors of a startup step that failed again, see {@link #clearStepErrors(String)}.
   */
  public synchronized void replaceStepErrors(String key, List<String> messages) {
    startupErrors.remove(key);
    messages.forEach(m -> add(key, m));
  }

  /**
   * @return true if the startup step failed and hasn't succeeded since
   */
  public synchronized boolean hasStepErrors(String key) {
    return startupErrors.containsKey(key);
  }

  /**
   * Clears the errors of a startup step, called when the step succeeds.
   */
  public synchronized void clearStepErrors(String key) {
    if (startupErrors.remove(key) != null) {
      LOG.info("Startup problem '{}' is resolved", key);
    }
  }

  /**
   * Clears all startup errors.
   */
  public synchronized void clearStartupErrors() {
    startupErrors.clear();
  }
}
