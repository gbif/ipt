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

import org.gbif.ipt.model.IptColorScheme;
import org.gbif.ipt.service.InvalidConfigException;
import org.gbif.ipt.service.InvalidConfigException.TYPE;
import org.gbif.ipt.utils.InputStreamUtils;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Writer;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.validation.constraints.NotNull;

import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.RegExUtils;
import org.apache.commons.lang3.Strings;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import lombok.Getter;

public class AppConfig {

  public enum REGISTRY_TYPE {
    PRODUCTION, DEVELOPMENT
  }

  private static final String UI_SETTINGS_FOLDER = ".uiSettings";
  /** IPT 3.0 to 3.4 colours; read only to offer them again on the Appearance page. */
  private static final String LEGACY_COLOR_SCHEME_PROPFILE = "ipt-color-scheme.properties";
  /** The colours since the light navigation bar became the default. */
  private static final String COLOR_SCHEME_PROPFILE = "ipt-color-scheme-v2.properties";
  /** Written into a new colour scheme file when it replaced an administrator's own colours; dropped on the next save. */
  private static final String COLOR_SCHEME_REPLACED_PROPERTY = "replacedCustomColours";
  protected static final String DATADIR_PROPFILE = "ipt.properties";
  static final String CLASSPATH_PROPFILE = "application.properties";
  public static final String BASEURL = "ipt.baseURL";
  public static final String AUTO_PUBLISHING_ENABLED = "ipt.autopublishing.enabled";
  public static final String AUTO_PUBLISHING_ADMIN_ONLY = "ipt.autopublishing.adminonly";
  // Since 2.1
  public static final String CORE_ROW_TYPES = "ipt.core_rowTypes";
  public static final String CORE_ROW_ID_TERMS = "ipt.core_idTerms";
  public static final String PROXY = "proxy";
  public static final String DEBUG = "debug";
  public static final String ARCHIVAL_MODE = "archivalMode";
  public static final String ARCHIVAL_LIMIT = "archivalLimit";
  public static final String ANALYTICS_KEY = "analytics.key";
  public static final String IPT_LATITUDE = "location.lat";
  public static final String IPT_LONGITUDE = "location.lon";
  public static final String DEV_VERSION = "dev.version";
  public static final String ADMIN_EMAIL = "admin.email";
  public static final String MAIL_SMTP_HOST = "mail.smtp.host";
  public static final String MAIL_SMTP_PORT = "mail.smtp.port";
  public static final String MAIL_SMTP_USERNAME = "mail.smtp.username";
  public static final String MAIL_SMTP_PASSWORD = "mail.smtp.password";
  public static final String MAIL_SMTP_STARTTLS_ENABLE = "mail.smtp.starttls.enable";
  public static final String DEFAULT_LOCALE = "defaultLocale";
  public static final String LOGO_REDIRECT_URL = "logoRedirectUrl";
  public static final String SESSION_TIMEOUT_PROPERTY = "session.timeout";
  public static final String DATAPACKAGE_FOREIGN_KEYS_VALIDATION = "datapackage.fk.validation";
  public static final String HSTS_ENABLED = "hsts.enabled";
  public static final String HSTS_MAX_AGE = "hsts.maxAge";
  public static final String HSTS_INCLUDE_SUBDOMAINS = "hsts.includeSubDomains";
  private static final String PRODUCTION_TYPE_LOCKFILE = ".gbifreg";
  public static final String BUILD_NUMBER_VARIABLE_SUFFIX = "-r${buildNumber}";
  public static final String BUILD_NUMBER_REGEX = "-r\\$\\{buildNumber\\}$|-r\\w{7}$";
  private Properties properties = new Properties();
  private IptColorScheme colorScheme;
  /** The administrator's colours from ipt-color-scheme.properties, or null if there are none or they are the defaults. */
  @Getter
  private IptColorScheme previousColorScheme;
  /** True while the new default colours replace the administrator's own colours, until Appearance is saved. */
  @Getter
  private boolean colorSchemeReplaced;
  private static final Logger LOG = LogManager.getLogger(AppConfig.class);
  @Getter
  private DataDir dataDir;
  private REGISTRY_TYPE type;

  private static final int SESSION_TIMEOUT = 60 * 60; // in seconds
  private static final long HSTS_MAX_AGE_DEFAULT = 365L * 24 * 60 * 60; // one year, in seconds
  private volatile String invalidHstsMaxAge;

  // to support compatibility with historical data directories, we default to the original hard coded
  // types that were scattered across the code.
  private static final List<String> DEFAULT_CORE_ROW_TYPES;

  // mapping of the id to the term that is the row ID
  private static final Map<String, String> DEFAULT_CORE_ROW_TYPES_ID_TERMS;
  private static final Set<Locale> IPT_SUPPORTED_LOCALES;
  private static final Set<String> IPT_SUPPORTED_LANGUAGES;

  /**
   *  Returns the core types that the application is configured to support.
   *  Exposed with static accessor to allow model objects to access this without the need for dependency
   *  injection. This is set during
   */
  @Getter
  private static List<String> coreRowTypes;
  private static Map<String, String> coreRowTypeIdTerms;

  static {
    DEFAULT_CORE_ROW_TYPES = Arrays.asList(
        Constants.DWC_ROWTYPE_OCCURRENCE,
        Constants.DWC_ROWTYPE_TAXON,
        Constants.DWC_ROWTYPE_EVENT);

    DEFAULT_CORE_ROW_TYPES_ID_TERMS = new HashMap<>();
    DEFAULT_CORE_ROW_TYPES_ID_TERMS.put(Constants.DWC_ROWTYPE_OCCURRENCE, Constants.DWC_OCCURRENCE_ID);
    DEFAULT_CORE_ROW_TYPES_ID_TERMS.put(Constants.DWC_ROWTYPE_TAXON, Constants.DWC_TAXON_ID);
    DEFAULT_CORE_ROW_TYPES_ID_TERMS.put(Constants.DWC_ROWTYPE_EVENT, Constants.DWC_EVENT_ID);

    coreRowTypes = DEFAULT_CORE_ROW_TYPES;
    coreRowTypeIdTerms = DEFAULT_CORE_ROW_TYPES_ID_TERMS;
  }

  static {
    IPT_SUPPORTED_LOCALES = new HashSet<>();
    IPT_SUPPORTED_LOCALES.add(Locale.UK); // Used to ensure a day-month-year order in formatted dates.
    IPT_SUPPORTED_LOCALES.add(Locale.FRENCH);
    IPT_SUPPORTED_LOCALES.add(Locale.CHINESE);
    IPT_SUPPORTED_LOCALES.add(Locale.JAPANESE);
    IPT_SUPPORTED_LOCALES.add(new Locale("es"));
    IPT_SUPPORTED_LOCALES.add(new Locale("pt"));
    IPT_SUPPORTED_LOCALES.add(new Locale("ru"));

    IPT_SUPPORTED_LANGUAGES = new HashSet<>();
    IPT_SUPPORTED_LANGUAGES.add("en");
    IPT_SUPPORTED_LANGUAGES.add("fr");
    IPT_SUPPORTED_LANGUAGES.add("zh");
    IPT_SUPPORTED_LANGUAGES.add("ja");
    IPT_SUPPORTED_LANGUAGES.add("es");
    IPT_SUPPORTED_LANGUAGES.add("pt");
    IPT_SUPPORTED_LANGUAGES.add("ru");
  }

  private AppConfig() {
  }

  public AppConfig(DataDir dataDir) throws InvalidConfigException {
    this.dataDir = dataDir;
    // also loaded via ConfigManager constructor if datadir was linked at startup already
    // If it wasn't, this is the only place to load at least the default classpath config settings
    loadConfig();
  }

  /** Missing property = enabled, so existing installations keep their current behavior after upgrade. */
  public boolean isAutoPublishingEnabled() {
    String value = getProperty(AUTO_PUBLISHING_ENABLED);
    return value == null || Boolean.parseBoolean(value);
  }

  public void setAutoPublishingEnabled(boolean enabled) {
    setProperty(AUTO_PUBLISHING_ENABLED, String.valueOf(enabled));
  }

  /** Missing property = false, so nothing changes for existing installations. */
  public boolean isAutoPublishingAdminOnly() {
    return Boolean.parseBoolean(getProperty(AUTO_PUBLISHING_ADMIN_ONLY));
  }

  public void setAutoPublishingAdminOnly(boolean adminOnly) {
    setProperty(AUTO_PUBLISHING_ADMIN_ONLY, String.valueOf(adminOnly));
  }

  /**
   * Returns the term to use as the ID for core.
   *
   * @return The expected field for the given core.
   */
  public static String coreIdTerm(String rowType) {
    if (coreRowTypeIdTerms.containsKey(rowType)) {
      return coreRowTypeIdTerms.get(rowType);
    } else {
      throw new IllegalArgumentException("IPT is not configured correctly to support rowType[" + rowType
          + "].  Hint: are you missing mappings for the row type and id term in the properties?");
    }
  }

  public Map<String, String> getSupportedDataSchemaNamesWithVersions() {
    // filter packages - some available only for dev!
    return Arrays.stream(SupportedDataPackageType.values())
        .filter(dp -> type != REGISTRY_TYPE.PRODUCTION || dp.isProductionType())
        .collect(Collectors.toMap(SupportedDataPackageType::getName, SupportedDataPackageType::getSupportedVersion));
  }

  /**
   * @return true if the row type is suitable for use as a core.
   */
  public static boolean isCore(String rowType) {
    return coreRowTypes.contains(rowType);
  }

  /**
   * @return the row types suitable for use as a core, the default ones first
   */
  public static List<String> getCoreRowTypes() {
    return Collections.unmodifiableList(coreRowTypes);
  }

  public boolean debug() {
    return "true".equalsIgnoreCase(properties.getProperty(DEBUG));
  }

  public boolean devMode() {
    return !"false".equalsIgnoreCase(properties.getProperty("dev.devmode"));
  }

  public String getAnalyticsKey() {
    return properties.getProperty(ANALYTICS_KEY);
  }

  public String getBaseUrl() {
    String base = properties.getProperty(BASEURL);
    while (base != null && base.endsWith("/")) {
      base = base.substring(0, base.length() - 1);
    }
    return base;
  }

  public String getAdminEmail() {
    return properties.getProperty(ADMIN_EMAIL);
  }

  public String getMailSmtpHost() {
    return properties.getProperty(MAIL_SMTP_HOST);
  }

  public String getMailSmtpPort() {
    return properties.getProperty(MAIL_SMTP_PORT);
  }

  public String getMailSmtpUsername() {
    return properties.getProperty(MAIL_SMTP_USERNAME);
  }

  public String getMailSmtpPassword() {
    return properties.getProperty(MAIL_SMTP_PASSWORD);
  }

  public boolean isMailSmtpStartTlsEnabled() {
    return Boolean.parseBoolean(properties.getProperty(MAIL_SMTP_STARTTLS_ENABLE));
  }

  public String getDefaultLocale() {
    return properties.getProperty(DEFAULT_LOCALE);
  }

  public Double getLatitude() {
    try {
      String val = properties.getProperty(IPT_LATITUDE);
      if (StringUtils.isNotBlank(val)) {
        return Double.valueOf(val);
      }
    } catch (NumberFormatException e) {
      LOG.warn("IPT latitude was invalid: {}", e.getMessage());
    }
    return null;
  }

  public Double getLongitude() {
    try {
      String val = properties.getProperty(IPT_LONGITUDE);
      if (StringUtils.isNotBlank(val)) {
        return Double.valueOf(val);
      }
    } catch (NumberFormatException e) {
      LOG.warn("IPT longitude was invalid: {}", e.getMessage());
    }
    return null;
  }

  public int getMaxThreads() {
    try {
      return Integer.parseInt(getProperty("dev.maxthreads"));
    } catch (NumberFormatException e) {
      return 3;
    }
  }

  public int getSessionTimeout() {
    String sessionTimeout = properties.getProperty(SESSION_TIMEOUT_PROPERTY);
    if (sessionTimeout != null) {
      return Integer.parseInt(sessionTimeout) * 60;
    } else {
      return SESSION_TIMEOUT;
    }
  }

  public String getProperty(String key) {
    return properties.getProperty(key);
  }

  public String getProxy() {
    return properties.getProperty(PROXY);
  }

  public REGISTRY_TYPE getRegistryType() {
    return type;
  }

  private File getRegistryTypeLockFile() {
    return dataDir.configFile(PRODUCTION_TYPE_LOCKFILE);
  }

  public String getRegistryUrl() {
    if (REGISTRY_TYPE.PRODUCTION == type) {
      return getProperty("dev.registry.url");
    }
    return getProperty("dev.registrydev.url");
  }

  /**
   * @return the GBIF Data Portal base URL, different depending on the IPT's mode
   */
  public String getPortalUrl() {
    if (REGISTRY_TYPE.PRODUCTION == type) {
      return getProperty("dev.portal.url");
    }
    return getProperty("dev.portaldev.url");
  }

  /**
   * @return the GBIF API base URL ending in /v1, different depending on the IPT's mode
   */
  public String getApiUrl() {
    if (REGISTRY_TYPE.PRODUCTION == type) {
      return getProperty("dev.api.url");
    }
    return getProperty("dev.apidev.url");
  }

  /**
   * @return DataCite base URL, depends on the IPT's mode
   */
  public String getDataCiteUrl() {
    if (REGISTRY_TYPE.PRODUCTION == type) {
      return getProperty("dev.datacite.url");
    }
    return getProperty("dev.datacitedev.url");
  }

  /**
   * @return String URI to resource's last published darwin core archive (no version number)
   */
  @NotNull
  public String getResourceArchiveUrl(@NotNull String shortname) {
    String baseUrl = getBaseUrl();
    if (StringUtils.isEmpty(baseUrl)) {
      LOG.error("IPT's base URL must not be null or empty");
      throw new RuntimeException("IPT's base URL must not be null or empty");
    }

    String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;

    return base + "/" + Constants.REQ_PATH_ARCHIVE + "?"
        + Constants.REQ_PARAM_RESOURCE + "="
        + URLEncoder.encode(shortname, StandardCharsets.UTF_8);
  }

  /**
   * @return String URI to resource's last published EML file (no version number)
   */
  @NotNull
  public String getResourceEmlUrl(@NotNull String shortname) {
    String baseUrl = getBaseUrl();
    if (StringUtils.isEmpty(baseUrl)) {
      LOG.error("IPT's base URL must not be null or empty");
      throw new RuntimeException("IPT's base URL must not be null or empty");
    }

    String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;

    return base + "/" + Constants.REQ_PATH_EML + "?"
        + Constants.REQ_PARAM_RESOURCE + "="
        + URLEncoder.encode(shortname, StandardCharsets.UTF_8);
  }

  /**
   * @return String URI to resource's last published Data Package Metadata file (no version number)
   */
  @NotNull
  public String getResourceDataPackageMetadataUrl(@NotNull String shortname) {
    String baseUrl = getBaseUrl();
    if (StringUtils.isEmpty(baseUrl)) {
      LOG.error("IPT's base URL must not be null or empty");
      throw new RuntimeException("IPT's base URL must not be null or empty");
    }

    String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;

    return base + "/" + Constants.REQ_PATH_METADATA + "?"
        + Constants.REQ_PARAM_RESOURCE + "="
        + URLEncoder.encode(shortname, StandardCharsets.UTF_8);
  }

  /**
   * @return String URI to resource's logo (no version number)
   */
  @NotNull
  public String getResourceLogoUrl(@NotNull String shortname) {
    String baseUrl = getBaseUrl();
    if (StringUtils.isEmpty(baseUrl)) {
      LOG.error("IPT's base URL must not be null or empty");
      throw new RuntimeException("IPT's base URL must not be null or empty");
    }

    String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;

    return base + "/" + Constants.REQ_PATH_LOGO + "?"
        + Constants.REQ_PARAM_RESOURCE + "="
        + URLEncoder.encode(shortname, StandardCharsets.UTF_8);
  }

  /**
   * @return String URI to resource default homepage (no version number)
   */
  @NotNull
  public String getResourceUrl(@NotNull String shortname) {
    return getResourceUri(shortname).toString();
  }

  /**
   * @return URI to resource default homepage (no version number) used in DOI registration
   */
  @NotNull
  public URI getResourceUri(@NotNull String shortname) {
    String baseUrl = getBaseUrl();
    if (StringUtils.isEmpty(baseUrl)) {
      LOG.error("IPT's base URL must not be null or empty");
      throw new RuntimeException("IPT's base URL must not be null or empty");
    }

    String path = baseUrl.endsWith("/")
        ? baseUrl + Constants.REQ_PATH_RESOURCE
        : baseUrl + "/" + Constants.REQ_PATH_RESOURCE;

    return URI.create(path + "?" + Constants.REQ_PARAM_RESOURCE + "="
        + URLEncoder.encode(shortname, StandardCharsets.UTF_8));
  }

  /**
   * @return String URI used as resource EML GUID, similar to resource homepage URI but with id param versus r param
   */
  @NotNull
  public String getResourceGuid(@NotNull String shortname) {
    String baseUrl = getBaseUrl();
    if (StringUtils.isEmpty(baseUrl)) {
      LOG.error("IPT's base URL must not be null or empty");
      throw new RuntimeException("IPT's base URL must not be null or empty");
    }

    String uri = baseUrl.endsWith("/")
        ? baseUrl + Constants.REQ_PATH_RESOURCE
        : baseUrl + "/" + Constants.REQ_PATH_RESOURCE;

    uri = uri + "?"
        + Constants.REQ_PARAM_ID + "=" + URLEncoder.encode(shortname, StandardCharsets.UTF_8);

    return uri;
  }

  /**
   * @return URI to resource homepage for a specific version of resource used in DOI registration
   */
  @NotNull
  public URI getResourceVersionUri(@NotNull String shortname, @NotNull BigDecimal version) {
    String baseUrl = getBaseUrl();
    if (StringUtils.isEmpty(baseUrl)) {
      LOG.error("IPT's base URL must not be null or empty");
      throw new RuntimeException("IPT's base URL must not be null or empty");
    }

    String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;

    String uri = baseUrl.endsWith("/")
        ? baseUrl + Constants.REQ_PATH_RESOURCE
        : baseUrl + "/" + Constants.REQ_PATH_RESOURCE;

    uri = uri + "?" + Constants.REQ_PARAM_RESOURCE + "=" + URLEncoder.encode(shortname, StandardCharsets.UTF_8)
        + "&" + Constants.REQ_PARAM_VERSION + "=" + URLEncoder.encode(version.toPlainString(), StandardCharsets.UTF_8);

    return URI.create(uri);
  }

  /**
   * Called from citations metadata page.
   *
   * @return URI to resource homepage for a specific version of resource used in DOI registration
   */
  @NotNull
  public String getResourceVersionUri(@NotNull String shortname, @NotNull String version) {
    return getResourceVersionUri(shortname, new BigDecimal(version)).toString();
  }

  public String getVersion() {
    String version = properties.getProperty(DEV_VERSION);
    // remove suffix if it was not filled
    return Strings.CS.removeEnd(version, BUILD_NUMBER_VARIABLE_SUFFIX);
  }

  public String getShortVersion() {
    String version = properties.getProperty(DEV_VERSION);
    // remove build number suffix in the end
    return RegExUtils.removePattern((CharSequence) version, BUILD_NUMBER_REGEX);
  }

  public boolean hasLocation() {
    return getLongitude() != null && getLatitude() != null;
  }

  /**
   * Checks whether the IPT has been configured to use archival mode.
   *
   * @return whether the IPT is used in archival mode
   */
  public boolean isArchivalMode() {
    return "true".equalsIgnoreCase(properties.getProperty(ARCHIVAL_MODE));
  }

  /**
   * Return the number of archive versions to keep for each resource
   */
  public Integer getArchivalLimit() {
    try {
      String val = properties.getProperty(ARCHIVAL_LIMIT);
      if (StringUtils.isNotBlank(val)) {
        return Integer.valueOf(val);
      }
    } catch (NumberFormatException e) {
      LOG.warn("Archival limit was invalid: {}", e.getMessage());
    }
    return null;
  }

  /**
   * @return true if the datadir is linked to the test registry, false otherwise
   */
  public boolean isTestInstallation() {
    return REGISTRY_TYPE.DEVELOPMENT == type;
  }

  /**
   * Load application configuration from application properties file (application.properties), from
   * user configuration file (ipt.properties) and color configuration file (ipt-color-scheme.properties),
   * which includes populating core configuration.
   */
  public void loadConfig() throws InvalidConfigException {
    // load default configuration from application.properties
    InputStreamUtils streamUtils = new InputStreamUtils();
    InputStream configStream = streamUtils.classpathStream(CLASSPATH_PROPFILE);
    try {
      Properties props = new Properties();
      if (configStream == null) {
        LOG.error("Could not load default configuration from application.properties in classpath");
      } else {
        props.load(configStream);
        LOG.debug("Loaded default configuration from application.properties in classpath");
      }
      if (dataDir.isConfigured()) {
        // load user configuration properties from data dir ipt.properties (if it exists)
        File userCfgFile = new File(dataDir.dataDir, "config/" + DATADIR_PROPFILE);
        if (userCfgFile.exists()) {
          FileInputStream fis = null;
          try {
            fis = new FileInputStream(userCfgFile);
            props.load(fis);
            LOG.debug("Loaded user configuration from {}", userCfgFile.getAbsolutePath());
          } catch (IOException e) {
            LOG.warn("DataDir configured, but failed to load ipt.properties from {}", userCfgFile.getAbsolutePath(), e);
          } finally {
            if (fis != null) {
              try {
                fis.close();
              } catch (IOException e) {
                LOG.debug("Failed to close input stream on ipt.properties file");
              }
            }
          }
        } else {
          LOG.warn("DataDir configured, but user configuration doesnt exist: {}", userCfgFile.getAbsolutePath());
        }

        loadColorScheme();

        // check if this datadir is a production or test installation
        // we use a hidden file to indicate the production type
        readRegistryLock();
      }
      // without error replace existing config with new one
      this.properties = props;

      // populates the cores supported
      populateCoreConfiguration();

    } catch (IOException e) {
      LOG.error("Failed to load the default application configuration from application.properties", e);
    }
  }

  /**
   * Reads the configuration and populates the cores supported and mapping between core and the ID term to use
   * for the core.
   */
  private void populateCoreConfiguration() {
    String cores = properties.getProperty(CORE_ROW_TYPES);
    String ids = properties.getProperty(CORE_ROW_ID_TERMS);
    if (cores != null && ids != null) {
      LOG.info("Using custom core mapping");
      List<String> configCores = Arrays.stream(cores.split("\\|"))
          .map(org.gbif.utils.text.StringUtils::trim)
          .filter(StringUtils::isNotEmpty)
          .toList();
      List<String> configIDs = Arrays.stream(ids.split("\\|"))
          .map(org.gbif.utils.text.StringUtils::trim)
          .filter(StringUtils::isNotEmpty)
          .toList();

      if (configCores.size() == configIDs.size()) {
        coreRowTypes = new ArrayList<>(DEFAULT_CORE_ROW_TYPES);
        coreRowTypes.addAll(configCores);

        coreRowTypeIdTerms = new HashMap<>(DEFAULT_CORE_ROW_TYPES_ID_TERMS);
        for (int i = 0; i < configCores.size(); i++) {
          coreRowTypeIdTerms.put(configCores.get(i), configIDs.get(i));
        }
        LOG.info("IPT configured to support cores and id terms: {}", coreRowTypeIdTerms);
        return;

      } else {
        LOG.error("Invalid configuration of [{},{}].  Should have same number of elements - using defaults",
            CORE_ROW_TYPES, CORE_ROW_ID_TERMS);
      }
    }

    coreRowTypes = DEFAULT_CORE_ROW_TYPES;
    coreRowTypeIdTerms = DEFAULT_CORE_ROW_TYPES_ID_TERMS;
  }

  /**
   * Reads registry lock file and determines what registry the DataDir is locked to.
   */
  private void readRegistryLock() throws InvalidConfigException {
    File lockFile = getRegistryTypeLockFile();
    if (lockFile.exists()) {
      try {
        LOG.info("Reading registry lock file to determine if the DataDir is locked to a registry yet.");
        String regTypeAsString = StringUtils.trimToEmpty(FileUtils.readFileToString(lockFile, "UTF-8"));
        this.type = REGISTRY_TYPE.valueOf(regTypeAsString);
        LOG.info("DataDir is locked to registry type: {}", type);
      } catch (IllegalArgumentException e) {
        LOG.error("Cannot interpret registry lock file contents!", e);
        throw new InvalidConfigException(TYPE.INVALID_DATA_DIR, "Cannot interpret registry lock file contents!");
      } catch (IOException e) {
        LOG.error("Cannot read registry lock file!", e);
        throw new InvalidConfigException(TYPE.INVALID_DATA_DIR, "Cannot read registry lock file!");
      }
    } else {
      LOG.info("Registry lock file not found: the data directory is not locked to a registry yet");
    }
  }

  /**
   * Loads the colour scheme from ipt-color-scheme-v2.properties, creating it with the defaults if absent. The colours
   * of IPT 3.0 to 3.4 (ipt-color-scheme.properties) are not carried over: their default was a green navigation bar.
   * An administrator's own colours from that file are kept as {@link #getPreviousColorScheme()}, to apply again.
   */
  private void loadColorScheme() {
    File uiDir = new File(dataDir.dataDir, "config/" + UI_SETTINGS_FOLDER);
    File legacyFile = new File(uiDir, LEGACY_COLOR_SCHEME_PROPFILE);
    File cfgFile = new File(uiDir, COLOR_SCHEME_PROPFILE);

    previousColorScheme = null;
    if (legacyFile.exists()) {
      try (InputStream in = Files.newInputStream(legacyFile.toPath())) {
        Properties legacyProps = new Properties();
        legacyProps.load(in);
        IptColorScheme legacy = IptColorScheme.fromLegacy(legacyProps);
        if (!legacy.isLegacyDefault()) {
          previousColorScheme = legacy;
        }
      } catch (IOException e) {
        LOG.warn("Failed to read the previous colour scheme from {}", LEGACY_COLOR_SCHEME_PROPFILE, e);
      }
    }

    if (cfgFile.exists()) {
      LOG.info("Loading IPT UI settings");
      try (InputStream in = Files.newInputStream(cfgFile.toPath())) {
        Properties uiProps = new Properties();
        uiProps.load(in);
        colorScheme = new IptColorScheme(uiProps);
        colorSchemeReplaced = Boolean.parseBoolean(uiProps.getProperty(COLOR_SCHEME_REPLACED_PROPERTY));
      } catch (IOException e) {
        LOG.error("Failed to load the colour scheme from {}", COLOR_SCHEME_PROPFILE, e);
        colorScheme = new IptColorScheme();
      }
    } else {
      LOG.info("IPT UI settings not found, creating them with the default colours");
      colorScheme = new IptColorScheme();
      colorSchemeReplaced = previousColorScheme != null;
      try {
        Files.createDirectories(uiDir.toPath());
        try (OutputStream out = Files.newOutputStream(cfgFile.toPath())) {
          Properties uiProps = colorScheme.toProperties();
          if (colorSchemeReplaced) {
            uiProps.setProperty(COLOR_SCHEME_REPLACED_PROPERTY, "true");
          }
          uiProps.store(out, "Default IPT color scheme configuration, last saved " + new Date());
        }
      } catch (IOException e) {
        LOG.error("Failed to store the default colour scheme in {}", COLOR_SCHEME_PROPFILE, e);
      }
    }
  }

  /**
   * Store color scheme configuration to the property file.
   *
   * @param colorScheme IPT color scheme
   */
  public void saveColorSchemeConfig(IptColorScheme colorScheme) throws IOException {
    File cfgFile = new File(dataDir.dataDir, "config/" + UI_SETTINGS_FOLDER + '/' + COLOR_SCHEME_PROPFILE);
    Files.createDirectories(cfgFile.getParentFile().toPath());
    try (OutputStream out = Files.newOutputStream(cfgFile.toPath())) {
      Properties props = colorScheme.toProperties();
      props.store(out, "IPT color scheme configuration, last saved " + new Date());
    }
    this.colorScheme = colorScheme;
    this.colorSchemeReplaced = false;
  }

  public IptColorScheme getColorSchemeConfig() {
    return colorScheme;
  }

  public String getLogoRedirectUrl() {
    return StringUtils.trimToNull(properties.getProperty(LOGO_REDIRECT_URL));
  }

  /**
   * @return true when an administrator uploaded a logo, checked the way AppFileAction serves it; false before
   * setup has chosen a data directory
   */
  public boolean isCustomLogo() {
    if (dataDir.dataDir == null) {
      return false;
    }
    return Arrays.stream(Constants.IMAGE_TYPES).anyMatch(type -> dataDir.appLogoFile(type).exists());
  }

  // public to be accessible by ConfigManager
  public void saveConfig() throws IOException {
    // save property config file
    OutputStream out = null;
    try {
      File userCfgFile = new File(dataDir.dataDir, "config/" + DATADIR_PROPFILE);
      // if (userCfgFile.exists()) {
      // }
      out = new FileOutputStream(userCfgFile);

      Properties props = (Properties) properties.clone();
      Enumeration<?> e = props.propertyNames();
      while (e.hasMoreElements()) {
        String key = (String) e.nextElement();
        if (key.startsWith("dev.")) {
          props.remove(key);
        }
      }
      props.store(out, "IPT configuration, last saved " + new Date());
      out.close();
    } finally {
      if (out != null) {
        out.close();
      }
    }
  }

  public void setProperty(String key, String value) {
    properties.setProperty(key, StringUtils.trimToEmpty(value));
  }

  public void setDefaultLocale(String value) {
    properties.setProperty(DEFAULT_LOCALE, value);
  }

  protected void setRegistryType(REGISTRY_TYPE newType) throws InvalidConfigException {
    Objects.requireNonNull(newType, "Registry type cannot be null");
    if (this.type != null) {
      if (this.type == newType) {
        // already contains the same information. Dont do anything
        return;
      } else {
        throw new InvalidConfigException(TYPE.DATADIR_ALREADY_REGISTERED,
            "The datadir is already designated as " + this.type);
      }
    }
    try {
      writeRegistryLockFile(newType);
      this.type = newType;
    } catch (IOException e) {
      LOG.error("Cannot lock the datadir to registry type {}", newType, e);
      throw new InvalidConfigException(TYPE.CONFIG_WRITE, "Cannot lock the datadir to registry type " + newType);
    }
  }

  private void writeRegistryLockFile(REGISTRY_TYPE registryType) throws IOException {
    // set lock file if not yet existing
    File lockFile = getRegistryTypeLockFile();
    try (Writer lock = Files.newBufferedWriter(lockFile.toPath(), StandardCharsets.UTF_8)) {
      lock.write(registryType.name());
      lock.flush();
      LOG.info("Locked DataDir to registry of type {}", registryType);
    }
  }

  public boolean isSupportedLanguage(String language) {
    return IPT_SUPPORTED_LANGUAGES.contains(language);
  }

  public boolean isSupportedLocale(Locale locale) {
    return IPT_SUPPORTED_LOCALES.contains(locale);
  }

  public void setLogoRedirectUrl(String logoRedirectUrl) {
    properties.setProperty(LOGO_REDIRECT_URL, logoRedirectUrl);
  }

  public boolean isDatapackageForeignKeysValidationEnabled() {
    return "true".equalsIgnoreCase(properties.getProperty(DATAPACKAGE_FOREIGN_KEYS_VALIDATION));
  }

  /** Missing property = disabled, so nothing changes for existing installations. */
  public boolean isHstsEnabled() {
    return Boolean.parseBoolean(StringUtils.trimToNull(properties.getProperty(HSTS_ENABLED)));
  }

  /**
   * @return HSTS max-age in seconds, defaults to one year if missing or invalid
   */
  public long getHstsMaxAge() {
    String maxAge = StringUtils.trimToNull(properties.getProperty(HSTS_MAX_AGE));
    if (maxAge != null) {
      try {
        long value = Long.parseLong(maxAge);
        if (value >= 0) {
          return value;
        }
      } catch (NumberFormatException e) {
        // fall through to the default
      }
      // called on every HTTPS request, so only warn once per invalid value
      if (!maxAge.equals(invalidHstsMaxAge)) {
        invalidHstsMaxAge = maxAge;
        LOG.warn("Invalid {} value [{}], using default {}", HSTS_MAX_AGE, maxAge, HSTS_MAX_AGE_DEFAULT);
      }
    }
    return HSTS_MAX_AGE_DEFAULT;
  }

  /** Missing property = false, as includeSubDomains forces HTTPS on every subdomain of the IPT's host. */
  public boolean isHstsIncludeSubDomains() {
    return Boolean.parseBoolean(StringUtils.trimToNull(properties.getProperty(HSTS_INCLUDE_SUBDOMAINS)));
  }
}
