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

import org.gbif.ipt.action.BaseAction;
import org.gbif.ipt.config.AppConfig.REGISTRY_TYPE;
import org.gbif.ipt.model.DataPackageSchema;
import org.gbif.ipt.model.Extension;
import org.gbif.ipt.model.Organisation;
import org.gbif.ipt.model.User;
import org.gbif.ipt.model.User.Role;
import org.gbif.ipt.service.AlreadyExistingException;
import org.gbif.ipt.service.InvalidConfigException;
import org.gbif.ipt.service.InvalidConfigException.TYPE;
import org.gbif.ipt.service.RegistryException;
import org.gbif.ipt.service.admin.ConfigManager;
import org.gbif.ipt.service.admin.DataPackageSchemaManager;
import org.gbif.ipt.service.admin.ExtensionManager;
import org.gbif.ipt.service.admin.RegistrationManager;
import org.gbif.ipt.service.admin.UserAccountManager;
import org.gbif.ipt.service.admin.impl.RegistryStartupSteps;
import org.gbif.ipt.struts2.SimpleTextProvider;
import org.gbif.ipt.utils.URLUtils;
import org.gbif.ipt.validation.UserValidator;
import org.gbif.utils.HttpClient;

import jakarta.inject.Inject;
import java.io.File;
import java.io.IOException;
import java.io.Serial;
import java.net.MalformedURLException;
import java.net.URL;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.List;

import org.apache.commons.lang3.StringUtils;
import org.apache.http.HttpHost;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.struts2.interceptor.parameter.StrutsParameter;

import lombok.Getter;

/**
 * The Action responsible for all user input relating to the IPT configuration.
 */
public class SetupAction extends BaseAction {

  @Serial
  private static final long serialVersionUID = 4726973323043063968L;

  private static final Logger LOG = LogManager.getLogger(SetupAction.class);

  private final ConfigManager configManager;
  private final AppConfig cfg;
  private final UserAccountManager userManager;
  private final DataDir dataDir;
  private final ExtensionManager extensionManager;
  private final DataPackageSchemaManager schemaManager;
  private final HttpClient client;
  private final RegistryStartupSteps registryStartupSteps;

  private final UserValidator userValidation = new UserValidator();

  // action attributes to be set
  @Getter
  protected String dataDirPath;
  protected User user = new User();
  @Getter
  private String password2;
  protected String modeSelected;
  // the base URL as typed in the public URL step; pages load their styles and links from getBaseURL() instead
  protected String baseURL;
  private String detectedBaseUrl;
  @Getter
  protected String proxy;
  // can't pass a literal boolean to ftl, using int instead...
  @Getter
  protected Integer ignoreUserValidation = 0;
  private boolean setupDefaultAdministrator = false;
  private boolean setupPublicUrl = false;

  private static final String MODE_DEVELOPMENT = "Test";
  private static final String MODE_PRODUCTION = "Production";
  private static final List<String> MODES = Arrays.asList(MODE_DEVELOPMENT, MODE_PRODUCTION);

  @Inject
  public SetupAction(
      SimpleTextProvider textProvider,
      AppConfig cfg,
      RegistrationManager regManager,
      ConfigManager configManager,
      UserAccountManager userManager,
      DataDir dataDir,
      ExtensionManager extensionManager,
      DataPackageSchemaManager schemaManager,
      HttpClient client,
      RegistryStartupSteps registryStartupSteps) {
    super(textProvider, cfg, regManager);
    this.cfg = cfg;
    this.configManager = configManager;
    this.userManager = userManager;
    this.dataDir = dataDir;
    this.extensionManager = extensionManager;
    this.schemaManager = schemaManager;
    this.client = client;
    this.registryStartupSteps = registryStartupSteps;
  }

  public List<String> getModes() {
    return MODES;
  }

  public String continueHome() {
    return SUCCESS;
  }

  /**
   * The address the setup pages load their styles and icons from and redirect to: the configured base URL, else one
   * detected from the request. Never the typed one, which may be wrong or not reachable yet (see getBaseUrlInput).
   */
  @Override
  public String getBaseURL() {
    if (StringUtils.trimToNull(cfg.getBaseUrl()) != null) {
      return cfg.getBaseUrl();
    }
    if (detectedBaseUrl == null) {
      detectedBaseUrl = detectBaseUrl();
    }
    return detectedBaseUrl;
  }

  /** The base URL field's value in the public URL step: what was typed, else the detected one. */
  public String getBaseUrlInput() {
    return StringUtils.isBlank(baseURL) ? getBaseURL() : baseURL;
  }

  /** Guesses the base URL of the running server from the request. */
  private String detectBaseUrl() {
    Enumeration<String> headerNames = req.getHeaderNames();
    if (headerNames != null) {
      LOG.debug("Dumping request headers used to detect initial baseURL");
      while (headerNames.hasMoreElements()) {
        String header = headerNames.nextElement();
        LOG.debug("» {}: {}", header, req.getHeader(header));
      }
    }

    String detected = req.getRequestURL().toString().replaceAll(req.getServletPath(), "");
    if ("https".equalsIgnoreCase(req.getHeader("X-Forwarded-Proto"))) {
      detected = detected.replaceFirst("^http://", "https://");
    }

    LOG.info("Auto-Detected IPT BaseURL={}", detected);
    return detected;
  }

  @StrutsParameter(depth = 2)
  public User getUser() {
    return user;
  }

  /**
   * If the config is in debug mode, then production settings are not possible.
   *
   * @return true if production setting is allowed
   */
  public boolean isProductionSettingAllowed() {
    return !cfg.debug();
  }

  @StrutsParameter
  public void setBaseURL(String baseUrlVerbatim) {
    this.baseURL = baseUrlVerbatim;
  }

  @StrutsParameter
  public void setDataDirPath(String dataDirPath) {
    this.dataDirPath = dataDirPath;
  }

  @StrutsParameter
  public void setIgnoreUserValidation(Integer ignoreUserValidation) {
    this.ignoreUserValidation = ignoreUserValidation;
  }

  @StrutsParameter
  public void setPassword2(String password2) {
    this.password2 = password2;
  }

  @StrutsParameter
  public void setProxy(String proxy) {
    this.proxy = proxy;
  }

  @StrutsParameter
  public void setSetupDefaultAdministrator(boolean setupDefaultAdministrator) {
    this.setupDefaultAdministrator = setupDefaultAdministrator;
  }

  @StrutsParameter
  public void setSetupPublicUrl(boolean setupPublicUrl) {
    this.setupPublicUrl = setupPublicUrl;
  }

  public String setupDataDirectory() {
    // this step only owns the data directory itself: once it's configured, never allow it to be
    // changed again via this action, regardless of whether the rest of the wizard (registry
    // type, admin user) has completed yet
    if (dataDir.isConfigured()) {
      LOG.info("Skipping setup data directory step");
      return SUCCESS;
    }

    if ((dataDir.dataDir != null && (!dataDir.dataDir.exists() || dataDir.isConfiguredButEmpty()))
        || (isHttpPost() && dataDirPath != null)) {

      LOG.info("Set up data directory {}", dataDir.dataDir);

      File dd = dataDirPath != null ? new File(dataDirPath.trim()) : dataDir.dataDir;
      try {
        if (StringUtils.isEmpty(dataDirPath) && dataDir.dataDir == null) {
          addFieldError("dataDirPath",
              getText("validation.required", new String[] {getText("admin.config.setup.datadir")}));
        } else if (dd.isAbsolute()) {
          boolean created = configManager.setDataDir(dd);
          if (created) {
            addActionMessage(getText("admin.config.setup.datadir.created"));
          } else {
            addActionMessage(getText("admin.config.setup.datadir.reused"));
          }
        } else {
          addFieldError("dataDirPath", getText("admin.config.setup.datadir.absolute"));
        }
      } catch (InvalidConfigException e) {
        LOG.warn("Failed to setup datadir: {}", e.getMessage(), e);
        if (e.getType() == InvalidConfigException.TYPE.NON_WRITABLE_DATA_DIR) {
          addActionError(getAlertText("admin.config.setup.datadir.writable", new String[] {dataDirPath}));
        } else {
          addActionError(getText("admin.config.setup.datadir.error"));
        }
      } catch (RegistryException e) {
        String msg = RegistryException.logRegistryException(e, this);
        LOG.warn("Failed to contact the GBIF Registry ({}): {}", msg, e.getMessage(), e);
        addActionError(msg);
      }
    }

    if (dataDir.isConfigured()) {
      // the data dir is already/now configured, skip the first setup step
      LOG.info("Skipping setup data directory step");
      return SUCCESS;
    }

    return INPUT;
  }

  public String setupDefaultAdministrator() {
    // check if a data directory exists
    if (!dataDir.isConfigured()) {
      addActionWarning(getText("admin.config.setup2.datadir.notExist"));
      return ERROR;
    }

    // this step only owns "does an admin user exist yet": once one does, never allow another
    // to be created via this action, regardless of whether later wizard steps are done
    List<User> admins = userManager.list(Role.Admin);
    if (admins != null && !admins.isEmpty()) {
      if (isHttpPost()) {
        addActionMessage(getText("admin.config.setup2.existingFound"));
      }
      return SUCCESS;
    }

    // if validation passed, redirect to next step
    if (isHttpPost()) {
      user.setRole(Role.Admin);

      try {
        // now create the user
        if (ignoreUserValidation == 0) {
          // confirm password
          userManager.create(user);
          user.setLastLoginToNow();
          userManager.save();

          userManager.setSetupUser(user);

          // login as new admin
          logIn(user);

          return SUCCESS;
        }
      } catch (IOException e) {
        LOG.error(e);
        addActionError(getAlertText("admin.config.setup2.failed", new String[] {e.getMessage()}));
      } catch (AlreadyExistingException e) {
        addFieldError("user.email", getText("admin.config.setup2.nonadmin"));
      }
    }

    return INPUT;
  }

  public String setupMode() {
    // this step only owns the registry type: once it's been selected, never allow it to be
    // changed again via this action, regardless of whether later wizard steps are done
    if (cfg.getRegistryType() != null) {
      return SUCCESS;
    }

    // check if the selected datadir contains an admin user already
    List<User> admins = userManager.list(Role.Admin);
    if (admins == null || admins.isEmpty()) {
      return ERROR;
    }

    if (isHttpPost()) {
      if (getModeSelected() == null) {
        addFieldError("modeSelected", getText("admin.config.setup2.nomode"));
        return INPUT;
      } else {
        // set IPT type: registry URL
        if (getModeSelected().equalsIgnoreCase(MODE_PRODUCTION) && !cfg.devMode()) {
          cfg.setRegistryType(REGISTRY_TYPE.PRODUCTION);
          LOG.info("Production mode has been selected");
        } else {
          cfg.setRegistryType(REGISTRY_TYPE.DEVELOPMENT);
          LOG.info("Test mode has been selected");
        }

        return SUCCESS;
      }
    }

    return INPUT;
  }

  public String setupPublicUrl() {
    // this step only owns the base URL: once one has been successfully set, never allow it to
    // be changed again via this unauthenticated setup action, regardless of momentary reachability
    if (StringUtils.trimToNull(cfg.getBaseUrl()) != null) {
      return SUCCESS;
    }

    // check if previous steps are done
    if (!dataDir.isConfigured() || userManager.list(Role.Admin).isEmpty()) {
      return ERROR;
    }

    // check if mode was set
    REGISTRY_TYPE registryType = cfg.getRegistryType();
    if (registryType == null) {
      return ERROR;
    }

    // form has been submitted
    if (isHttpPost()) {
      // the base URL is set in memory before the proxy is checked and the config saved. Once set, this step is skipped,
      // so on any failure it's undone, or the corrected form would never be saved
      String previousBaseUrl = cfg.getProperty(AppConfig.BASEURL);
      boolean saved = false;
      try {
        URL burl = null;
        if (ignoreUserValidation == 0) {
          try {
            burl = new URL(baseURL);
          } catch (MalformedURLException e) {
            // checked in validate() already
          }

          // set IPT type: registry URL
          if (registryType.name().equalsIgnoreCase(MODE_PRODUCTION) && !cfg.devMode()) {
            if (URLUtils.isLocalhost(burl)) {
              addFieldError("baseURL", getText("admin.config.baseUrl.invalidBaseURL"));
              // suggest the address detected from the request instead
              baseURL = getBaseURL();
              return INPUT;
            } else if (URLUtils.isHostName(burl)) {
              // warn the base URL is same as machine name so user ensures it is visible on the Internet
              LOG.info("Machine name used in base URL");
              addActionWarning(getText("admin.config.baseUrl.sameHostName"));
            }
          }
        }

        // set baseURL, this has to be before the validation with the proxy
        // will try to get local CSS file with this base URL and if it fails throws an InvalidConfigException
        configManager.setBaseUrl(burl);

        // set proxy
        try {
          configManager.setProxy(proxy);
        } catch (InvalidConfigException e) {
          addFieldError("proxy", getText(e.getMessage()) + " " + proxy);
          return INPUT;
        }

        // save config
        configManager.saveConfig();
        saved = true;

        addActionMessage(getText("admin.config.setup2.success"));
        addActionMessage(getText("admin.config.setup2.next"));

        return SUCCESS;
      } catch (InvalidConfigException e) {
        if (e.getType() == TYPE.INACCESSIBLE_BASE_URL) {
          addFieldError("baseURL", getText("admin.config.baseUrl.inaccessible") + " " + baseURL);
        } else {
          LOG.error(e);
          addActionError(
              getTextWithDynamicArgs("admin.config.setup2.already.registered", cfg.getRegistryType().toString()));
        }
      } catch (RegistryException e) {
        String msg = RegistryException.logRegistryException(e, this);
        LOG.warn("Failed to contact the GBIF Registry ({}): {}", msg, e.getMessage(), e);
        addActionError(msg);
      } finally {
        if (!saved) {
          configManager.setConfigProperty(AppConfig.BASEURL, previousBaseUrl);
        }
      }
    }

    return INPUT;
  }

  public String setupInstallationComplete() {
    // check if everything is already configured (it must be for this step)
    if (!configManager.setupComplete() || !configManager.isBaseURLValid()) {
      return ERROR;
    }

    // this step logs the newly created setup admin into the session. That must only ever
    // happen once, immediately after setup - getSetupUser() acts as a one-time token here.
    // Once consumed (or if this action is hit without ever having gone through setup in this
    // session), never authenticate the caller as a side effect of calling this action.
    User setupUser = userManager.getSetupUser();
    if (setupUser != null) {
      try {
        configManager.loadDataDirConfig();
        logIn(setupUser);
      } catch (InvalidConfigException e) {
        String msg = getAlertText("admin.vocabulary.couldnt.install.defaults", new String[]{e.getMessage()});
        LOG.error(msg, e);
        addActionWarning(msg, e);
      } catch (RegistryException e) {
        String msg = RegistryException.logRegistryException(e, this);
        LOG.warn("Failed to contact the GBIF Registry ({}): {}", msg, e.getMessage(), e);
        addActionError(msg);
        addActionExceptionWarning(e);
      } finally {
        // consume the one-time token so this can't be replayed
        userManager.setSetupUser(null);
      }
    }

    List<Extension> extensions = extensionManager.listCore();
    if (extensions.isEmpty()) {
      try {
        // install core type extensions
        extensionManager.installCoreTypes();
      } catch (InvalidConfigException e) {
        LOG.error(e);
        addActionWarning(getText("admin.extension.couldnt.install.coreTypes"), e);
      }
    }

    List<DataPackageSchema> schemas = schemaManager.list();
    if (schemas.isEmpty()) {
      try {
        schemaManager.installSupportedDataPackageSchemas();
      } catch (InvalidConfigException e) {
        LOG.error(e);
        addActionWarning(getText("admin.dataPackages.couldnt.install"), e);
      }
    }
    // what failed above because of the GBIF Registry is tried again in the background
    registryStartupSteps.retryFailedSteps();

    // install default organisation "No organisation" used to indicate resource has no publishing organisation
    if (getDefaultOrganisation() == null) {
      try {
        registrationManager.addAssociatedOrganisation(createDefaultOrganisation());
        registrationManager.save();
      } catch (Exception e) {
        LOG.error(e);
        addActionWarning(getAlertText("admin.error.invalidConfiguration", new String[]{e.getMessage()}), e);
      }
    }
    return INPUT;
  }

  public void setUser(User user) {
    this.user = user;
  }

  @Override
  public void validate() {
    if (setupDefaultAdministrator) {
      if (ignoreUserValidation == 0 && user != null) {
        userValidation.validate(this, user);
        if (StringUtils.trimToNull(user.getPassword()) != null && !user.getPassword().equals(password2)) {
          addFieldError("password2", getText("validation.password2.wrong"));
        }
      }
    } else if (setupPublicUrl) {
      if (StringUtils.trimToNull(baseURL) == null) {
        addFieldError("baseURL", getText("validation.baseURL.required"));
      } else if (!URLUtils.isURLValid(baseURL)) {
        addFieldError("baseURL", getText("validation.baseURL.invalid") + " " + baseURL);
      } else {
        try {
          new URL(baseURL);
        } catch (MalformedURLException e) {
          addFieldError("baseURL", getText("validation.baseURL.invalid") + " " + baseURL);
        }
      }

      if (StringUtils.trimToNull(proxy) != null) {
        if (!URLUtils.isURLValid(proxy)) {
          addFieldError("proxy", getText("admin.config.proxy.error") + " " + proxy);
        } else {
          try {
            HttpHost host = URLUtils.getHost(proxy);
            if (!client.verifyHost(host)) {
              addFieldError("proxy", getText("admin.config.error.connectionRefused") + " " + proxy);
            }
          } catch (MalformedURLException e) {
            addFieldError("proxy", getText("admin.config.error.invalidProxyURL") + " " + proxy);
          }
        }
      }
    }
  }

  public String getModeSelected() {
    if (cfg != null && cfg.devMode()) {
      return MODE_DEVELOPMENT;
    }
    return modeSelected;
  }

  /**
   * The mode the IPT will run in: test or production.
   *
   * @param modeSelected mode that has been selected to run the IPT in
   */
  @StrutsParameter
  public void setModeSelected(String modeSelected) {
    this.modeSelected = modeSelected;
  }

  /**
   * Construct and return a default organisation. This can be used for example, to populate the IPT with at least
   * one organisation
   *
   * @return default organisation
   */
  private Organisation createDefaultOrganisation() {
    Organisation organisation = new Organisation();
    String name = getText("eml.publishingOrganisation.none");
    organisation.setName(name);
    organisation.setAlias(name);
    organisation.setCanHost(true);
    organisation.setDescription("Installed by default, used to indicate resource is not published by any organisation");
    organisation.setKey(Constants.DEFAULT_ORG_KEY.toString());
    organisation.setPassword("password");
    return organisation;
  }
}
