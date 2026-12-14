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

import org.gbif.api.model.common.DOI;
import org.gbif.ipt.config.AppConfig;
import org.gbif.ipt.config.Constants;
import org.gbif.ipt.config.DataDir;
import org.gbif.ipt.model.Ipt;
import org.gbif.ipt.model.Resource;
import org.gbif.ipt.model.User;
import org.gbif.ipt.model.VersionHistory;
import org.gbif.ipt.model.Vocabulary;
import org.gbif.ipt.model.datapackage.metadata.DataPackageMetadata;
import org.gbif.ipt.model.voc.IdentifierStatus;
import org.gbif.ipt.model.voc.PublicationStatus;
import org.gbif.ipt.service.admin.ExtensionManager;
import org.gbif.ipt.service.admin.RegistrationManager;
import org.gbif.ipt.service.admin.VocabulariesManager;
import org.gbif.ipt.service.manage.MetadataReader;
import org.gbif.ipt.service.manage.PhylogeneticTreeManager;
import org.gbif.ipt.service.manage.ResourceManager;
import org.gbif.ipt.service.manage.ResourceCitationsManager;
import org.gbif.ipt.struts2.RequireManagerInterceptor;
import org.gbif.ipt.struts2.SimpleTextProvider;
import org.gbif.ipt.utils.DocBookLanguages;
import org.gbif.ipt.utils.IptFileUtils;
import org.gbif.ipt.utils.MapUtils;
import org.gbif.ipt.utils.MetadataLanguageTags;
import org.gbif.ipt.utils.XSSUtils;
import org.gbif.metadata.eml.ipt.EmlFactory;
import org.gbif.metadata.eml.ipt.model.Agent;
import org.gbif.metadata.eml.ipt.model.Citation;
import org.gbif.metadata.eml.ipt.model.Eml;
import org.gbif.metadata.eml.ipt.model.TaxonKeyword;
import org.gbif.metadata.eml.ipt.model.TaxonomicCoverage;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.Serial;
import java.math.BigDecimal;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import jakarta.inject.Inject;
import jakarta.validation.constraints.NotNull;
import javax.annotation.Nullable;
import javax.xml.parsers.ParserConfigurationException;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.xml.sax.SAXException;

import com.google.gson.Gson;
import lombok.Getter;
import lombok.Setter;

import static org.gbif.ipt.utils.MetadataUtils.metadataClassForType;

public class ResourceAction extends PortalBaseAction {

  @Serial
  private static final long serialVersionUID = 1342272643233414558L;

  private static final Logger LOG = LogManager.getLogger(ResourceAction.class);

  private static final Set<String> ISO_COUNTRY_CODES = Set.of(Locale.getISOCountries());

  private final MetadataReader metadataReader;
  private final ResourceCitationsManager citationsManager;
  private final VocabulariesManager vocabManager;
  private PhylogeneticTreeManager phylogeneticTreeManager;

  // ExtensionManager, to retrieve Extension by rowType in template
  @Getter
  private final ExtensionManager extensionManager;

  @Getter
  private List<Resource> resources;

  private Integer page = 1;

  // Returns a list of OrganizedTaxonomicCoverage that facilitate the display of the resource's TaxonomicCoverage on the UI.
  // for conveniently displaying taxonomic coverages in freemarker template
  @Getter
  private List<OrganizedTaxonomicCoverage> organizedCoverages;

  // the list of Agent Roles specific to the current locale
  @Getter
  private Map<String, String> roles;

  // the list of Preservation Methods specific to the current locale
  @Getter
  private Map<String, String> preservationMethods;

  // the list of ISO 3 letter language codes specific to the current locale
  @Getter
  private Map<String, String> languages;

  // the list of 2-letter country codes specific to the current locale
  @Getter
  private Map<String, String> countries;

  // the list of Ranks specific to the current locale
  @Getter
  private Map<String, String> ranks;

  private DataDir dataDir;

  @Getter
  @Setter
  private Eml eml;

  @Getter
  private DataPackageMetadata dpMetadata;

  private Set<Agent> mergedContacts = new LinkedHashSet<>();
  private Set<Agent> deduplicatedProjectPersonnel = new LinkedHashSet<>();
  @Getter
  private Map<String, Set<String>> contactRoles = new HashMap<>();

  @Getter
  private Map<String, Set<String>> projectPersonnelRoles = new HashMap<>();

  // Getter returns whether the version of the resource is a metadata-only resource. This is determined by the existence of
  // a DwC-A. This method is only really of importance for versions of the resource that are not the latest. For the
  // latest published version of the resource, one can just call resource.recordsPublished() and see if it's > 0.
  @Getter
  @Setter
  private boolean metadataOnly;

  @Getter
  @Setter
  private boolean preview;

  // update frequencies map
  @Getter
  private Map<String, String> frequencies;

  // map of dataset subtypes
  @Getter
  private Map<String, String> types;

  // record count for the published version (specified from version parameter)
  @Getter
  private long recordsPublishedForVersion;

  // map of record counts by extension for the published version (specified from version parameter)
  @Setter
  private Map<String, Long> recordsByExtensionForVersion = new HashMap<>();

  @Getter
  private String coreType;

  // formatted size of DwC-A for the published version
  @Getter
  private String archiveSizeForVersion;

  @Getter
  private String dataPackageSizeForVersion;

  // formatted size of EML for the published version
  @Getter
  private String emlSizeForVersion;

  @Getter
  private String metadataSizeForVersion;

  // formatted size of RTF for the published version
  @Getter
  private String rtfSizeForVersion;

  @Inject
  public ResourceAction(
      SimpleTextProvider textProvider,
      AppConfig cfg,
      RegistrationManager registrationManager,
      ResourceManager resourceManager,
      VocabulariesManager vocabManager,
      DataDir dataDir,
      ExtensionManager extensionManager,
      MetadataReader metadataReader,
      ResourceCitationsManager citationsManager) {
    super(textProvider, cfg, registrationManager, resourceManager);
    this.vocabManager = vocabManager;
    this.dataDir = dataDir;
    this.extensionManager = extensionManager;
    this.metadataReader = metadataReader;
    this.citationsManager = citationsManager;
  }

  /**
   * The papers citing the resource, for the version line; null if it isn't registered or the count hasn't been
   * fetched yet.
   */
  @Nullable
  public Long getGbifCitations() {
    return resource != null && resource.isRegistered() ? citationsManager.getCitations(resource.getKey()) : null;
  }

  @Override
  public String execute() throws Exception {
    if (resource == null) {
      return NOT_FOUND;
    }
    return SUCCESS;
  }

  /**
   * Loads a specific version of a resource's metadata from its eml-{version}.xml file located inside its resource
   * directory.
   *
   * @param shortname resource shortname
   * @param version   resource version (eml version)
   *
   * @return EML object loaded from the eml-{version}.xml file
   *
   * @throws FileNotFoundException if the eml-{version}.xml file doesn't exist, e.g. the resource was never published
   * @throws IOException if a problem occurred reading the EML file
   * @throws SAXException if a problem occurred parsing the EML file
   * @throws ParserConfigurationException if a problem occurred parsing the EML file
   */
  private Eml loadEmlFromFile(String shortname, @NotNull BigDecimal version)
    throws IOException, SAXException, ParserConfigurationException {
    Objects.requireNonNull(version);
    File emlFile = dataDir.resourceEmlFile(shortname, version);
    LOG.debug("Loading EML from file: {}", emlFile.getAbsolutePath());
    // FileInputStream, not Files.newInputStream: a missing file must be a FileNotFoundException (a 404 in detail()),
    // not a NoSuchFileException
    try (InputStream in = new FileInputStream(emlFile)) {
      return stripXSS(EmlFactory.build(in));
    }
  }

  /**
   * Loads a specific version of a resource's metadata from its datapackage-v.json file located inside its resource directory.
   * </br>
   * If no specific version is requested, the latest published version is loaded.
   * </br>
   * If there have been no published versions yet, the resource is loaded from the default datapackage.json file.
   *
   * @param shortname resource shortname
   * @param version   resource version (metadata version)
   *
   * @return DataPackageMetadata object loaded from datapackage.json file with specific version
   *
   * @throws IOException if problem occurred loading metadata file (e.g. it doesn't exist)
   */
  private DataPackageMetadata loadDataPackageMetadataFromFile(String shortname, String type, @NotNull BigDecimal version)
      throws IOException {
    Objects.requireNonNull(version);
    File metadataFile = dataDir.resourceDatapackageMetadataFile(shortname, type, version);
    DataPackageMetadata result = stripXSS(metadataReader.readValue(metadataFile, metadataClassForType(type)));

    LOG.debug("Loading metadata from file: {}", metadataFile.getAbsolutePath());
    return result;
  }

  /**
   * Return the latest published public (or registered) version, or null if the last published version was private or
   * deleted.
   * </br>
   * Important, VersionHistory goes from the latest published (first index) to the earliest published (last index).
   *
   * @param resource resource
   *
   * @return latest published public (or registered) version, or null if none found
   */
  private BigDecimal findLatestPublishedPublicVersion(Resource resource) {
    if (resource != null) {
      List<VersionHistory> history = resource.getVersionHistory();
      if (!history.isEmpty()) {
        VersionHistory latestVersion = history.get(0);
        if (!latestVersion.getPublicationStatus().equals(PublicationStatus.DELETED) && !latestVersion
          .getPublicationStatus().equals(PublicationStatus.PRIVATE)) {
          return new BigDecimal(latestVersion.getVersion());
        }
      } else if (resource.isRegistered()) {
        return resource.getMetadataVersion();
      }
    }
    return null;
  }

  /**
   * Whether a version was requested that the resource never published. Resources published before IPT 2.2 have no
   * version history; their versions can't be checked and count as known.
   *
   * @param resource resource
   * @param version  version requested, null for the latest
   *
   * @return true if the version is not in the resource's version history
   */
  private static boolean isUnknownVersion(Resource resource, @Nullable BigDecimal version) {
    return version != null
        && !resource.getVersionHistory().isEmpty()
        && resource.findVersionHistory(version) == null;
  }

  /**
   * Return the latest published version regardless of its visibility (e.g. public or private).
   * </br>
   * Important, VersionHistory goes from the latest published (first index) to the earliest published (last index).
   *
   * @param resource resource
   *
   * @return latest published public (or registered) version, or null if VersionHistory list was null or empty
   */
  private BigDecimal findLatestPublishedVersion(Resource resource) {
    if (resource != null) {
      List<VersionHistory> history = resource.getVersionHistory();
      if (!history.isEmpty()) {
        return new BigDecimal(history.get(0).getVersion());
      } else {
        return resource.getMetadataVersion();
      }
    }
    return null;
  }

  /**
   * @return publication status of specific published version, defaulting to status=private if it is not definitively
   * known
   */
  private PublicationStatus getPublishedVersionsPublicationStatus(Resource resource, BigDecimal version) {
    Objects.requireNonNull(version);
    List<VersionHistory> history = resource.getVersionHistory();
    if (!history.isEmpty()) {
      for (VersionHistory vh : history) {
        BigDecimal vhVersion = new BigDecimal(vh.getVersion());
        if (vhVersion.compareTo(version) == 0) {
          return vh.getPublicationStatus();
        }
      }
    } else if (resource.getMetadataVersion().compareTo(version) == 0) {
      return resource.getStatus();
    }
    return PublicationStatus.PRIVATE;
  }

  /**
   * Return the DOI for version requested, or null if no DOI was assigned or the resource's VersionHistory list is
   * null or empty. Important, VersionHistory goes from the latest published (first index) to the earliest published (last
   * index).
   *
   * @return DOI for published version, or null if no DOI was assigned or VersionHistory list was null or empty
   */
  public DOI findDoiAssignedToPublishedVersion() {
    if (resource != null) {
      BigDecimal versionRequested = (getVersion() == null) ? resource.getMetadataVersion() : getVersion();
      for (VersionHistory history : resource.getVersionHistory()) {
        if (history.getVersion().equalsIgnoreCase(versionRequested.toPlainString())) {
          // To be officially assigned, DOI must be public
          if (history.getStatus() == IdentifierStatus.PUBLIC) {
            return history.getDoi();
          }
        }
      }
    }
    return null;
  }

  /**
   * The name of a country, e.g. "Romania" for RO, for contact addresses on the resource page. It is given in the
   * language the metadata is written in (EML metadataLanguage), like the rest of the address, not in the visitor's
   * language; English when the metadata doesn't say (e.g. ColDP). The country vocabulary only has upper-case English
   * and Spanish names, so Java's locale data is used.
   *
   * @param code ISO 3166-1 alpha-2 code
   * @return the country's name, or the value as given when it isn't a known code (e.g. already a name)
   */
  public String getCountryName(String code) {
    String trimmed = StringUtils.trimToEmpty(code).toUpperCase(Locale.ROOT);
    if (!ISO_COUNTRY_CODES.contains(trimmed)) {
      return code;
    }
    Locale country = new Locale("", trimmed);
    String tag = eml == null ? null : MetadataLanguageTags.toTag(null, eml.getMetadataLanguage());
    Locale language = tag == null ? Locale.ENGLISH : Locale.forLanguageTag(tag);
    String name = country.getDisplayCountry(language);
    // Java has no name in that language: English
    return StringUtils.isBlank(name) || name.equals(trimmed) ? country.getDisplayCountry(Locale.ENGLISH) : name;
  }

  public Ipt getIpt() {
    if (registrationManager.getIpt() == null) {
      return new Ipt();
    }
    return registrationManager.getIpt();
  }

  public String rss() {
    String resourceShortname = req.getParameter(Constants.REQ_PARAM_RESOURCE);

    if (resourceShortname == null) {
      resources = resourceManager.latest(page, 25);
    } else {
      Resource r = resourceManager.get(resourceShortname);
      if (r != null && (r.getStatus() == PublicationStatus.PUBLIC || r.getStatus() == PublicationStatus.REGISTERED)) {
        resources = Collections.singletonList(resourceManager.get(resourceShortname));
      } else {
        resources = new ArrayList<>();
      }
    }

    return SUCCESS;
  }

  /**
   * Finish loading all details shown on the resource homepage.
   *
   * @param resource resource
   * @param eml      Eml instance
   * @param version  resource version (eml version) to load
   */
  public void finishLoadingDetail(@NotNull Resource resource, @NotNull Eml eml, @NotNull BigDecimal version) {
    // determine whether the version of resource requested is metadata-only or not (has published DwC-A or not)
    String name = resource.getShortname();
    File archiveFile = getArchiveFile(resource, version);
    if (archiveFile.exists()) {
      archiveSizeForVersion = IptFileUtils.formatSize(archiveFile.length(), 0);
    } else {
      metadataOnly = !resource.isDwcDp();
    }

    // determine EML file size
    File emlFile = dataDir.resourceEmlFile(name, version);
    emlSizeForVersion = IptFileUtils.formatSize(emlFile.length(), 0);

    // determine RTF file size
    File rtfFile = dataDir.resourceRtfFile(name, version);
    rtfSizeForVersion = IptFileUtils.formatSize(rtfFile.length(), 0);

    // find record counts for published version
    for (VersionHistory history : resource.getVersionHistory()) {
      if (version.compareTo(new BigDecimal(history.getVersion())) == 0) {
        recordsPublishedForVersion = history.getRecordsPublished();
        setRecordsByExtensionForVersion(history.getRecordsByExtension());
      }
    }

    // ensure record counts by extension always exists, defaulting to empty map
    if (recordsByExtensionForVersion == null) {
      Map<String, Long> m = new HashMap<>();
      setRecordsByExtensionForVersion(m);
    }

    // if the record count for this published version is greater than 0, but no dwca was found, it must have been
    // deleted which means that archival mode was not turned on when the proceeding version was published
    if (metadataOnly && recordsPublishedForVersion > 0 && !resource.isDwcDp()) {
      addActionWarning(getAlertText("portal.resource.version.notArchived.count",
        String.valueOf(recordsPublishedForVersion)));
    }

    // now prepare organized taxonomic coverages, facilitating UI display
    if (eml.getTaxonomicCoverages() != null) {
      organizedCoverages = constructOrganizedTaxonomicCoverages(eml.getTaxonomicCoverages());
    }
    // roles list, derived from XML vocabulary, and displayed in drop-down where new contacts are created
    roles = new LinkedHashMap<>();
    roles.putAll(vocabManager.getI18nVocab(Constants.VOCAB_URI_ROLES, getLocaleLanguage(), false));

    // preservation methods list, derived from XML vocabulary, and displayed in drop-down on Collections Data Page.
    preservationMethods = new LinkedHashMap<>();
    preservationMethods
      .putAll(vocabManager.getI18nVocab(Constants.VOCAB_URI_PRESERVATION_METHOD, getLocaleLanguage(), false));

    // languages list, derived from XML vocabulary, and displayed in drop-down on Basic Metadata page
    languages = vocabManager.getI18nVocab(Constants.VOCAB_URI_LANGUAGE, getLocaleLanguage(), true);

    // countries list, derived from XML vocabulary, and displayed in drop-down where new contacts are created
    countries = new LinkedHashMap<>();
    countries.putAll(vocabManager.getI18nVocab(Constants.VOCAB_URI_COUNTRY, getLocaleLanguage(), true));

    // ranks list, derived from XML vocabulary, and displayed on Taxonomic Coverage Page
    ranks = new LinkedHashMap<>();
    ranks.putAll(vocabManager.getI18nVocab(Constants.VOCAB_URI_RANKS, getLocaleLanguage(), false));

    // update frequencies list, derived from XML vocabulary, and displayed on Basic Metadata Page
    frequencies = new LinkedHashMap<>();
    frequencies.putAll(vocabManager.getI18nVocab(Constants.VOCAB_URI_UPDATE_FREQUENCIES, getLocaleLanguage(), false));

    // Dataset core type list, derived from XML vocabulary
    types = new LinkedHashMap<>();
    types.putAll(vocabManager.getI18nVocab(Constants.VOCAB_URI_DATASET_TYPE, getLocaleLanguage(), false));
    types = MapUtils.getMapWithLowercaseKeys(types);
    coreType = (resource.getCoreType() != null && types.containsKey(resource.getCoreType().toLowerCase()))
        ? types.get(resource.getCoreType().toLowerCase())
        : types.get(Resource.CoreRowType.OTHER.toString().toLowerCase());
  }

  private File getArchiveFile(Resource resource, BigDecimal version) {
    String name = resource.getShortname();
    return resource.isDwcDp()
        ? dataDir.resourceDataPackageFile(name, version)
        : dataDir.resourceDwcaFile(name, version);
  }

  /**
   * Finish loading all details shown on the resource homepage.
   *
   * @param resource  resource
   * @param metadata  metadata
   * @param version   resource version (eml version) to load
   */
  public void finishLoadingDetail(@NotNull Resource resource, @NotNull DataPackageMetadata metadata, @NotNull BigDecimal version) {
    String name = resource.getShortname();
    File dataPackageFile = dataDir.resourceDataPackageFile(name, version);
    // left null when there is no data package, e.g. on the preview of a never-published resource
    if (dataPackageFile.exists()) {
      dataPackageSizeForVersion = IptFileUtils.formatSize(dataPackageFile.length(), 0);
    }

    // determine metadata file size
    File metadataFile = dataDir.resourceDatapackageMetadataFile(name, resource.getCoreType(), version);
    metadataSizeForVersion = IptFileUtils.formatSize(metadataFile.length(), 0);

    // find record counts for the published version
    for (VersionHistory history : resource.getVersionHistory()) {
      if (version.compareTo(new BigDecimal(history.getVersion())) == 0) {
        recordsPublishedForVersion = history.getRecordsPublished();
        setRecordsByExtensionForVersion(history.getRecordsByExtension());
      }
    }

    if (resource.isDwcDp()) {
      languages = vocabManager.getI18nVocab(Constants.VOCAB_URI_LANGUAGE, getLocaleLanguage(), true);

      // determine EML file size
      File emlFile = dataDir.resourceEmlFile(name, version);
      emlSizeForVersion = IptFileUtils.formatSize(emlFile.length(), 0);
    }
  }

  /**
   * Preview the next published version of the resource page.
   *
   * @return Struts2 result string
   */
  public String preview() {
    if (resource == null) {
      return NOT_FOUND;
    }
    // DwC-DP resources are described by EML, so they use the EML preview below
    if (resource.isDataPackage() && !resource.isDwcDp()) {
      return previewDataPackage();
    }

    // retrieve unpublished eml.xml, using version = null
    String shortname = resource.getShortname();
    try {
      File emlFile = dataDir.resourceEmlFile(shortname);
      LOG.debug("Loading metadata from file: {}", emlFile.getAbsolutePath());
      try (InputStream in = new FileInputStream(emlFile)) {
        eml = stripXSS(EmlFactory.build(in));
      }
    } catch (FileNotFoundException e) {
      LOG.error("Metadata file version #{} for resource {} not found", getStringVersion(), shortname);
      return NOT_FOUND;
    } catch (IOException e) {
      String msg = getAlertText("portal.resource.metadata.error.load", getStringVersion(), shortname);
      LOG.error(msg);
      addActionError(msg);
      return ERROR;
    } catch (SAXException | ParserConfigurationException e) {
      String msg = getAlertText("portal.resource.eml.error.parse", getStringVersion(), shortname);
      LOG.error(msg);
      addActionError(msg);
      return ERROR;
    }

    BigDecimal nextVersion = resource.getNextVersion();
    resource = generatePreviewResource(resource, eml, nextVersion);
    finishLoadingDetail(resource, eml, nextVersion);
    setPreview(true);

    return SUCCESS;
  }

  /**
   * Preview the next published version of the datapackage resource page.
   *
   * @return Struts2 result string
   */
  private String previewDataPackage() {
    String shortname = resource.getShortname();
    String type = resource.getCoreType();
    try {
      File metadataFile = dataDir.resourceDatapackageMetadataFile(shortname, type);
      LOG.debug("Loading metadata from file: {}", metadataFile.getAbsolutePath());
      dpMetadata = metadataReader.readValue(metadataFile, metadataClassForType(type));
    } catch (FileNotFoundException e) {
      LOG.error("Metadata file version #{} for resource {} not found", getStringVersion(), shortname);
      return NOT_FOUND;
    } catch (IOException e) {
      String msg = getAlertText("portal.resource.metadata.error.load", getStringVersion(), shortname);
      LOG.error(msg);
      addActionError(msg);
      return ERROR;
    }

    BigDecimal nextVersion = resource.getNextVersion();
    resource = generatePreviewDataPackageResource(resource, dpMetadata, nextVersion);
    finishLoadingDetail(resource, dpMetadata, nextVersion);
    setPreview(true);

    return SUCCESS;
  }

  /**
   * Generate a copy of the resource, previewing what the next publication of the resource will look like.
   * This involves copying over certain fields not in EML, and then setting the version equal to next published
   * version,
   * and setting a new pubDate.
   *
   * @param resource    resource
   * @param eml         Eml
   * @param nextVersion next published version
   *
   * @return copy of the resource, previewing what the next publication of the resource will look like
   */
  private Resource generatePreviewResource(Resource resource, Eml eml, BigDecimal nextVersion) {
    Resource copy = new Resource();
    copy.setCoreType(resource.getCoreType());
    copy.setShortname(resource.getShortname());
    copy.setTitle(resource.getTitle());
    copy.setLastPublished(resource.getLastPublished());
    copy.setStatus(resource.getStatus());
    copy.setOrganisation(resource.getOrganisation());
    copy.setKey(resource.getKey());
    copy.setDataPackageIdentifier(resource.getDataPackageIdentifier());

    // update all version number and pubDate
    copy.setMetadataVersion(nextVersion);

    // update citation, if auto-generation turned on
    if (resource.isCitationAutoGenerated()) {
      Citation citation = new Citation();
      URI homepage = cfg.getResourceVersionUri(resource.getShortname(), nextVersion);
      citation.setCitation(resource.generateResourceCitation(nextVersion, homepage));
      eml.setCitation(citation);
    }

    Date releaseDate = new Date();
    copy.setLastPublished(releaseDate);
    eml.setPubDate(releaseDate);
    copy.setEml(eml);

    // create new VersionHistory
    List<VersionHistory> histories = new ArrayList<>(resource.getVersionHistory());
    copy.setVersionHistory(histories);
    VersionHistory history = new VersionHistory(nextVersion, releaseDate, PublicationStatus.PUBLIC);

    // modifiedBy
    User modifiedBy = getCurrentUser();
    if (modifiedBy != null) {
      history.setModifiedBy(modifiedBy);
    }

    // show DOI if it will go public on next publication
    if (resource.getDoi() != null && (resource.getIdentifierStatus() == IdentifierStatus.PUBLIC_PENDING_PUBLICATION
                                      || resource.getIdentifierStatus() == IdentifierStatus.PUBLIC)) {
      copy.setDoi(resource.getDoi());
      copy.setIdentifierStatus(IdentifierStatus.PUBLIC);
      history.setDoi(resource.getDoi());
      history.setStatus(IdentifierStatus.PUBLIC);
    }
    copy.addVersionHistory(history);

    return copy;
  }

  /**
   * Similar to generatePreviewResource but for datapackage resources
   */
  private Resource generatePreviewDataPackageResource(Resource resource, DataPackageMetadata metadata, BigDecimal nextVersion) {
    Resource copy = new Resource();
    copy.setCoreType(resource.getCoreType());
    copy.setShortname(resource.getShortname());
    copy.setTitle(resource.getTitle());
    copy.setLastPublished(resource.getLastPublished());
    copy.setStatus(resource.getStatus());
    copy.setOrganisation(resource.getOrganisation());
    copy.setKey(resource.getKey());
    copy.setDataPackageIdentifier(resource.getDataPackageIdentifier());

    // update all version number and pubDate
    copy.setMetadataVersion(nextVersion);

    Date releaseDate = new Date();
    copy.setLastPublished(releaseDate);
    copy.setDataPackageMetadata(metadata);

    // create new VersionHistory
    List<VersionHistory> histories = new ArrayList<>(resource.getVersionHistory());
    copy.setVersionHistory(histories);
    VersionHistory history = new VersionHistory(nextVersion, releaseDate, PublicationStatus.PUBLIC);

    // modifiedBy
    User modifiedBy = getCurrentUser();
    if (modifiedBy != null) {
      history.setModifiedBy(modifiedBy);
    }

    // show DOI if it will go public on next publication
    if (resource.getDoi() != null && (resource.getIdentifierStatus() == IdentifierStatus.PUBLIC_PENDING_PUBLICATION
        || resource.getIdentifierStatus() == IdentifierStatus.PUBLIC)) {
      copy.setDoi(resource.getDoi());
      copy.setIdentifierStatus(IdentifierStatus.PUBLIC);
      history.setDoi(resource.getDoi());
      history.setStatus(IdentifierStatus.PUBLIC);
    }
    copy.addVersionHistory(history);

    return copy;
  }

  /**
   * Load resource detail (public portal) page. If no resource version is specified, the last public published version
   * is returned.
   * </br>
   * Admin users and resource managers can see all published versions of a resource.
   * </br>
   * Non authorized users can only see published versions that were publicly available at the time of publishing, or
   * that are registered (needed for resource published prior to IPT v2.2).
   * </br>
   * Please note that changing a resource's visibility from private to public does not change the visibility of the
   * last published version.
   *
   * @return Struts2 result string
   */
  public String detail() {
    if (resource == null) {
      return NOT_FOUND;
    }
    String name = resource.getShortname();
    // a version the resource never had: not found, for everyone (not a login prompt, #3375)
    if (isUnknownVersion(resource, version)) {
      return NOT_FOUND;
    }
    try {
      // resource managers can see all published versions regardless of whether they were public or private
      if (getCurrentUser() != null && RequireManagerInterceptor.isAuthorized(getCurrentUser(), resource)) {
        version = (version == null) ? findLatestPublishedVersion(resource) : version;
        // warn user in case this version isn't publicly available
        PublicationStatus versionStatus = getPublishedVersionsPublicationStatus(resource, version);
        if (versionStatus.equals(PublicationStatus.PRIVATE)) {
          String status = getText("resource.status.private");
          addActionWarning(getAlertText("portal.resource.warning.notPublic", status.toLowerCase()));
        } else if (resource.getStatus().equals(PublicationStatus.DELETED)) {
          String status = getText("resource.status.deleted");
          addActionWarning(getAlertText("portal.resource.warning.notPublic", status.toLowerCase()));
        }
      }
      // otherwise, only published public versions can be shown
      else {
        // if no specific version was requested, find the latest published public version
        if (version == null) {
          version = findLatestPublishedPublicVersion(resource);
          if (version == null) {
            return getCurrentUser() == null ? NOT_ALLOWED : FORBIDDEN;
          }
        }
        // if a specific version was requested, ensure it was public (or registered)
        else {
          VersionHistory history = resource.findVersionHistory(version);
          if (history == null || history.getPublicationStatus().equals(PublicationStatus.PRIVATE) || history
            .getPublicationStatus().equals(PublicationStatus.DELETED)) {
            return getCurrentUser() == null ? NOT_ALLOWED : FORBIDDEN;
          }
        }
      }

      // if the specific version requested is not the latest published version, warn user
      if (resource.getLastPublishedVersionsVersion() != null
          && version.compareTo(resource.getLastPublishedVersionsVersion()) != 0) {
        addActionWarning(getAlertText("portal.resource.warning.notLatest",
            cfg.getBaseUrl() + "/resource?r=" + resource.getShortname()));
      }

      if (resource.isDataPackage()) {
        dpMetadata = loadDataPackageMetadataFromFile(name, resource.getCoreType(), version);
      } else {
        // load EML instance for version requested
        eml = loadEmlFromFile(name, version);
      }

      if (resource.isDwcDp()) {
        try {
          eml = loadEmlFromFile(name, version);
        } catch (Exception e) {
          // Catch any exception that may occur while loading EML for DWC DP separately
          LOG.error("Error loading EML version #{} for DwC DP resource {}: {}",
              getStringVersion(), name, e.getMessage());
          throw new FileNotFoundException(e.getMessage());
        }
      }
    } catch (FileNotFoundException e) {
      LOG.error("Metadata file version #{} for resource {} not found", getStringVersion(), name);
      return NOT_FOUND;
    } catch (IOException e) {
      String msg = getAlertText("portal.resource.metadata.error.load", getStringVersion(), name);
      LOG.error(msg);
      addActionError(msg);
      return ERROR;
    } catch (SAXException | ParserConfigurationException e) {
      String msg = getAlertText("portal.resource.eml.error.parse", getStringVersion(), name);
      LOG.error(msg);
      addActionError(msg);
      return ERROR;
    }

    if (resource.isDataPackage() && !resource.isDwcDp()) {
      finishLoadingDetail(resource, dpMetadata, version);
    } else {
      finishLoadingDetail(resource, eml, version);
    }

    return SUCCESS;
  }

  /**
   * Takes a list of the resource's TaxonomicCoverages, and for each one, creates a new OrganizedTaxonomicCoverage
   * that gets added to the class' list of OrganizedTaxonomicCoverage.
   *
   * @param coverages list of resource's TaxonomicCoverage
   */
  List<OrganizedTaxonomicCoverage> constructOrganizedTaxonomicCoverages(List<TaxonomicCoverage> coverages) {
    List<OrganizedTaxonomicCoverage> organizedTaxonomicCoverages = new ArrayList<>();
    for (TaxonomicCoverage coverage : coverages) {
      OrganizedTaxonomicCoverage organizedCoverage = new OrganizedTaxonomicCoverage();
      organizedCoverage.setDescription(coverage.getDescription());
      organizedCoverage.setKeywords(setOrganizedTaxonomicKeywords(coverage.getTaxonKeywords()));
      organizedTaxonomicCoverages.add(organizedCoverage);
    }
    return organizedTaxonomicCoverages;
  }

  /**
   * For each unique rank, this method constructs a new OrganizedTaxonomicKeywords that contains a list of display
   * names coming from a resource's TaxonomicCoverage's TaxonKeywords corresponding to that rank. The display name
   * consists of "scientific name (common name)". Another OrganizedTaxonomicKeywords is also created for the unknown
   * rank, that is a TaxonomicKeyword not having a rank.
   *
   * @param keywords list of resource's TaxonomicCoverage's TaxonKeywords
   *
   * @return list of OrganizedTaxonomicKeywords (one for each rank + unknown rank), or an empty list if none were added
   */
  private List<OrganizedTaxonomicKeywords> setOrganizedTaxonomicKeywords(List<TaxonKeyword> keywords) {
    List<OrganizedTaxonomicKeywords> organizedTaxonomicKeywordsList = new ArrayList<>();

    // also, we want a unique set of names corresponding to empty rank
    Set<String> uniqueNamesForEmptyRank = new HashSet<>();

    ranks = new LinkedHashMap<>();
    ranks.putAll(vocabManager.getI18nVocab(Constants.VOCAB_URI_RANKS, getLocaleLanguage(), false));

    for (String rank : ranks.keySet()) {
      OrganizedTaxonomicKeywords organizedKeywords = new OrganizedTaxonomicKeywords();
      // set rank
      organizedKeywords.setRank(rank);
      // construct display name for each TaxonKeyword, and add display name to organized keywords list
      for (TaxonKeyword keyword : keywords) {
        // add display name to appropriate list if it isn't null
        String displayName = createKeywordDisplayName(keyword);
        if (displayName != null) {
          if (rank.equalsIgnoreCase(keyword.getRank())) {
            organizedKeywords.getDisplayNames().add(displayName);
          } else if (StringUtils.trimToNull(keyword.getRank()) == null) {
            uniqueNamesForEmptyRank.add(displayName);
          }
        }
      }
      // add to list
      organizedTaxonomicKeywordsList.add(organizedKeywords);
    }
    // if there were actually some names with empty ranks, add the special OrganizedTaxonomicKeywords for empty rank
    if (!uniqueNamesForEmptyRank.isEmpty()) {
      // create special OrganizedTaxonomicKeywords for empty rank
      OrganizedTaxonomicKeywords emptyRankKeywords = new OrganizedTaxonomicKeywords();
      emptyRankKeywords.setRank("Unranked");
      emptyRankKeywords.setDisplayNames(new ArrayList<>(uniqueNamesForEmptyRank));
      organizedTaxonomicKeywordsList.add(emptyRankKeywords);
    }
    // return list
    return organizedTaxonomicKeywordsList;
  }

  /**
   * Construct display name from TaxonKeyword's scientific name and common name properties. It will look like:
   * scientific name (common name) provided both properties are not null.
   *
   * @return constructed display name or an empty string if none could be constructed
   */
  private String createKeywordDisplayName(TaxonKeyword keyword) {
    String combined = null;
    if (keyword != null) {
      String scientificName = StringUtils.trimToNull(keyword.getScientificName());
      String commonName = StringUtils.trimToNull(keyword.getCommonName());
      if (scientificName != null && commonName != null) {
        combined = scientificName + " (" + commonName + ")";
      } else if (scientificName != null) {
        combined = scientificName;
      } else if (commonName != null) {
        combined = commonName;
      }
    }
    return combined;
  }

  /**
   * Returns merged contacts. Populates collection if it's empty.
   * Puts all creators, contact, metadataProviders and associatedParties together removing duplicates.
   *
   * @return set og agents (contacts) without duplicates
   */
  public Set<Agent> getMergedContacts() {
    if (mergedContacts.isEmpty()) {
      Stream.of(eml.getCreators(), eml.getMetadataProviders(), eml.getContacts(), eml.getAssociatedParties())
          .flatMap(Collection::stream)
          .filter(Objects::nonNull)
          .filter(this::isValidAgent)
          .filter(agent -> mergedContacts.stream().filter(Objects::nonNull).noneMatch(a -> agentsMatch(a, agent)))
          .forEach(mergedContacts::add);
    }

    if (contactRoles.isEmpty()) {
      initializeContactRoles();
    }

    return mergedContacts;
  }

  /**
   * Returns deduplicated personnel. Populates collection if it's empty.
   *
   * @return set og agents (project's personnel) without duplicates
   */
  public Set<Agent> getDeduplicatedProjectPersonnel() {
    if (eml.getProject() != null && eml.getProject().getPersonnel() != null && deduplicatedProjectPersonnel.isEmpty()) {
      eml.getProject().getPersonnel()
          .stream()
          .filter(Objects::nonNull)
          .filter(agent -> deduplicatedProjectPersonnel.stream().filter(Objects::nonNull).noneMatch(a -> agentsMatch(a, agent)))
          .forEach(deduplicatedProjectPersonnel::add);
    }

    if (projectPersonnelRoles.isEmpty()) {
      initializeProjectPersonnelRoles();
    }

    return deduplicatedProjectPersonnel;
  }

  private boolean isValidAgent(Agent agent) {
    boolean isEmptyFullName = StringUtils.isEmpty(agent.getFullName());
    boolean isEmptyOrganization = StringUtils.isEmpty(agent.getOrganisation());
    if (isEmptyFullName && isEmptyOrganization) {
      LOG.debug("Contact without name and organisation left out of the contacts list");
    }
    return !isEmptyFullName || !isEmptyOrganization;
  }

  /**
   * Check two EML agents match.
   * Compares only essential fields:
   * <ol>
   *  <li>Full names must match</li>
   *  <li>If both emails are non-nulls, they must match</li>
   *  <li>If both position are non-nulls, they must match</li>
   * </ol>
   *
   * @param agent1 first agent
   * @param agent2 second agent
   * @return comparison result
   */
  private boolean agentsMatch(Agent agent1, Agent agent2) {
    boolean namesMatch = false;
    boolean emailsMatch = false;
    boolean positionsMatch;

    if (agent1.getFullName() != null && agent2.getFullName() != null) {
      namesMatch = agent1.getFullName().equals(agent2.getFullName());
    }

    if (agent1.getEmail() != null && agent2.getEmail() != null) {
      emailsMatch = true;
      if (agent1.getEmail().size() != agent2.getEmail().size()) {
        emailsMatch = false;
      } else {
        for (int i = 0; i < agent1.getEmail().size(); i++) {
          String email1 = agent1.getEmail().get(i);
          String email2 = agent2.getEmail().get(i);
          if (!email1.equalsIgnoreCase(email2)) {
            emailsMatch = false;
            break;
          }
        }
      }
    } else {
      emailsMatch = true;
    }

    if (agent1.getPosition() != null && agent2.getPosition() != null) {
      positionsMatch = agent1.getPosition().equals(agent2.getPosition());
    } else {
      positionsMatch = true;
    }

    return namesMatch && emailsMatch && positionsMatch;
  }

  /**
   * Initializes contacts' roles.
   * After deduplication contact may have several roles.
   */
  private void initializeContactRoles() {
    for (Agent agent : mergedContacts) {
      Set<String> agentRoles = new HashSet<>();
      if (eml.getCreators().stream().filter(Objects::nonNull).anyMatch(a -> agentsMatch(a, agent))) {
        agentRoles.add("originator");
      }
      if (eml.getContacts().stream().filter(Objects::nonNull).anyMatch(a -> agentsMatch(a, agent))) {
        agentRoles.add("pointOfContact");
      }
      if (eml.getMetadataProviders().stream().filter(Objects::nonNull).anyMatch(a -> agentsMatch(a, agent))) {
        agentRoles.add("metadataProvider");
      }
      eml.getAssociatedParties()
          .stream()
          .filter(Objects::nonNull)
          .filter(a -> a.getRole() != null)
          .filter(a -> agentsMatch(a, agent))
          .forEach(a -> agentRoles.add(a.getRole()));

      contactRoles.put(agent.getFullName(), agentRoles);
    }
  }

  /**
   * Initializes project personnel's roles.
   * After deduplication contact may have several roles.
   */
  private void initializeProjectPersonnelRoles() {
    if (eml.getProject() != null && eml.getProject().getPersonnel() != null) {
      for (Agent agent : eml.getProject().getPersonnel()) {
        // agent already present, just add role if not null
        if (projectPersonnelRoles.containsKey(agent.getFullName()) && StringUtils.isNotEmpty(agent.getRole())) {
          projectPersonnelRoles.get(agent.getFullName()).add(agent.getRole());
        }
        // agent not present, add agent and its role (or just empty set if role is null)
        else if (!projectPersonnelRoles.containsKey(agent.getFullName())) {
          Set<String> agentRoles = new HashSet<>();
          if (StringUtils.isNotEmpty(agent.getRole())) {
            agentRoles.add(agent.getRole());
          }
          projectPersonnelRoles.put(agent.getFullName(), agentRoles);
        }
      }
    }
  }

  /**
   * @return the largest number of records found in any extension, including the core extension
   */
  public long getMaxRecordsInExtension() {
    long count = 0;
    if (!recordsByExtensionForVersion.isEmpty()) {
      for (String rowType : recordsByExtensionForVersion.keySet()) {
        long extensionCount = recordsByExtensionForVersion.get(rowType);
        count = Math.max(extensionCount, count);
      }
    }
    return count;
  }

  /**
   * @return map of record counts by extension for published version (specified from version parameter), sorted by
   * count then by extension name for uniqueness (as two extensions can have the same count)
   */
  public LinkedHashMap<String, Long> getRecordsByExtensionOrdered() {
    LinkedHashMap<String, Long> result = new LinkedHashMap<>();
    recordsByExtensionForVersion
        .entrySet().stream()
        .sorted(Map.Entry.<String, Long>comparingByValue(Comparator.reverseOrder()).thenComparing(Map.Entry.comparingByKey()))
        .forEachOrdered(x -> result.put(x.getKey(), x.getValue()));

    return result;
  }

  /**
   * The languages of a translated resource, for the note on the other languages of the title and description on the
   * resource page (see js/docbook/multilingual-fields.js), as JSON; "null" if the metadata is not translated. Language
   * names are in the language itself (e.g. "español").
   */
  public String getTranslationsJson() {
    if (eml == null) {
      return "null";
    }
    Vocabulary languageVocabulary = vocabManager.get(Constants.VOCAB_URI_LANGUAGE);
    List<String> languages = MetadataLanguageTags.translationLanguages(languageVocabulary, eml);
    if (languages.isEmpty()) {
      return "null";
    }
    String defaultLanguage = Optional.ofNullable(
        MetadataLanguageTags.toTag(languageVocabulary, eml.getMetadataLanguage())).orElse("en");

    Map<String, String> names = new LinkedHashMap<>();
    Map<String, String> titles = new LinkedHashMap<>();
    names.put(defaultLanguage, MetadataLanguageTags.endonym(defaultLanguage));
    titles.put(defaultLanguage, eml.getTitle());
    for (String language : languages) {
      names.put(language, MetadataLanguageTags.endonym(language));
    }
    eml.getTitleTranslations().forEach((code, title) -> {
      String tag = MetadataLanguageTags.toTag(languageVocabulary, code);
      if (tag != null) {
        titles.putIfAbsent(tag, title);
      }
    });

    // languages of the description sections as written (e.g. "spa" in imported EML) to the tags above
    Map<String, String> codes = new LinkedHashMap<>();
    DocBookLanguages.split(eml.getDescription()).keySet().forEach(code -> {
      String tag = MetadataLanguageTags.toTag(languageVocabulary, code);
      if (tag != null) {
        codes.put(code, tag);
      }
    });

    Map<String, Object> settings = new LinkedHashMap<>();
    settings.put("defaultLanguage", defaultLanguage);
    settings.put("languages", languages);
    settings.put("names", names);
    settings.put("titles", titles);
    settings.put("codes", codes);
    settings.put("preferred", MetadataLanguageTags.toTag(languageVocabulary, getLocaleLanguage()));
    // Gson escapes <, >, & and ', so the JSON can be put in a script element as it is
    return new Gson().toJson(settings);
  }

  public Eml stripXSS(Eml eml) {
    if (eml == null) {
      return null;
    }

    // DocBook fields (converted to HTML in the browser)
    eml.setDescription(XSSUtils.stripDocBookXSS(eml.getDescription()));
    eml.setAcknowledgements(XSSUtils.stripDocBookXSS(eml.getAcknowledgements()));
    eml.setPurpose(XSSUtils.stripDocBookXSS(eml.getPurpose()));
    eml.setIntroduction(XSSUtils.stripDocBookXSS(eml.getIntroduction()));
    eml.setGettingStarted(XSSUtils.stripDocBookXSS(eml.getGettingStarted()));

    if (eml.getGeospatialCoverages() != null) {
      eml.getGeospatialCoverages()
          .forEach(coverage -> coverage.setDescription(XSSUtils.stripXSS(coverage.getDescription())));
    }

    if (eml.getProject() != null) {
      eml.getProject().setDescription(XSSUtils.stripXSS(eml.getProject().getDescription()));
      if (eml.getProject().getStudyAreaDescription() != null) {
        eml.getProject().getStudyAreaDescription()
            .setDescriptorValue(XSSUtils.stripXSS(eml.getProject().getStudyAreaDescription().getDescriptorValue()));
      }
      eml.getProject().setDesignDescription(XSSUtils.stripXSS(eml.getProject().getDesignDescription()));
    }

    eml.setSampleDescription(XSSUtils.stripXSS(eml.getSampleDescription()));
    eml.setStudyExtent(XSSUtils.stripXSS(eml.getStudyExtent()));
    eml.setQualityControl(XSSUtils.stripXSS(eml.getQualityControl()));
    if (eml.getMethodSteps() != null) {
      eml.getMethodSteps().replaceAll(XSSUtils::stripXSS);
    }

    eml.setAdditionalInfo(XSSUtils.stripXSS(eml.getAdditionalInfo()));
    eml.setUpdateFrequencyDescription(XSSUtils.stripXSS(eml.getUpdateFrequencyDescription()));

    return eml;
  }

  private DataPackageMetadata stripXSS(DataPackageMetadata metadata) {
    if (metadata == null) {
      return null;
    }

    metadata.setDescription(XSSUtils.stripXSS(metadata.getDescription()));

    return metadata;
  }

  @Inject
  public void setPhylogeneticTreeManager(PhylogeneticTreeManager phylogeneticTreeManager) {
    this.phylogeneticTreeManager = phylogeneticTreeManager;
  }

  /**
   * @return names of the phylogenetic tree files in the published version shown
   */
  public List<String> getPhylogeneticTrees() {
    if (phylogeneticTreeManager == null || resource == null || version == null) {
      return Collections.emptyList();
    }
    return phylogeneticTreeManager.listPublished(resource, version);
  }
}
