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
import org.gbif.ipt.config.Constants;
import org.gbif.ipt.config.DataDir;
import org.gbif.ipt.model.Vocabulary;
import org.gbif.ipt.model.VocabularyConcept;
import org.gbif.ipt.model.VocabularyTerm;
import org.gbif.ipt.model.factory.VocabularyFactory;
import org.gbif.ipt.service.BaseManager;
import org.gbif.ipt.service.InvalidConfigException;
import org.gbif.ipt.service.RegistryException;
import org.gbif.ipt.service.admin.RegistrationManager;
import org.gbif.ipt.service.admin.VocabulariesManager;
import org.gbif.ipt.service.registry.RegistryManager;
import org.gbif.ipt.struts2.SimpleTextProvider;
import org.gbif.ipt.utils.IptFileUtils;
import org.gbif.utils.HttpClient;

import java.io.File;
import java.io.FileInputStream;
import java.io.FilenameFilter;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import jakarta.inject.Inject;
import javax.xml.parsers.ParserConfigurationException;

import org.apache.commons.io.FileUtils;
import org.apache.commons.io.IOCase;
import org.apache.commons.io.filefilter.SuffixFileFilter;
import org.apache.http.StatusLine;
import org.xml.sax.SAXException;

import static org.gbif.utils.HttpUtil.success;

/**
 * Manager for all vocabulary related methods. Keeps an internal map of locally existing and parsed vocabularies which
 * is keyed on a normed filename derived from a vocabularies URL. We use this derived filename instead of the proper
 * URL as we don't persist any more data than the extension file itself - which doesn't have its own URL embedded.
 */
public class VocabulariesManagerImpl extends BaseManager implements VocabulariesManager {

  // local lookup
  private Map<String, Vocabulary> vocabulariesById = new HashMap<>();
  // vocabularies loaded without the Registry, by file name: their resolvable URL is found from it, see get(URL)
  private final Map<String, Vocabulary> unresolvedByFileName = new HashMap<>();
  // every version the Registry lists, by its URL without the http or https scheme, as of the last load that reached it
  private final Map<String, Vocabulary> registeredByUrl = new HashMap<>();
  public static final String CONFIG_FOLDER = ".vocabularies";
  public static final String VOCAB_FILE_SUFFIX = ".vocab";
  // the schemes a vocabulary URL is compared without, see withoutHttpScheme(String)
  private static final List<String> HTTP_SCHEMES = Arrays.asList("http", "https");
  private VocabularyFactory vocabFactory;
  private final HttpClient downloader;
  private final RegistryManager registryManager;

  // these vocabularies are always updated on startup of the IPT
  private static final List<String> DEFAULT_VOCABS = Arrays.asList(
      Constants.VOCAB_URI_LANGUAGE, Constants.VOCAB_URI_COUNTRY, Constants.VOCAB_URI_DATASET_TYPE,
      Constants.VOCAB_URI_RANKS, Constants.VOCAB_URI_ROLES, Constants.VOCAB_URI_PRESERVATION_METHOD,
      Constants.VOCAB_URI_DATASET_SUBTYPES, Constants.VOCAB_URI_UPDATE_FREQUENCIES);

  private ConfigWarnings warnings;

  // create instance of BaseAction - allows class to retrieve i18n terms via getText()
  private BaseAction baseAction;

  @Inject
  public VocabulariesManagerImpl(
      AppConfig cfg,
      DataDir dataDir,
      VocabularyFactory vocabFactory,
      HttpClient client,
      RegistryManager registryManager,
      ConfigWarnings warnings,
      SimpleTextProvider textProvider,
      RegistrationManager registrationManager) {
    super(cfg, dataDir);
    this.vocabFactory = vocabFactory;
    this.downloader = client;
    this.registryManager = registryManager;
    this.warnings = warnings;
    baseAction = new BaseAction(textProvider, cfg, registrationManager);
  }

  /**
   * Uninstall vocabulary by its unique identifier.
   *
   * @param identifier identifier of vocabulary to uninstall
   */
  private void uninstall(String identifier) {
    if (vocabulariesById.containsKey(identifier)) {
      // 1. delete persisted vocab file
      Vocabulary toUninstall = vocabulariesById.get(identifier);
      // unknown without the Registry, see load()
      File f = toUninstall.getUriResolvable() == null ? null : getVocabFile(toUninstall.getUriResolvable());
      if (f == null) {
        LOG.warn("Vocabulary file unknown until the Registry can be reached - can't delete: {}", identifier);
      } else if (f.exists()) {
        f.delete();
        LOG.debug("Successfully deleted (uninstalled) vocabulary file: {}", f.getAbsolutePath());
      } else {
        LOG.warn("Vocabulary file doesn't exist locally - can't delete: {}", f.getAbsolutePath());
      }
      // 2. delete from local lookup
      vocabulariesById.remove(identifier);
    } else {
      LOG.warn("Vocabulary not installed locally, can't uninstall: {}", identifier);
    }
  }

  @Override
  public Vocabulary get(String identifier) {
    Objects.requireNonNull(identifier);
    return vocabulariesById.get(identifier);
  }

  @Override
  public Vocabulary get(URL url) {
    Objects.requireNonNull(url);
    // http and https name the same vocabulary: extensions and the Registry don't always use the same one
    String wanted = withoutHttpScheme(url.toString());
    for (Vocabulary v : list()) {
      if (v.getUriResolvable() != null && wanted.equals(withoutHttpScheme(v.getUriResolvable().toString()))) {
        return v;
      }
    }
    // loaded without the Registry: the file name is made from the URL, with either scheme if it's http or https
    List<String> candidates = wanted.equals(url.toString())
        ? List.of(wanted)
        : HTTP_SCHEMES.stream().map(scheme -> scheme + ":" + wanted).toList();
    synchronized (this) {
      for (String candidate : candidates) {
        Vocabulary v = unresolvedByFileName.remove(IptFileUtils.getSuffixedFileName(candidate, VOCAB_FILE_SUFFIX));
        if (v != null && v == vocabulariesById.get(v.getUriString())) {
          try {
            // the URL of its file, so uninstalling finds the file
            v.setUriResolvable(new URI(candidate));
            return v;
          } catch (URISyntaxException e) {
            LOG.error("Getting vocabulary by URL failed", e);
          }
        }
      }
    }
    // another registered version: extensions can name different versions of a vocabulary, only one is installed
    Vocabulary installed = getInstalledNotOlderThan(registeredByUrl.get(wanted));
    if (installed != null) {
      LOG.debug("Vocabulary {} is installed in a version no older: {}", url, installed.getUriResolvable());
    }
    return installed;
  }

  @Override
  public Map<String, String> getI18nVocab(String identifier, String lang, boolean sortAlphabetically) {
    Map<String, String> map = new LinkedHashMap<>();
    Vocabulary v = get(identifier);
    if (v != null) {
      List<VocabularyConcept> concepts;
      if (sortAlphabetically) {
        concepts = new ArrayList<>(v.getConcepts());
        final String s = lang;
        concepts.sort(Comparator.comparing(o -> (o.getPreferredTerm(s) == null ? o.getIdentifier() : o.getPreferredTerm(s).getTitle())));
      } else {
        concepts = v.getConcepts();
      }
      for (VocabularyConcept c : concepts) {
        VocabularyTerm t = c.getPreferredTerm(lang);
        map.put(c.getIdentifier(), t == null ? c.getIdentifier() : t.getTitle());
      }
    }
    if (map.isEmpty()) {
      LOG.error("Empty i18n map for vocabulary {} and language {}", identifier, lang);
    }
    return map;
  }

  @Override
  public Map<String, String> getI18nDatasetTypesVocab(String lang, boolean sortAlphabetically) {
    return getI18nVocab(Constants.VOCAB_URI_DATASET_TYPE, lang, sortAlphabetically);
  }

  @Override
  public Map<String, String> getI18nDatasetSubtypesVocab(String lang, boolean sortAlphabetically) {
    return getI18nVocab(Constants.VOCAB_URI_DATASET_SUBTYPES, lang, sortAlphabetically);
  }

  /**
   * Retrieve vocabulary file by its resolvable URI.
   *
   * @param uri resolvable URI of vocabulary to retrieve
   *
   * @return vocabulary file
   */
  private File getVocabFile(URI uri) {
    String filename = IptFileUtils.getSuffixedFileName(uri.toString(), VOCAB_FILE_SUFFIX);
    return dataDir.configFile(CONFIG_FOLDER + "/" + filename);
  }

  @Override
  public synchronized Vocabulary install(URL url) throws InvalidConfigException {
    Objects.requireNonNull(url);

    try {
      File tmpFile = download(url);
      Vocabulary vocabulary = loadFromFile(tmpFile);
      vocabulary.setUriResolvable(url.toURI());
      finishInstall(tmpFile, vocabulary);
      return vocabulary;
    } catch (InvalidConfigException e) {
      throw e;
    } catch (Exception e) {
      String msg = baseAction.getText("admin.vocabulary.install.error", new String[] {url.toString()});
      LOG.error(msg, e);
      throw new InvalidConfigException(InvalidConfigException.TYPE.INVALID_EXTENSION, msg, e);
    }
  }

  @Override
  public synchronized Vocabulary installIfAbsentOrOutdated(URL url) throws InvalidConfigException {
    Objects.requireNonNull(url);

    try {
      File tmpFile = download(url);
      Vocabulary vocabulary = loadFromFile(tmpFile);
      vocabulary.setUriResolvable(url.toURI());

      Vocabulary alreadyInstalled = get(vocabulary.getUriString());

      if (alreadyInstalled == null) {
        finishInstall(tmpFile, vocabulary);
        return vocabulariesById.get(vocabulary.getUriString());
      } else if (isNewer(vocabulary.getIssued(), alreadyInstalled.getIssued())) {
        // the downloaded version replaces the installed one
        uninstall(alreadyInstalled.getUriString());
        finishInstall(tmpFile, vocabulary);
        return vocabulariesById.get(vocabulary.getUriString());
      } else {
        // only one version is installed: the downloaded one would be lost on the next start, and downloaded again
        LOG.info("Vocabulary {} already installed (id {}) in a version no older, skipping", url,
            vocabulary.getUriString());
        FileUtils.deleteQuietly(tmpFile);
        return alreadyInstalled;
      }
    } catch (InvalidConfigException e) {
      throw e;
    } catch (Exception e) {
      String msg = baseAction.getText("admin.vocabulary.install.error", new String[] {url.toString()});
      LOG.error(msg, e);
      throw new InvalidConfigException(InvalidConfigException.TYPE.INVALID_EXTENSION, msg, e);
    }
  }

  /**
   * Whether a version is newer than another, by issued date: any version with an issued date is newer than one
   * without.
   *
   * @param issued issued date of the version
   * @param otherIssued issued date of the other version
   *
   * @return true if the version is newer
   */
  private static boolean isNewer(Date issued, Date otherIssued) {
    return issued != null && (otherIssued == null || issued.after(otherIssued));
  }

  /**
   * The installed version of a registered vocabulary, if it isn't older than the registered version.
   *
   * @param registered a registered version, or null
   *
   * @return the installed vocabulary, or null if none is installed, it is older, or registered is null
   */
  private Vocabulary getInstalledNotOlderThan(Vocabulary registered) {
    if (registered == null || registered.getUriString() == null) {
      return null;
    }
    Vocabulary installed = vocabulariesById.get(registered.getUriString());
    return installed == null || isNewer(registered.getIssued(), installed.getIssued()) ? null : installed;
  }

  /**
   * Move and rename temporary file to final version. Update vocabulary loaded into local lookup.
   *
   * @param tmpFile    downloaded vocabulary file (in temporary location with temporary filename)
   * @param vocabulary vocabulary from JSON (excluding concepts)
   *
   * @throws IOException if moving file fails
   */
  private void finishInstall(File tmpFile, Vocabulary vocabulary) throws IOException {
    Objects.requireNonNull(tmpFile);
    Objects.requireNonNull(vocabulary);
    Objects.requireNonNull(vocabulary.getUriString());

    try {
      File installedFile = getVocabFile(vocabulary.getUriResolvable());
      // never replace an existing vocabulary file. It can only be uninstalled (removed), or updated
      if (!installedFile.exists()) {
        FileUtils.moveFile(tmpFile, installedFile);
      }

      // build Vocabulary from file, so it includes concepts
      Vocabulary fromFile = loadFromFile(installedFile);
      // don't forget to set vocabulary URL (only available from JSON)
      fromFile.setUriResolvable(vocabulary.getUriResolvable());
      fromFile.setLatest(true);

      // keep vocabulary in local lookup: allowed one installed vocabulary per identifier
      vocabulariesById.put(vocabulary.getUriString(), fromFile);
    } catch (IOException e) {
      LOG.error("Installing vocabulary failed, while trying to move and rename vocabulary file: {}", e.getMessage(), e);
      throw e;
    }
  }

  /**
   * Download a vocabulary into temporary file and return it.
   *
   * @param url URL of vocabulary to download
   *
   * @return temporary file vocabulary was downloaded to, or null if it failed to be downloaded
   */
  private File download(URL url) throws IOException {
    Objects.requireNonNull(url);
    String filename = url.toString().replaceAll("[/:.]+", "_") + ".xml";
    File tmpFile = dataDir.tmpFile(filename);
    StatusLine statusLine = downloader.download(url, tmpFile);
    if (success(statusLine)) {
      LOG.info("Successfully downloaded vocabulary: {}", url);
      return tmpFile;
    } else {
      String msg =
        "Failed to download vocabulary: " + url + ". Response=" + statusLine.getStatusCode();
      LOG.error(msg);
      throw new IOException(msg);
    }
  }

  @Override
  public List<Vocabulary> list() {
    return new ArrayList<>(vocabulariesById.values());
  }

  /**
   * Loads the vocabulary files of the data directory, replacing the vocabularies loaded before.
   * <p>
   * Without the Registry's vocabulary list (it couldn't be reached, see {@link ConfigWarnings#REGISTRY_VOCABULARIES})
   * the files are loaded as they are and none is deleted: a vocabulary's resolvable URL is then found from its file
   * name when an extension asks for it (see {@link #get(URL)}), or by a later load. A vocabulary loaded before keeps
   * its resolvable URL, so the Registry failing later (the Extensions page loads them again) is no startup problem.
   */
  @Override
  public synchronized int load() {
    // null when the Registry couldn't be reached, and then why
    List<String> registryProblems = new ArrayList<>();
    Map<String, Vocabulary> fileNameToVocabulary = getFileNameToVocabularyMap(registryProblems);
    warnings.clearStepErrors(ConfigWarnings.VOCABULARY_FILES);
    unresolvedByFileName.clear();
    if (fileNameToVocabulary != null) {
      registeredByUrl.clear();
      for (Vocabulary registered : fileNameToVocabulary.values()) {
        registeredByUrl.put(withoutHttpScheme(registered.getUriResolvable().toString()), registered);
      }
    }

    File dir = dataDir.configFile(CONFIG_FOLDER);
    File[] files = dir.isDirectory()
        ? dir.listFiles((FilenameFilter) new SuffixFileFilter(VOCAB_FILE_SUFFIX, IOCase.INSENSITIVE))
        : null;
    if (files == null) {
      return 0;
    }

    // vocabularies of this load, and their files: one loaded before is not a duplicate of its own file
    Map<String, Vocabulary> loaded = new HashMap<>();
    Map<String, File> loadedFiles = new HashMap<>();
    for (File vf : files) {
      try {
        Vocabulary v = loadFromFile(vf);
        if (fileNameToVocabulary != null) {
          Vocabulary registered = fileNameToVocabulary.get(withoutHttpScheme(vf.getName()));
          if (registered == null) {
            LOG.warn("An invalid vocabulary has been encountered and will be deleted: {}", vf.getAbsolutePath());
            FileUtils.deleteQuietly(vf);
            continue;
          }
          // populate vocabulary's resolvable URI (needed in order to properly uninstall vocabulary later),
          // with the scheme of its file name: an extension may have installed it with the other one
          v.setUriResolvable(withSchemeOfFile(registered.getUriResolvable(), vf.getName()));
        } else {
          // known from an earlier load, if that one had the Registry's list or found it since
          Vocabulary before = vocabulariesById.get(v.getUriString());
          if (before != null && before.getUriResolvable() != null && vf.getName().equals(
              IptFileUtils.getSuffixedFileName(before.getUriResolvable().toString(), VOCAB_FILE_SUFFIX))) {
            v.setUriResolvable(before.getUriResolvable());
          }
        }

        Vocabulary already = loaded.get(v.getUriString());
        if (already == null) {
          // allowed one installed vocabulary per identifier
          loaded.put(v.getUriString(), v);
          loadedFiles.put(v.getUriString(), vf);
        } else {
          // Duplicate vocabulary identifier encountered on disk.
          // Keep the newest one (by issued date; fallback to filesystem modified date) and delete the other file.
          boolean keepNew = false;

          Date issuedExisting = already.getIssued();
          Date issuedNew = v.getIssued();

          if (issuedExisting == null && issuedNew != null) {
            keepNew = true;
          } else if (issuedExisting != null && issuedNew != null) {
            keepNew = issuedNew.after(issuedExisting);
          } else if (issuedExisting == null && issuedNew == null) {
            // fallback: compare filesystem modified timestamps
            keepNew = v.getModified() != null
              && already.getModified() != null
              && v.getModified().after(already.getModified());
          }

          if (keepNew) {
            File oldFile = loadedFiles.get(v.getUriString());
            loaded.put(v.getUriString(), v);
            loadedFiles.put(v.getUriString(), vf);
            LOG.info("Duplicate vocabulary {} detected; keeping newer file {} and deleting {}",
                v.getUriString(), vf.getName(), oldFile.getName());
            FileUtils.deleteQuietly(oldFile);
          } else {
            LOG.info("Duplicate vocabulary {} detected; keeping existing and deleting {}",
                v.getUriString(), vf.getName());
            FileUtils.deleteQuietly(vf);
          }
        }
      } catch (InvalidConfigException e) {
        warnings.addStepError(ConfigWarnings.VOCABULARY_FILES,
            "Failed to load vocabulary definition file: " + vf.getAbsolutePath(), e);
      }
    }

    for (Map.Entry<String, Vocabulary> entry : loaded.entrySet()) {
      if (entry.getValue().getUriResolvable() == null) {
        unresolvedByFileName.put(loadedFiles.get(entry.getKey()).getName(), entry.getValue());
      }
    }
    // a startup problem only while it matters: some vocabulary's resolvable URL is still unknown
    if (!registryProblems.isEmpty() && !unresolvedByFileName.isEmpty()) {
      warnings.replaceStepErrors(ConfigWarnings.REGISTRY_VOCABULARIES, registryProblems);
    }
    vocabulariesById.putAll(loaded);
    return loaded.size();
  }

  /**
   * Iterate through all registered vocabularies and populate a map where each key is the name of the file if it were
   * persisted, without its http or https scheme (see {@link #withoutHttpScheme(String)}), and the value is the
   * Vocabulary object.
   *
   * @param problems gets why the Registry couldn't be reached
   * @return map containing all registered vocabularies, or null if the Registry couldn't be reached or listed none
   */
  private Map<String, Vocabulary> getFileNameToVocabularyMap(List<String> problems) {
    Map<String, Vocabulary> map = new HashMap<>();
    boolean reached = false;
    try {
      for (Vocabulary v : registryManager.getVocabularies()) {
        if (v.getUriString() != null && v.getUriResolvable() != null) {
          String filename =
            IptFileUtils.getSuffixedFileName(v.getUriResolvable().toString(), VOCAB_FILE_SUFFIX);
          map.put(withoutHttpScheme(filename), v);
        }
      }
      reached = true;
      warnings.clearStepErrors(ConfigWarnings.REGISTRY_VOCABULARIES);
    } catch (RegistryException e) {
      // why the Registry error occurred, and its consequence
      String msg = RegistryException.logRegistryException(e, baseAction);
      problems.add(msg);
      LOG.error(msg, e);
      msg = baseAction.getText("admin.extensions.vocabularies.couldnt.load", new String[] {cfg.getRegistryUrl()});
      problems.add(msg);
      LOG.error(msg);
    }
    // an empty list is no reason to delete every vocabulary file either
    return reached && !map.isEmpty() ? map : null;
  }

  @Override
  public synchronized void installOrUpdateDefaults() throws InvalidConfigException, RegistryException {
    // all registered vocabularies
    List<Vocabulary> vocabularies = registryManager.getVocabularies();

    for (Vocabulary latest : getLatestDefaults(vocabularies)) {
      Vocabulary installed = null;
      for (Vocabulary vocabulary : list()) {
        if (latest.getUriString().equalsIgnoreCase(vocabulary.getUriString())) {
          installed = vocabulary;
          break;
        }
      }

      if (installed == null) {
        try {
          URL url = latest.getUriResolvable().toURL();
          try {
            install(url);
          } catch (Exception e) {
            // All are likely to be HTTP connection errors
            throw new RegistryException(url.toString(), e);
          }
        } catch (MalformedURLException e) {
          throw new InvalidConfigException(InvalidConfigException.TYPE.INVALID_VOCABULARY,
              "Vocabulary has an invalid URL: " + latest.getUriResolvable().toString());
        }
      } else {
        try {
          updateToLatest(installed, latest);
        } catch (IOException e) {
          throw new InvalidConfigException(InvalidConfigException.TYPE.INVALID_DATA_DIR,
              "Can't update default vocabulary: " + installed.getUriString(), e);
        }
      }
    }
    // update each installed vocabulary indicating whether it is the latest version (for its identifier) or not
    updateIsLatest(list(), vocabularies);
  }

  /**
   * Return the latest versions of default vocabularies (that the IPT is configured to use) from the registry.
   *
   * @return list containing latest versions of default vocabularies
   */
  private List<Vocabulary> getLatestDefaults(List<Vocabulary> registered) {
    List<Vocabulary> defaults = new ArrayList<>();
    for (Vocabulary v : registered) {
      if (v.getUriString() != null && DEFAULT_VOCABS.contains(v.getUriString()) && v.isLatest()) {
        defaults.add(v);
      }
    }

    // throw exception if not all default vocabularies could not be loaded
    if (DEFAULT_VOCABS.size() != defaults.size()) {
      String msg = "Not all default vocabularies were loaded!";
      LOG.error(msg);
      throw new InvalidConfigException(InvalidConfigException.TYPE.INVALID_DATA_DIR, msg);
    }
    return defaults;
  }

  /**
   * Load the Vocabulary object from the XML definition file.
   *
   * @param localFile vocabulary XML definition file
   *
   * @return vocabulary loaded from file
   *
   * @throws InvalidConfigException if vocabulary could not be loaded successfully
   */
  private Vocabulary loadFromFile(File localFile) throws InvalidConfigException {
    Objects.requireNonNull(localFile);
    if (!localFile.exists()) {
      throw new IllegalStateException();
    }

    try (InputStream fileIn = new FileInputStream(localFile)) {
      Vocabulary v = vocabFactory.build(fileIn);
      v.setModified(new Date(localFile.lastModified())); // filesystem date
      LOG.debug("Successfully loaded vocabulary: {}", v.getUriString());
      return v;
    } catch (IOException e) {
      LOG.error("Can't access local vocabulary file ({})", localFile.getAbsolutePath(), e);
      throw new InvalidConfigException(InvalidConfigException.TYPE.INVALID_VOCABULARY,
        "Can't access local vocabulary file");
    } catch (SAXException e) {
      LOG.error("Can't parse local extension file ({})", localFile.getAbsolutePath(), e);
      throw new InvalidConfigException(InvalidConfigException.TYPE.INVALID_VOCABULARY,
        "Can't parse local vocabulary file");
    } catch (ParserConfigurationException e) {
      LOG.error("Can't create sax parser", e);
      throw new InvalidConfigException(InvalidConfigException.TYPE.INVALID_VOCABULARY, "Can't create sax parser");
    }
  }

  /**
   * Iterate through list of installed vocabularies. Update each one, indicating if it is the latest version or not.
   */
  protected void updateIsLatest(List<Vocabulary> vocabularies, List<Vocabulary> registered) {
    if (!vocabularies.isEmpty() && !registered.isEmpty()) {
      for (Vocabulary iptVocabulary : vocabularies) {
        // is this the latest version?
        for (Vocabulary registryVocabulary : registered) {
          if (iptVocabulary.getUriString() != null && registryVocabulary.getUriString() != null) {
            String iptVocabularyId = iptVocabulary.getUriString();
            String registryVocabularyId = registryVocabulary.getUriString();
            // first compare on identifier
            if (iptVocabularyId.equalsIgnoreCase(registryVocabularyId)) {
              Date iptVocabularyIssuedDate = iptVocabulary.getIssued();
              Date registryVocabularyIssuedDate = registryVocabulary.getIssued();
              // next compare on issued date: can both be null, or issued date must be same
              if ((iptVocabularyIssuedDate == null && registryVocabularyIssuedDate == null)
                  || (iptVocabularyIssuedDate != null && registryVocabularyIssuedDate != null && iptVocabularyIssuedDate.compareTo(registryVocabularyIssuedDate) == 0)) {
                iptVocabulary.setLatest(registryVocabulary.isLatest());
              }
            }
          }
        }
        LOG.debug("Installed vocabulary with identifier {} latest={}",
            iptVocabulary.getUriString(), iptVocabulary.isLatest());
      }
    }
  }

  /**
   * Update an installed vocabulary to the latest version.
   *
   * @param installed version of vocabulary installed
   * @param latestVersion latest version of vocabulary (not installed yet)
   *
   * @throws IOException if latest version cannot be downloaded
   * @throws InvalidConfigException if latest version cannot be read
   */
  private void updateToLatest(Vocabulary installed, Vocabulary latestVersion)
    throws IOException, InvalidConfigException {
    if (installed != null && latestVersion != null) {

      boolean isNewVersion = false;
      Date issued = installed.getIssued();
      Date issuedLatest = latestVersion.getIssued();
      if (issued == null && issuedLatest != null) {
        isNewVersion = true;
      } else if (issued != null && issuedLatest != null) {
        isNewVersion = (issuedLatest.compareTo(issued) > 0); // latest version must have newer issued date
      }

      if (isNewVersion && latestVersion.getUriResolvable() != null) {
        // first download latestVersion XML file
        File tmpFile = download(latestVersion.getUriResolvable().toURL());
        // uninstall old version, then install new version
        uninstall(installed.getUriString());
        finishInstall(tmpFile, latestVersion);
      }
    }
  }

  @Override
  public synchronized void updateIfChanged() throws IOException, RegistryException {
    List<Vocabulary> installedVocabularies = list();
    List<Vocabulary> registryVocabularies = registryManager.getVocabularies();

    for (Vocabulary installed : installedVocabularies) {
      if (installed == null || installed.getUriString() == null) {
        LOG.error("Installed vocabulary is null ot does not have an ID");
      } else {
        LOG.debug("Updating vocabulary {}", installed.getUriString());

        // match vocabulary by identifier and issued date
        Vocabulary matched = null;
        boolean isMatched = false;

        for (Vocabulary rVocab : registryVocabularies) {
          if (rVocab.getUriString() != null
              && rVocab.getUriString().equalsIgnoreCase(installed.getUriString())) {
            isMatched = true;
            if (installed.getIssued() == null
                || (installed.getIssued() != null && rVocab.getIssued() != null && installed.getIssued().compareTo(rVocab.getIssued()) < 0)) {
              matched = rVocab;
              break;
            }
          }
        }

        // verify the version was updated
        if (!isMatched) {
          LOG.error("No matching vocabulary found for {}", installed.getUriString());
        } else if (matched == null) {
          LOG.debug("Vocabulary {} is already up-to-date", installed.getUriString());
        } else if (matched.getUriResolvable() == null) {
          LOG.error("Matched vocabulary {} doesn't have a URI", installed.getUriString());
        } else {
          LOG.debug("Found matching vocabulary {}", matched.getUriString());
          // the Registry's URL with the scheme of the installed file, so the update replaces that file
          URI resolvable = installed.getUriResolvable() == null
              ? matched.getUriResolvable()
              : withSchemeOfFile(matched.getUriResolvable(),
                  IptFileUtils.getSuffixedFileName(installed.getUriResolvable().toString(), VOCAB_FILE_SUFFIX));
          File vocabFile = getVocabFile(resolvable);
          boolean downloadResult = downloader.downloadIfChanged(matched.getUriResolvable().toURL(), vocabFile);

          if (downloadResult) {
            LOG.debug("Downloaded vocabulary {}", matched.getUriString());
            Vocabulary result = loadFromFile(vocabFile);
            // not in the file: without it, extensions don't find the vocabulary by URL until the next load
            result.setUriResolvable(resolvable);
            result.setLatest(matched.isLatest());
            // a newer version at another URL: its file replaces the installed one
            if (installed.getUriResolvable() != null) {
              File installedFile = getVocabFile(installed.getUriResolvable());
              if (!installedFile.equals(vocabFile)) {
                FileUtils.deleteQuietly(installedFile);
              }
            }

            // update vocabulary in local lookup
            vocabulariesById.replace(result.getUriString(), result);
          } else {
            LOG.error("Failed to download vocabulary {} from {}", matched.getUriString(), matched.getUriResolvable());
          }
        }
      }
    }
  }

  @Override
  public boolean isDefault(String uri) {
    return uri != null && DEFAULT_VOCABS.contains(uri);
  }

  /**
   * A vocabulary URL, or a file name made from one, without its http or https scheme: "https://rs.gbif.org/a.xml"
   * gives "//rs.gbif.org/a.xml" and "http_rs_gbif_org_a_xml.vocab" gives "rs_gbif_org_a_xml.vocab". Extensions and the
   * Registry don't always use the same scheme for a vocabulary.
   *
   * @param urlOrFileName vocabulary URL or file name
   *
   * @return the URL or file name without its http or https scheme
   */
  static String withoutHttpScheme(String urlOrFileName) {
    return urlOrFileName.replaceFirst("^(?i)https?[:_]", "");
  }

  /**
   * The resolvable URL of a vocabulary file: the registered URL, with the scheme its file name was made with.
   *
   * @param registered URL the Registry gives
   * @param fileName name of the vocabulary file
   *
   * @return the URL the file name is made from
   */
  private URI withSchemeOfFile(URI registered, String fileName) {
    for (String scheme : HTTP_SCHEMES) {
      if (fileName.toLowerCase().startsWith(scheme + "_") && !scheme.equalsIgnoreCase(registered.getScheme())) {
        try {
          return new URI(scheme + ":" + withoutHttpScheme(registered.toString()));
        } catch (URISyntaxException e) {
          LOG.error("Changing the scheme of vocabulary URL {} failed", registered, e);
        }
      }
    }
    return registered;
  }
}
