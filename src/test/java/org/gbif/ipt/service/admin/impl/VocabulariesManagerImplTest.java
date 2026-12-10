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

import org.gbif.ipt.IptBaseTest;
import org.gbif.ipt.config.AppConfig;
import org.gbif.ipt.config.ConfigWarnings;
import org.gbif.ipt.config.Constants;
import org.gbif.ipt.config.DataDir;
import org.gbif.ipt.config.TestBeanProvider;
import org.gbif.ipt.model.Vocabulary;
import org.gbif.ipt.model.factory.VocabularyFactory;
import org.gbif.ipt.service.RegistryException;
import org.gbif.ipt.service.admin.RegistrationManager;
import org.gbif.ipt.service.admin.VocabulariesManager;
import org.gbif.ipt.service.registry.RegistryManager;
import org.gbif.ipt.service.registry.impl.RegistryManagerImpl;
import org.gbif.ipt.struts2.SimpleTextProvider;
import org.gbif.ipt.utils.IptFileUtils;
import org.gbif.utils.ExtendedResponse;
import org.gbif.utils.HttpClient;
import org.gbif.utils.file.FileUtils;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Objects;

import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParserFactory;

import org.apache.commons.io.IOUtils;
import org.apache.http.HttpResponse;
import org.apache.http.HttpStatus;
import org.apache.http.StatusLine;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.xml.sax.SAXException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class VocabulariesManagerImplTest extends IptBaseTest {

  private static File TMP_DIR;
  private VocabulariesManager manager;
  private DataDir dataDir;
  private AppConfig appConfig;

  @BeforeAll
  public static void beforeClassSetup() {
    TMP_DIR = IptFileUtils.createTempDir();
  }

  @BeforeEach
  public void setup() throws ParserConfigurationException, SAXException, IOException, URISyntaxException {
    dataDir = mock(DataDir.class);
    appConfig = new AppConfig(dataDir);
    ConfigWarnings warnings = new ConfigWarnings();

    SAXParserFactory saxf = TestBeanProvider.provideNsAwareSaxParserFactory();
    VocabularyFactory vocabularyFactory = new VocabularyFactory(saxf);

    // construct mock RegistryManager:
    // mock getVocabularies() response from Registry with local test resource (list of vocabularies from thesauri_sandbox.json)
    HttpClient mockHttpClient = mock(HttpClient.class);
    HttpResponse mockResponse = mock(HttpResponse.class);
    ExtendedResponse extResponse = new ExtendedResponse(mockResponse);
    extResponse.setContent(
      IOUtils.toString(
          Objects.requireNonNull(ExtensionManagerImplTest.class.getResourceAsStream("/responses/thesauri_sandbox.json")),
          StandardCharsets.UTF_8));
    when(mockHttpClient.get(anyString())).thenReturn(extResponse);

    // create instance of RegistryManager
    RegistryManager mockRegistryManager =
      new RegistryManagerImpl(appConfig, dataDir, mockHttpClient, saxf, mock(SimpleTextProvider.class));

    assertTrue(TMP_DIR.isDirectory());

    // copy vocabulary file to temporary directory
    File newRanksVoc = FileUtils.getClasspathFile("thesauri/rank_2015-04-24.xml");
    File datasetTypeVoc = FileUtils.getClasspathFile("thesauri/dataset_type.xml");
    File languageVoc = FileUtils.getClasspathFile("thesauri/639-2.xml");
    File countryVoc = FileUtils.getClasspathFile("thesauri/3166-1.xml");
    File roleVoc = FileUtils.getClasspathFile("thesauri/agent_role.xml");
    File frequencyVoc = FileUtils.getClasspathFile("thesauri/update_frequency.xml");
    File methodsVoc = FileUtils.getClasspathFile("thesauri/preservation_method.xml");
    File subtypesVoc = FileUtils.getClasspathFile("thesauri/dataset_subtype.xml");

    org.apache.commons.io.FileUtils.copyFileToDirectory(newRanksVoc, TMP_DIR);
    org.apache.commons.io.FileUtils.copyFileToDirectory(datasetTypeVoc, TMP_DIR);
    org.apache.commons.io.FileUtils.copyFileToDirectory(languageVoc, TMP_DIR);
    org.apache.commons.io.FileUtils.copyFileToDirectory(countryVoc, TMP_DIR);
    org.apache.commons.io.FileUtils.copyFileToDirectory(roleVoc, TMP_DIR);
    org.apache.commons.io.FileUtils.copyFileToDirectory(frequencyVoc, TMP_DIR);
    org.apache.commons.io.FileUtils.copyFileToDirectory(methodsVoc, TMP_DIR);
    org.apache.commons.io.FileUtils.copyFileToDirectory(subtypesVoc, TMP_DIR);

    File tmpNewRankVoc = new File(TMP_DIR, "rank_2015-04-24.xml");
    assertTrue(tmpNewRankVoc.exists());
    File tmpDatasetTypeVoc = new File(TMP_DIR, "dataset_type.xml");
    File tmpLanguageVoc = new File(TMP_DIR, "639-2.xml");
    File tmpCountryVoc = new File(TMP_DIR, "3166-1.xml");
    File tmpRoleVoc = new File(TMP_DIR, "agent_role.xml");
    File tmpFrequencyVoc = new File(TMP_DIR, "update_frequency.xml");
    File tmpMethodVoc = new File(TMP_DIR, "preservation_method.xml");
    File tmpSubtypeVoc = new File(TMP_DIR, "dataset_subtype.xml");

    // mock returning temporary files when looked up by their 'safe' filenames
    when(dataDir.tmpFile("http_rs_gbif_org_sandbox_vocabulary_gbif_rank_2015-04-24_xml.xml")).thenReturn(tmpNewRankVoc);
    when(dataDir.tmpFile("http_rs_gbif_org_vocabulary_gbif_dataset_type_xml.xml")).thenReturn(tmpDatasetTypeVoc);
    when(dataDir.tmpFile("http_rs_gbif_org_vocabulary_iso_639-2_xml.xml")).thenReturn(tmpLanguageVoc);
    when(dataDir.tmpFile("http_rs_gbif_org_vocabulary_iso_3166-1_alpha2_xml.xml")).thenReturn(tmpCountryVoc);
    when(dataDir.tmpFile("http_rs_gbif_org_vocabulary_gbif_agent_role_xml.xml")).thenReturn(tmpRoleVoc);
    when(dataDir.tmpFile("http_rs_gbif_org_vocabulary_eml_update_frequency_xml.xml")).thenReturn(tmpFrequencyVoc);
    when(dataDir.tmpFile("http_rs_gbif_org_vocabulary_gbif_preservation_method_xml.xml")).thenReturn(tmpMethodVoc);
    when(dataDir.tmpFile("http_rs_gbif_org_vocabulary_gbif_dataset_subtype_xml.xml")).thenReturn(tmpSubtypeVoc);

    // mock returning newly created and installed vocabulary files
    File rankInstalled = new File(TMP_DIR, "http_rs_gbif_org_vocabulary_gbif_rank.vocab");
    File datasetTypeInstalled = new File(TMP_DIR, "http_rs_gbif_org_vocabulary_gbif_datasetType.vocab");
    File languageInstalled = new File(TMP_DIR, "http_iso_org_639-2.vocab");
    File countryInstalled = new File(TMP_DIR, "http_iso_org_iso3166-1_alpha2.vocab");
    File roleInstalled = new File(TMP_DIR, "http_rs_gbif_org_vocabulary_gbif_agentRole.vocab");
    File frequencyInstalled = new File(TMP_DIR, "http_rs_gbif_org_vocabulary_eml_updateFrequency.vocab");
    File methodInstalled = new File(TMP_DIR, "http_rs_gbif_org_vocabulary_gbif_preservation_method.vocab");
    File subtypeInstalled = new File(TMP_DIR, "http_rs_gbif_org_vocabulary_gbif_datasetSubtype.vocab");

    when(dataDir.configFile(VocabulariesManagerImpl.CONFIG_FOLDER + "/http_rs_gbif_org_sandbox_vocabulary_gbif_rank_2015-04-24_xml.vocab"))
      .thenReturn(rankInstalled);
    when(
      dataDir.configFile(VocabulariesManagerImpl.CONFIG_FOLDER + "/http_rs_gbif_org_vocabulary_gbif_dataset_type_xml.vocab"))
      .thenReturn(datasetTypeInstalled);
    when(dataDir.configFile(VocabulariesManagerImpl.CONFIG_FOLDER + "/http_rs_gbif_org_vocabulary_iso_639-2_xml.vocab"))
      .thenReturn(languageInstalled);
    when(dataDir.configFile(VocabulariesManagerImpl.CONFIG_FOLDER + "/http_rs_gbif_org_vocabulary_iso_3166-1_alpha2_xml.vocab"))
      .thenReturn(countryInstalled);
    when(
      dataDir.configFile(VocabulariesManagerImpl.CONFIG_FOLDER + "/http_rs_gbif_org_vocabulary_gbif_agent_role_xml.vocab"))
      .thenReturn(roleInstalled);
    when(dataDir
      .configFile(VocabulariesManagerImpl.CONFIG_FOLDER + "/http_rs_gbif_org_vocabulary_eml_update_frequency_xml.vocab"))
      .thenReturn(frequencyInstalled);
    when(dataDir.configFile(
      VocabulariesManagerImpl.CONFIG_FOLDER + "/http_rs_gbif_org_vocabulary_gbif_preservation_method_xml.vocab"))
      .thenReturn(methodInstalled);
    when(dataDir
      .configFile(VocabulariesManagerImpl.CONFIG_FOLDER + "/http_rs_gbif_org_vocabulary_gbif_dataset_subtype_xml.vocab"))
      .thenReturn(subtypeInstalled);

    // Mock downloading vocabulary into tmpFile - we're cheating by handling the actual file already as if it
    // were downloaded already. Furthermore, mock download() response with StatusLine with 200 OK response code
    StatusLine sl = mock(StatusLine.class);
    when(sl.getStatusCode()).thenReturn(HttpStatus.SC_OK);
    when(mockHttpClient.download(any(URL.class), any(File.class))).thenReturn(sl);

    manager =
      new VocabulariesManagerImpl(appConfig, dataDir, vocabularyFactory, mockHttpClient, mockRegistryManager, warnings,
        mock(SimpleTextProvider.class), mock(RegistrationManager.class));
  }

  /**
   * Test installing default vocabularies, and ensuring they are the latest versions. After, mock having installed
   * an out-of-date vocabulary, and test updating default vocabularies to the latest versions.
   */
  @Test
  public void testInstallDefaults() throws IOException {
    assertTrue(manager.list().isEmpty());
    manager.installOrUpdateDefaults();
    assertFalse(manager.list().isEmpty());

    // verify all installed vocabularies use latest version
    for (Vocabulary v : manager.list()) {
      assertTrue(v.isLatest());
    }

    // mock installing out-of-date rank vocabulary
    for (Vocabulary v : manager.list()) {
      if (v.getUriString().equalsIgnoreCase(Constants.VOCAB_URI_RANKS)) {
        v.setIssued(null);
        v.setLatest(false);
      }
    }

    // once again, prepare mock downloaded file since the earlier version was moved above
    File newRanksVoc = FileUtils.getClasspathFile("thesauri/rank_2015-04-24.xml");
    org.apache.commons.io.FileUtils.copyFileToDirectory(newRanksVoc, TMP_DIR);
    File tmpNewRankVoc = new File(TMP_DIR, "rank_2015-04-24.xml");
    when(dataDir.tmpFile("http_rs_gbif_org_sandbox_vocabulary_gbif_rank_2015-04-24_xml.xml")).thenReturn(tmpNewRankVoc);

    // try updating all default installed vocabularies to use latest version
    manager.installOrUpdateDefaults();

    // verify all installed vocabularies use latest version
    for (Vocabulary v : manager.list()) {
      assertTrue(v.isLatest());
    }
  }

  /**
   * Test loading vocabularies into memory.
   */
  @Test
  public void testLoad() throws IOException {
    File vocabDir = new File(TMP_DIR, VocabulariesManagerImpl.CONFIG_FOLDER);
    assertTrue(vocabDir.mkdir());
    assertTrue(vocabDir.isDirectory());

    // add vocabulary to directory
    File ranksVoc = FileUtils.getClasspathFile("thesauri/rank.xml");
    File renamed = new File(vocabDir, "http_rs_gbif_org_vocabulary_gbif_rank_xml.vocab");
    org.apache.commons.io.FileUtils.copyFile(ranksVoc, renamed);
    assertTrue(renamed.exists());
    assertEquals(1, vocabDir.listFiles().length);
    when(dataDir.configFile(VocabulariesManagerImpl.CONFIG_FOLDER)).thenReturn(vocabDir);

    assertTrue(manager.list().isEmpty());
    assertEquals(1, manager.load());
    assertFalse(manager.list().isEmpty());

    Vocabulary v = manager.get("http://rs.gbif.org/vocabulary/gbif/rank");
    assertEquals("Taxonomic Rank GBIF Vocabulary", v.getTitle());
    assertEquals("http://rs.gbif.org/vocabulary/gbif/rank.xml", v.getUriResolvable().toString());
  }

  private File vocabDirWithRank(String folder) throws IOException {
    File vocabDir = new File(TMP_DIR, folder);
    assertTrue(vocabDir.mkdir());
    org.apache.commons.io.FileUtils.copyFile(FileUtils.getClasspathFile("thesauri/rank.xml"),
        new File(vocabDir, "http_rs_gbif_org_vocabulary_gbif_rank_xml.vocab"));
    when(dataDir.configFile(VocabulariesManagerImpl.CONFIG_FOLDER)).thenReturn(vocabDir);
    return vocabDir;
  }

  /**
   * Loading again (the Extensions page does) keeps the files: a vocabulary isn't a duplicate of its own file.
   */
  @Test
  public void testLoadTwiceKeepsFiles() throws IOException {
    File vocabDir = vocabDirWithRank("load-twice");
    assertEquals(1, manager.load());
    assertEquals(1, manager.load());
    assertTrue(new File(vocabDir, "http_rs_gbif_org_vocabulary_gbif_rank_xml.vocab").exists());
    assertEquals(1, manager.list().size());
  }

  /**
   * Without the Registry the files are loaded as they are, an extension finds them by URL, and a later load with the
   * Registry clears the startup problem.
   */
  @Test
  public void testLoadWithoutRegistry() throws Exception {
    File vocabDir = vocabDirWithRank("offline");
    RegistryManager registry = mock(RegistryManager.class);
    when(registry.getVocabularies())
        .thenThrow(new RegistryException(RegistryException.Type.SITE_DOWN, "http://registry", "down"));
    ConfigWarnings warnings = new ConfigWarnings();
    VocabulariesManagerImpl offline = new VocabulariesManagerImpl(appConfig, dataDir,
        new VocabularyFactory(TestBeanProvider.provideNsAwareSaxParserFactory()), mock(HttpClient.class), registry,
        warnings, mock(SimpleTextProvider.class), mock(RegistrationManager.class));

    assertEquals(1, offline.load());
    assertTrue(new File(vocabDir, "http_rs_gbif_org_vocabulary_gbif_rank_xml.vocab").exists());
    assertTrue(warnings.hasStepErrors(ConfigWarnings.REGISTRY_VOCABULARIES));
    Vocabulary rank = offline.get("http://rs.gbif.org/vocabulary/gbif/rank");
    assertNull(rank.getUriResolvable());

    // as an extension's thesaurus attribute asks for it
    assertSame(rank, offline.get(new URL("http://rs.gbif.org/vocabulary/gbif/rank.xml")));
    assertEquals("http://rs.gbif.org/vocabulary/gbif/rank.xml", rank.getUriResolvable().toString());

    Vocabulary registered = new Vocabulary();
    registered.setUriString("http://rs.gbif.org/vocabulary/gbif/rank");
    registered.setUriResolvable(new URI("http://rs.gbif.org/vocabulary/gbif/rank.xml"));
    reset(registry);
    when(registry.getVocabularies()).thenReturn(List.of(registered));
    assertEquals(1, offline.load());
    assertFalse(warnings.hasStepErrors(ConfigWarnings.REGISTRY_VOCABULARIES));

    // the Registry failing again later (the Extensions page loads them again) is no startup problem
    reset(registry);
    when(registry.getVocabularies())
        .thenThrow(new RegistryException(RegistryException.Type.SITE_DOWN, "http://registry", "down"));
    assertEquals(1, offline.load());
    assertFalse(warnings.hasStartupErrors());
    assertTrue(new File(vocabDir, "http_rs_gbif_org_vocabulary_gbif_rank_xml.vocab").exists());
    assertEquals("http://rs.gbif.org/vocabulary/gbif/rank.xml",
        offline.get("http://rs.gbif.org/vocabulary/gbif/rank").getUriResolvable().toString());
  }

  /**
   * A vocabulary an extension installed with https, while the Registry lists it with http, is kept on load and found
   * by either URL. It used to be deleted on every start and downloaded again.
   */
  @Test
  public void testLoadOtherScheme() throws Exception {
    File vocabDir = new File(TMP_DIR, "other-scheme");
    assertTrue(vocabDir.mkdir());
    File httpsFile = new File(vocabDir, "https_rs_gbif_org_vocabulary_gbif_rank_xml.vocab");
    org.apache.commons.io.FileUtils.copyFile(FileUtils.getClasspathFile("thesauri/rank.xml"), httpsFile);
    when(dataDir.configFile(VocabulariesManagerImpl.CONFIG_FOLDER)).thenReturn(vocabDir);

    assertEquals(1, manager.load());
    assertTrue(httpsFile.exists());
    Vocabulary rank = manager.get("http://rs.gbif.org/vocabulary/gbif/rank");
    // the URL of its file, so uninstalling finds the file
    assertEquals("https://rs.gbif.org/vocabulary/gbif/rank.xml", rank.getUriResolvable().toString());
    assertSame(rank, manager.get(new URL("https://rs.gbif.org/vocabulary/gbif/rank.xml")));
    assertSame(rank, manager.get(new URL("http://rs.gbif.org/vocabulary/gbif/rank.xml")));
  }

  /**
   * Without the Registry, an extension asking with the other scheme finds the file too.
   */
  @Test
  public void testLoadWithoutRegistryOtherScheme() throws Exception {
    vocabDirWithRank("offline-other-scheme");
    RegistryManager registry = mock(RegistryManager.class);
    when(registry.getVocabularies())
        .thenThrow(new RegistryException(RegistryException.Type.SITE_DOWN, "http://registry", "down"));
    VocabulariesManagerImpl offline = new VocabulariesManagerImpl(appConfig, dataDir,
        new VocabularyFactory(TestBeanProvider.provideNsAwareSaxParserFactory()), mock(HttpClient.class), registry,
        new ConfigWarnings(), mock(SimpleTextProvider.class), mock(RegistrationManager.class));

    assertEquals(1, offline.load());
    Vocabulary rank = offline.get("http://rs.gbif.org/vocabulary/gbif/rank");
    assertSame(rank, offline.get(new URL("https://rs.gbif.org/vocabulary/gbif/rank.xml")));
    // the URL of its file (http), not the one asked with
    assertEquals("http://rs.gbif.org/vocabulary/gbif/rank.xml", rank.getUriResolvable().toString());
  }

  /**
   * Without the Registry, a URL that's neither http nor https finds its file by the URL as it is.
   */
  @Test
  public void testLoadWithoutRegistryOtherProtocol() throws Exception {
    File vocabDir = new File(TMP_DIR, "offline-file-url");
    assertTrue(vocabDir.mkdir());
    org.apache.commons.io.FileUtils.copyFile(FileUtils.getClasspathFile("thesauri/rank.xml"),
        new File(vocabDir, "file_vocabularies_rank_xml.vocab"));
    when(dataDir.configFile(VocabulariesManagerImpl.CONFIG_FOLDER)).thenReturn(vocabDir);
    RegistryManager registry = mock(RegistryManager.class);
    when(registry.getVocabularies())
        .thenThrow(new RegistryException(RegistryException.Type.SITE_DOWN, "http://registry", "down"));
    VocabulariesManagerImpl offline = new VocabulariesManagerImpl(appConfig, dataDir,
        new VocabularyFactory(TestBeanProvider.provideNsAwareSaxParserFactory()), mock(HttpClient.class), registry,
        new ConfigWarnings(), mock(SimpleTextProvider.class), mock(RegistrationManager.class));

    assertEquals(1, offline.load());
    Vocabulary rank = offline.get("http://rs.gbif.org/vocabulary/gbif/rank");
    assertSame(rank, offline.get(new URL("file:/vocabularies/rank.xml")));
    assertEquals("file:/vocabularies/rank.xml", rank.getUriResolvable().toString());
  }

  @Test
  public void testWithoutHttpScheme() {
    assertEquals("//rs.gbif.org/a.xml", VocabulariesManagerImpl.withoutHttpScheme("https://rs.gbif.org/a.xml"));
    assertEquals("//rs.gbif.org/a.xml", VocabulariesManagerImpl.withoutHttpScheme("http://rs.gbif.org/a.xml"));
    assertEquals("rs_gbif_org_a_xml.vocab", VocabulariesManagerImpl.withoutHttpScheme("https_rs_gbif_org_a_xml.vocab"));
    assertEquals("rs_gbif_org_a_xml.vocab", VocabulariesManagerImpl.withoutHttpScheme("http_rs_gbif_org_a_xml.vocab"));
  }

  /**
   * An update keeps the vocabulary's URL, so extensions still find it, and replaces its installed file, even when
   * that file has the other scheme than the Registry's URL.
   */
  @Test
  public void testUpdateIfChanged() throws Exception {
    File vocabDir = new File(TMP_DIR, "update");
    // installed by an extension with https, without an issued date: any registered version is newer
    VocabulariesManagerImpl updating = updatingManager(vocabDir, "https_rs_gbif_org_vocabulary_gbif_rank_xml.vocab",
        "http://rs.gbif.org/vocabulary/gbif/rank.xml");

    assertEquals(1, updating.load());
    assertNull(updating.get("http://rs.gbif.org/vocabulary/gbif/rank").getIssued());
    updating.updateIfChanged();

    Vocabulary rank = updating.get("http://rs.gbif.org/vocabulary/gbif/rank");
    assertEquals(UPDATE_ISSUED, rank.getIssued());
    assertTrue(rank.isLatest());
    assertEquals("https://rs.gbif.org/vocabulary/gbif/rank.xml", rank.getUriResolvable().toString());
    assertSame(rank, updating.get(new URL("https://rs.gbif.org/vocabulary/gbif/rank.xml")));
    // the installed file replaced, no second one
    assertEquals(List.of("https_rs_gbif_org_vocabulary_gbif_rank_xml.vocab"), List.of(vocabDir.list()));
  }

  /**
   * A newer version registered at another URL replaces the installed file with its own.
   */
  @Test
  public void testUpdateIfChangedOtherUrl() throws Exception {
    File vocabDir = new File(TMP_DIR, "update-other-url");
    // the installed version is registered too, so the load keeps it
    Vocabulary installed = new Vocabulary();
    installed.setUriString("http://rs.gbif.org/vocabulary/gbif/rank");
    installed.setUriResolvable(new URI("http://rs.gbif.org/vocabulary/gbif/rank.xml"));
    VocabulariesManagerImpl updating = updatingManager(vocabDir, "http_rs_gbif_org_vocabulary_gbif_rank_xml.vocab",
        "http://rs.gbif.org/vocabulary/gbif/rank_2015-04-24.xml", installed);

    assertEquals(1, updating.load());
    updating.updateIfChanged();

    Vocabulary rank = updating.get("http://rs.gbif.org/vocabulary/gbif/rank");
    assertEquals(UPDATE_ISSUED, rank.getIssued());
    assertEquals("http://rs.gbif.org/vocabulary/gbif/rank_2015-04-24.xml", rank.getUriResolvable().toString());
    assertEquals(List.of("http_rs_gbif_org_vocabulary_gbif_rank_2015-04-24_xml.vocab"), List.of(vocabDir.list()));
  }

  private static final String RANK_ID = "http://rs.gbif.org/vocabulary/gbif/rank";
  private static final String RANK_OLD_URL = "http://rs.gbif.org/vocabulary/gbif/rank.xml";
  private static final String RANK_NEW_URL = "http://rs.gbif.org/vocabulary/gbif/rank_2015-04-24.xml";

  /**
   * An extension naming an older registered version of an installed vocabulary gets the installed one, without a
   * download. It used to download the older version on every start and never keep it.
   */
  @Test
  public void testGetOlderVersion() throws Exception {
    File vocabDir = new File(TMP_DIR, "older-version");
    HttpClient client = mock(HttpClient.class);
    VocabulariesManagerImpl versions = versionsManager(vocabDir,
        "http_rs_gbif_org_vocabulary_gbif_rank_2015-04-24_xml.vocab", "thesauri/rank_2015-04-24.xml", client,
        registeredRank(RANK_OLD_URL, null), registeredRank(RANK_NEW_URL, UPDATE_ISSUED));

    assertEquals(1, versions.load());
    Vocabulary rank = versions.get(RANK_ID);
    assertSame(rank, versions.get(new URL(RANK_OLD_URL)));
    assertSame(rank, versions.get(new URL("https://rs.gbif.org/vocabulary/gbif/rank.xml")));
    assertEquals(RANK_NEW_URL, rank.getUriResolvable().toString());
    verify(client, never()).download(any(URL.class), any(File.class));
  }

  /**
   * An extension naming a newer registered version isn't given the installed older one.
   */
  @Test
  public void testGetNewerVersion() throws Exception {
    File vocabDir = new File(TMP_DIR, "newer-version");
    VocabulariesManagerImpl versions = versionsManager(vocabDir, "http_rs_gbif_org_vocabulary_gbif_rank_xml.vocab",
        "thesauri/rank.xml", mock(HttpClient.class), registeredRank(RANK_OLD_URL, null),
        registeredRank(RANK_NEW_URL, UPDATE_ISSUED));

    assertEquals(1, versions.load());
    assertNull(versions.get(new URL(RANK_NEW_URL)));
  }

  /**
   * Installing a newer version replaces the installed one, file included.
   */
  @Test
  public void testInstallNewerVersion() throws Exception {
    File vocabDir = new File(TMP_DIR, "install-newer-version");
    HttpClient client = downloadingClient("thesauri/rank_2015-04-24.xml");
    VocabulariesManagerImpl versions = versionsManager(vocabDir, "http_rs_gbif_org_vocabulary_gbif_rank_xml.vocab",
        "thesauri/rank.xml", client, registeredRank(RANK_OLD_URL, null), registeredRank(RANK_NEW_URL, UPDATE_ISSUED));
    when(dataDir.tmpFile(anyString())).thenAnswer(inv -> new File(TMP_DIR, inv.getArgument(0, String.class)));

    assertEquals(1, versions.load());
    Vocabulary rank = versions.installIfAbsentOrOutdated(new URL(RANK_NEW_URL));

    assertSame(rank, versions.get(RANK_ID));
    assertEquals(UPDATE_ISSUED, rank.getIssued());
    assertSame(rank, versions.get(new URL(RANK_NEW_URL)));
    assertEquals(List.of("http_rs_gbif_org_vocabulary_gbif_rank_2015-04-24_xml.vocab"), List.of(vocabDir.list()));
  }

  /**
   * Without the Registry, installing an older version downloads it, but returns the installed one and keeps its file.
   */
  @Test
  public void testInstallOlderVersionWithoutRegistry() throws Exception {
    File vocabDir = new File(TMP_DIR, "install-older-version");
    HttpClient client = downloadingClient("thesauri/rank.xml");
    VocabulariesManagerImpl versions = versionsManager(vocabDir,
        "http_rs_gbif_org_vocabulary_gbif_rank_2015-04-24_xml.vocab", "thesauri/rank_2015-04-24.xml", client);
    File tmpFile = new File(TMP_DIR, "older-version-download.xml");
    when(dataDir.tmpFile(anyString())).thenReturn(tmpFile);

    assertEquals(1, versions.load());
    Vocabulary rank = versions.get(RANK_ID);
    assertNull(versions.get(new URL(RANK_OLD_URL)));
    assertSame(rank, versions.installIfAbsentOrOutdated(new URL(RANK_OLD_URL)));

    assertSame(rank, versions.get(RANK_ID));
    assertFalse(tmpFile.exists());
    assertEquals(List.of("http_rs_gbif_org_vocabulary_gbif_rank_2015-04-24_xml.vocab"), List.of(vocabDir.list()));
  }

  private static Vocabulary registeredRank(String url, Date issued) throws URISyntaxException {
    Vocabulary registered = new Vocabulary();
    registered.setUriString(RANK_ID);
    registered.setUriResolvable(new URI(url));
    registered.setIssued(issued);
    return registered;
  }

  /**
   * A client whose downloads give the given classpath file.
   */
  private static HttpClient downloadingClient(String classpathFile) throws IOException {
    HttpClient client = mock(HttpClient.class);
    StatusLine ok = mock(StatusLine.class);
    when(ok.getStatusCode()).thenReturn(HttpStatus.SC_OK);
    when(client.download(any(URL.class), any(File.class))).thenAnswer(inv -> {
      org.apache.commons.io.FileUtils.copyFile(FileUtils.getClasspathFile(classpathFile),
          inv.getArgument(1, File.class));
      return ok;
    });
    return client;
  }

  /**
   * A manager with the given classpath vocabulary installed in the given file, and the Registry listing the given
   * vocabularies, or unreachable if none are given.
   */
  private VocabulariesManagerImpl versionsManager(File vocabDir, String installedFileName, String classpathFile,
      HttpClient client, Vocabulary... registered) throws Exception {
    assertTrue(vocabDir.mkdir());
    org.apache.commons.io.FileUtils.copyFile(FileUtils.getClasspathFile(classpathFile),
        new File(vocabDir, installedFileName));
    when(dataDir.configFile(VocabulariesManagerImpl.CONFIG_FOLDER)).thenReturn(vocabDir);
    when(dataDir.configFile(startsWith(VocabulariesManagerImpl.CONFIG_FOLDER + "/"))).thenAnswer(
        inv -> new File(vocabDir, inv.getArgument(0, String.class).substring(
            VocabulariesManagerImpl.CONFIG_FOLDER.length() + 1)));
    RegistryManager registry = mock(RegistryManager.class);
    if (registered.length == 0) {
      when(registry.getVocabularies())
          .thenThrow(new RegistryException(RegistryException.Type.SITE_DOWN, "http://registry", "down"));
    } else {
      when(registry.getVocabularies()).thenReturn(List.of(registered));
    }
    return new VocabulariesManagerImpl(appConfig, dataDir,
        new VocabularyFactory(TestBeanProvider.provideNsAwareSaxParserFactory()), client, registry,
        new ConfigWarnings(), mock(SimpleTextProvider.class), mock(RegistrationManager.class));
  }

  private static final Date UPDATE_ISSUED = Date.from(LocalDate.of(2015, 4, 24).atStartOfDay(ZoneId.systemDefault()).toInstant());

  /**
   * A manager with rank.xml (no issued date) installed in the given file, and the Registry offering
   * rank_2015-04-24.xml at the given URL as the latest version, besides any other registered vocabularies given.
   */
  private VocabulariesManagerImpl updatingManager(File vocabDir, String installedFileName, String registeredUrl,
      Vocabulary... alsoRegistered) throws Exception {
    assertTrue(vocabDir.mkdir());
    org.apache.commons.io.FileUtils.copyFile(FileUtils.getClasspathFile("thesauri/rank.xml"),
        new File(vocabDir, installedFileName));
    when(dataDir.configFile(VocabulariesManagerImpl.CONFIG_FOLDER)).thenReturn(vocabDir);
    when(dataDir.configFile(startsWith(VocabulariesManagerImpl.CONFIG_FOLDER + "/"))).thenAnswer(
        inv -> new File(vocabDir, inv.getArgument(0, String.class).substring(
            VocabulariesManagerImpl.CONFIG_FOLDER.length() + 1)));

    Vocabulary registered = new Vocabulary();
    registered.setUriString("http://rs.gbif.org/vocabulary/gbif/rank");
    registered.setUriResolvable(new URI(registeredUrl));
    registered.setIssued(UPDATE_ISSUED);
    registered.setLatest(true);
    RegistryManager registry = mock(RegistryManager.class);
    // first: with no issued date installed, the update takes the first registered version of the vocabulary
    List<Vocabulary> vocabularies = new ArrayList<>(List.of(registered));
    vocabularies.addAll(List.of(alsoRegistered));
    when(registry.getVocabularies()).thenReturn(vocabularies);
    HttpClient client = mock(HttpClient.class);
    when(client.downloadIfChanged(any(URL.class), any(File.class))).thenAnswer(inv -> {
      org.apache.commons.io.FileUtils.copyFile(FileUtils.getClasspathFile("thesauri/rank_2015-04-24.xml"),
          inv.getArgument(1, File.class));
      return true;
    });
    return new VocabulariesManagerImpl(appConfig, dataDir,
        new VocabularyFactory(TestBeanProvider.provideNsAwareSaxParserFactory()), client, registry,
        new ConfigWarnings(), mock(SimpleTextProvider.class), mock(RegistrationManager.class));
  }
}
