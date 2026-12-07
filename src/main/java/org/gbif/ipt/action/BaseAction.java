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
package org.gbif.ipt.action;

import org.gbif.api.vocabulary.License;
import org.gbif.ipt.config.AppConfig;
import org.gbif.ipt.config.Constants;
import org.gbif.ipt.model.Ipt;
import org.gbif.ipt.model.IptColorScheme;
import org.gbif.ipt.model.Organisation;
import org.gbif.ipt.model.User;
import org.gbif.ipt.service.admin.HealthService;
import org.gbif.ipt.service.admin.RegistrationManager;
import org.gbif.ipt.struts2.CsrfInterceptor;
import org.gbif.ipt.struts2.SimpleTextProvider;
import org.gbif.ipt.utils.MetadataUtils;
import org.gbif.ipt.utils.XSSUtils;
import org.gbif.metadata.eml.ipt.model.Eml;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.inject.Inject;
import java.io.Serial;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.stream.Collectors;
import javax.annotation.Nullable;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.struts2.action.ServletRequestAware;
import org.apache.struts2.action.ServletResponseAware;
import org.apache.struts2.action.SessionAware;
import org.apache.struts2.ActionContext;
import org.apache.struts2.ActionProxy;
import org.apache.struts2.ActionSupport;
import org.apache.struts2.Preparable;
import org.apache.struts2.interceptor.parameter.StrutsParameter;
import org.apache.struts2.json.annotations.JSON;
import org.apache.struts2.util.ValueStack;

import lombok.Getter;

import static org.gbif.ipt.config.Constants.CANCEL;

/**
 * The base of all IPT actions. This handles conditions such as menu items, a custom text provider, sessions, currently
 * logged-in user, and hosting organization information.
 */
public class BaseAction extends ActionSupport
    implements Preparable, SessionAware, ServletRequestAware, ServletResponseAware {

  @Serial
  private static final long serialVersionUID = -2330991910834399442L;

  private static final Logger LOG = LogManager.getLogger(BaseAction.class);

  public static final String NOT_MODIFIED = "304";
  public static final String BAD_REQUEST = "400";
  public static final String NOT_FOUND = "404";
  /** An address that isn't a page, unlike {@link #NOT_FOUND}, which packages show as an unknown resource. */
  public static final String PAGE_NOT_FOUND = "404-page";
  /** No logged-in user: logging in may help. */
  public static final String NOT_ALLOWED = "401";
  /** A logged-in user without the rights for the page. */
  public static final String FORBIDDEN = "403";
  /** A logged-in user without the manager role on a manager page. */
  public static final String FORBIDDEN_MANAGER = "403-manager";
  public static final String LOGIN = "login";
  public static final String HOME = "home";
  public static final String LOCKED = "locked";
  public static final String GONE = "410";

  @Getter
  protected List<String> warnings = new ArrayList<>();
  protected Map<String, Object> session;
  protected HttpServletRequest req;
  protected HttpServletResponse response;
  // a generic identifier for loading an object BEFORE the param interceptor sets values
  @Getter
  public String id;
  @Getter
  protected boolean cancel = false;

  protected SimpleTextProvider textProvider;
  @Getter
  protected AppConfig cfg;
  protected RegistrationManager registrationManager;
  // for the health icon in the menu
  private HealthService healthService;

  @Inject
  public BaseAction(
      SimpleTextProvider textProvider,
      AppConfig cfg,
      RegistrationManager registrationManager) {
    this.textProvider = textProvider;
    this.cfg = cfg;
    this.registrationManager = registrationManager;
  }

  /**
   * Adds an exception message, if not null, to the action warnings.
   *
   * @param e the exception from which the message is taken
   */
  protected void addActionExceptionWarning(Exception e) {
    String msg = e.getMessage();
    if (msg != null) {
      warnings.add(escapeHtml(msg));
    }
  }

  /**
   * Adds a warning similar to the action errors to the user UI, but does not interact with the validation aware
   * workflow interceptor, therefore no changes to the result name of the action are expected.
   * This is the way to present user warnings/errors others than for form validation.
   * If you want form validation with the workflow interceptor, please {@link #addActionError(String)} instead.
   */
  public void addActionWarning(String anErrorMessage) {
    if (!warnings.contains(anErrorMessage)) {
      warnings.add(anErrorMessage);
    }
  }

  public void addActionWarning(String anErrorMessage, Exception e) {
    warnings.add(anErrorMessage);
    addActionExceptionWarning(e);
  }

  /**
   * Return a list of action warning strings.
   *
   * @return list of action warning strings.
   */
  public List<String> getActionWarnings() {
    return warnings;
  }

  /**
   * Easy access to the configured application root for simple use in templates.
   */
  public String getBase() {
    return getBaseURL();
  }

  public String getBaseURL() {
    return cfg.getBaseUrl();
  }

  /**
   * Struts runs a package's default action for every name it can't match: true when this action runs for such an
   * unknown name, so it can answer 404 instead of showing its page. The area root ("/", "/manage/", "/admin/") comes
   * with an empty name and isn't unknown.
   */
  protected boolean isUnknownActionName() {
    ActionProxy proxy = currentActionProxy();
    if (proxy == null) {
      return false;
    }
    String name = proxy.getActionName();
    return StringUtils.isNotEmpty(name) && proxy.getConfig() != null && !name.equals(proxy.getConfig().getName());
  }

  /**
   * For shared templates like the 404 page: the area of the IPT this request is in, from its namespace.
   *
   * @return "manage", "admin" or "home"
   */
  @JSON(serialize = false)
  public String getArea() {
    ActionProxy proxy = currentActionProxy();
    String namespace = proxy != null ? proxy.getNamespace() : null;
    if ("/manage".equals(namespace)) {
      return "manage";
    }
    if ("/admin".equals(namespace)) {
      return "admin";
    }
    return "home";
  }

  /**
   * @return the proxy of the action Struts is running, null outside a Struts request
   */
  @Nullable
  private static ActionProxy currentActionProxy() {
    ActionContext context = ActionContext.getContext();
    return context != null && context.getActionInvocation() != null ? context.getActionInvocation().getProxy() : null;
  }

  /**
   * For templates: the GBIF-supported license of metadata, see {@link MetadataUtils#gbifLicense(Eml)}.
   *
   * @return CC0_1_0, CC_BY_4_0 or CC_BY_NC_4_0, null if the license isn't one GBIF supports or there's none
   */
  @Nullable
  public String getGbifLicense(@Nullable Eml eml) {
    License license = MetadataUtils.gbifLicense(eml);
    return license != null ? license.name() : null;
  }

  /**
   * For templates: metadata's license as a user would recognise it, see {@link MetadataUtils#licenseLabel(Eml)}.
   */
  public String getLicenseLabel(Eml eml) {
    return MetadataUtils.licenseLabel(eml);
  }

  public String getLogoRedirectURL() {
    return Optional.ofNullable(cfg.getLogoRedirectUrl())
        .orElse(cfg.getBaseUrl());
  }

  /**
   * For templates: whether an administrator uploaded a logo, so pages request appLogo.do only then.
   */
  public boolean isCustomLogo() {
    return cfg.isCustomLogo();
  }

  /**
   * @return the colour scheme in use, never null (the defaults before the data directory is set up)
   */
  private IptColorScheme colorScheme() {
    return Objects.requireNonNullElseGet(cfg.getColorSchemeConfig(), IptColorScheme::new);
  }

  // The colours as "r, g, b", for the CSS variables in header.ftl. A value that isn't #rrggbb gets the default.

  public String getPrimaryColor() {
    return IptColorScheme.toRgb(colorScheme().getPrimaryColor(), IptColorScheme.PRIMARY_COLOR_DEFAULT_VALUE);
  }

  public String getNavbarColor() {
    return IptColorScheme.toRgb(colorScheme().getNavbarColor(), IptColorScheme.NAVBAR_COLOR_DEFAULT_VALUE);
  }

  public String getNavbarStripeColor() {
    return IptColorScheme.toRgb(colorScheme().getNavbarStripeColor(), IptColorScheme.NAVBAR_COLOR_DEFAULT_VALUE);
  }

  public String getNavbarLinkColor() {
    return IptColorScheme.toRgb(colorScheme().getNavbarLinkColor(), IptColorScheme.NAVBAR_LINK_COLOR_DEFAULT_VALUE);
  }

  public String getNavbarGbifLogoColor() {
    return IptColorScheme.toRgb(colorScheme().getNavbarGbifLogoColor(), IptColorScheme.NAVBAR_GBIF_LOGO_COLOR_DEFAULT_VALUE);
  }

  public String getNavbarActiveTabColor() {
    return IptColorScheme.toRgb(colorScheme().getNavbarActiveTabColor(), IptColorScheme.NAVBAR_ACTIVE_TAB_COLOR_DEFAULT_VALUE);
  }

  public String getLinkColor() {
    return IptColorScheme.toRgb(colorScheme().getLinkColor(), IptColorScheme.LINK_COLOR_DEFAULT_VALUE);
  }

  /**
   * @return the requested URL using the configured base url including all query parameters but a potentially existing request_locale parameter.
   * Returns baseURL in case of errors reconstructing the correct URL.
   */
  public String getRequestURL() {
    if (req == null) {
      LOG.error("Request is null, returning base URL");
    } else {
      try {
        String baseURL = getBaseURL();
        StringBuilder url = new StringBuilder(baseURL);

        String servletPath = StringUtils.trimToEmpty(req.getServletPath());
        if (!servletPath.isEmpty()) {
          if (!baseURL.endsWith("/") && !servletPath.startsWith("/")) {
            url.append('/');
          }
          url.append(servletPath);
        }

        String pathInfo = StringUtils.trimToEmpty(req.getPathInfo());
        if (!pathInfo.isEmpty()) {
          if (!pathInfo.startsWith("/")) {
            url.append('/');
          }
          url.append(pathInfo);
        }

        String query = req.getQueryString();
        if (StringUtils.isNotBlank(query)) {
          String filteredQuery = Arrays.stream(query.split("&"))
              .filter(param -> !param.startsWith("request_locale=") && !"request_locale".equals(param))
              .collect(Collectors.joining("&"));
          if (!filteredQuery.isEmpty()) {
            url.append('?').append(filteredQuery);
          }
        }

        return url.toString();
      } catch (RuntimeException e) {
        LOG.warn("Failed to reconstruct requestURL from {}. Error: {}", req.getRequestURL(), e.getMessage());
      }
    }
    return getBaseURL();
  }

  /**
   * Return the currently logged in (session) user.
   *
   * @return the currently logged in (session) user or null if not logged in
   */
  public User getCurrentUser() {
    User u = null;
    try {
      u = (User) session.get(Constants.SESSION_USER);
    } catch (Exception e) {
      LOG.debug("A problem occurred retrieving current user. This can happen if the session is not yet opened");
    }
    return u;
  }

  /**
   * Logs the user into the session. Every login must go through here:
   * <ul>
   *   <li>the session gets a new ID, so an ID planted in the browser before login (session fixation) is worthless
   *   afterwards. The session's contents are kept.</li>
   *   <li>the session gets a fresh CSRF token, replacing the one of the anonymous login form. It's stored before the
   *   user, so a concurrent request never sees the user together with the old token.</li>
   * </ul>
   *
   * @param user the user to log in
   */
  protected void logIn(User user) {
    if (req != null && req.getSession(false) != null) {
      req.changeSessionId();
    }
    String token = CsrfInterceptor.resetToken(session);
    session.put(Constants.SESSION_USER, user);

    // CsrfInterceptor exposed the old token (if any) before the action ran. A page rendered by this request, e.g. the
    // last setup step, must carry the new one, otherwise its forms are rejected.
    ActionContext context = ActionContext.getContext();
    if (context != null) {
      context.put(CsrfInterceptor.TOKEN_CONTEXT_KEY, token);
    }
  }

  /**
   * @return a language's name in the interface language, e.g. French for fr; the code if Java doesn't know it
   */
  public String languageName(String code) {
    Locale locale = getLocale() != null ? getLocale() : Locale.ENGLISH;
    Locale language = Locale.forLanguageTag(code);
    String name = StringUtils.trimToNull(language.getDisplayLanguage(locale));
    // an unknown language comes back as its own code
    return name == null || name.equalsIgnoreCase(language.getLanguage()) ? code : StringUtils.capitalize(name);
  }

  /**
   * Return the locale language code.
   * Struts2 manages the locale in the session param WW_TRANS_I18N_LOCALE via the i18n interceptor.
   *
   * @return locale language code, defaulting to "en" if locale was null or if locale did not match a local
   * ResourceBundle
   */
  public String getLocaleLanguage() {
    if (getLocale() != null) {
      String requestedLocale = StringUtils.trimToNull(getLocale().getLanguage());
      if (requestedLocale != null && !XSSUtils.containsXSS(requestedLocale)) {
        ResourceBundle resourceBundle = textProvider.getTexts(new Locale(requestedLocale));
        return resourceBundle.getLocale().getLanguage();
      }
    }
    return Locale.ENGLISH.getLanguage();
  }

  /**
   * Gets the provided locale. in ActionContext.
   * <p>
   * fix #1449 NPE on none struts context.
   */
  @Override
  public Locale getLocale() {
    return (ActionContext.getContext() != null) ? super.getLocale() : null;
  }

  @Override
  public String getText(String key) {
    return textProvider.getText(getLocale(), key, null, new String[0]);
  }

  @Override
  public String getText(String key, List<?> args) {
    return textProvider.getText(getLocale(), key, null, args);
  }

  @Override
  public String getText(String key, String defaultValue) {
    return textProvider.getText(getLocale(), key, defaultValue, new String[0]);
  }

  @Override
  public String getText(String key, String defaultValue, List<?> args) {
    return textProvider.getText(getLocale(), key, defaultValue, args);
  }

  @Override
  public String getText(String key, String defaultValue, List<?> args, ValueStack stack) {
    return textProvider.getText(getLocale(), key, defaultValue, args);
  }

  @Override
  public String getText(String key, String defaultValue, String obj) {
    return textProvider.getText(getLocale(), key, defaultValue, new String[0]);
  }

  @Override
  public String getText(String key, String defaultValue, String[] args) {
    return textProvider.getText(getLocale(), key, defaultValue, args);
  }

  @Override
  public String getText(String key, String defaultValue, String[] args, ValueStack stack) {
    return textProvider.getText(getLocale(), key, defaultValue, args);
  }

  @Override
  public String getText(String key, String[] args) {
    return textProvider.getText(getLocale(), key, null, args);
  }

  @Override
  public ResourceBundle getTexts() {
    return textProvider.getTexts(getLocale());
  }

  @Override
  public ResourceBundle getTexts(String bundleName) {
    return textProvider.getTexts(bundleName, getLocale());
  }

  public String getTextWithDynamicArgs(String key, String... args) {
    return textProvider.getText(getLocale(), key, null, args);
  }

  // what HTML treats as markup; other characters (accents, arrows) stay as they are, readable in logs reusing the text
  private static final String[] HTML_SPECIAL = {"&", "<", ">", "\"", "'"};
  private static final String[] HTML_ESCAPED = {"&amp;", "&lt;", "&gt;", "&quot;", "&#39;"};

  /**
   * A value for an alert's text, HTML-escaped. Alerts show their text as HTML (inc/action_alerts_list.ftl), so the
   * message's own markup (links, emphasis) works, but values put into it (names, titles, file names, error details)
   * must show as written.
   *
   * @return the escaped value, null if it's null
   */
  @Nullable
  public static String escapeHtml(@Nullable Object value) {
    return value == null ? null : StringUtils.replaceEach(value.toString(), HTML_SPECIAL, HTML_ESCAPED);
  }

  /**
   * {@link #getText(String, String[])} for an alert's text: the arguments are HTML-escaped, see {@link #escapeHtml}.
   */
  public String getAlertText(String key, Object... args) {
    String[] escaped = args == null ? new String[0] : Arrays.stream(args).map(BaseAction::escapeHtml).toArray(String[]::new);
    return textProvider.getText(getLocale(), key, null, escaped);
  }

  public boolean isAdminRights() {
    User user = getCurrentUser();
    return user != null && user.hasAdminRights();
  }

  public void setHealthService(HealthService healthService) {
    this.healthService = healthService;
  }

  /**
   * @return "ok", "warn" or "bad" for the health icon in the menu; admins only, always "ok" for others
   */
  @JSON(serialize = false)
  public String getHealthLevel() {
    if (healthService == null || !isAdminRights()) {
      return HealthService.Level.OK.css();
    }
    try {
      return healthService.getLevel().css();
    } catch (RuntimeException e) {
      LOG.error("Could not get the health level for the menu", e);
      return HealthService.Level.OK.css();
    }
  }

  protected boolean isHttpPost() {
    return req != null && req.getMethod().equalsIgnoreCase("post");
  }

  /**
   * Determine whether some user is logged in or not.
   *
   * @return true if some user is logged in or false otherwise
   */
  public boolean isLoggedIn() {
    return getCurrentUser() != null;
  }

  public boolean isManagerRights() {
    User user = getCurrentUser();
    return user != null && user.hasManagerRights();
  }

  /**
   * Extract request parameter from request as Optional.
   *
   * @param request   request
   * @param paramName parameter name
   * @return wrapped value for the parameter
   */
  public Optional<String> getRequestParameter(HttpServletRequest request, String paramName) {
    return Optional.ofNullable(request.getParameter(paramName));
  }

  /**
   * Override this method if you need to load entities based on the id value before the PARAM interceptor is called.
   * You can also use this method to prepare a new, empty instance in case no id was provided. If the id parameter
   * alone
   * is not sufficient to load your entities, you can access the request object directly like we do here and read any
   * other parameter you need to prepare the action for the param phase.
   */
  @Override
  public void prepare() {
    // see if an id was provided in the request.
    // we don't use the PARAM - PREPARE - PARAM interceptor stack,
    // so we investigate the request object directly BEFORE the param interceptor is called
    // this allows us to load any existing instances that should be modified
    id = StringUtils.trimToNull(req.getParameter("id"));
  }

  /**
   * Override this method if you need to cancel action.
   */
  public String cancel() throws Exception {
    return CANCEL;
  }

  @StrutsParameter
  public void setCancel(String cancel) {
    this.cancel = StringUtils.trimToNull(cancel) != null;
  }

  /**
   * Utility to compare 2 objects for comparison when both converted to strings useful to compare if a submitted value
   * is the same as the persisted value.
   *
   * @return true only if o1.equals(o2)
   */
  protected boolean stringEquals(Object o1, Object o2) {
    // both null
    if (o1 == null && o2 == null) {
      return true;
    }
    if (o1 != null && o2 != null) {
      return o1.toString().equals(o2.toString());
    }
    return false;
  }

  /**
   * @return the registered IPT instance, or null if the IPT hasn't been registered yet.
   */
  public Ipt getRegisteredIpt() {
    return registrationManager.getIpt();
  }

  /**
   * @return default organisation named "No organisation" or null if it doesn't exist
   */
  @Nullable
  public Organisation getDefaultOrganisation() {
    return registrationManager.get(Constants.DEFAULT_ORG_KEY);
  }

  @Override
  public void withServletRequest(HttpServletRequest request) {
    this.req = request;
  }

  @Override
  public void withServletResponse(HttpServletResponse response) {
    this.response = response;
  }

  @Override
  public void withSession(Map<String, Object> session) {
    this.session = session;

    // always keep sth in the session otherwise the session is not maintained
    // e.g. the message redirect interceptor doesn't work
    if (session.isEmpty()) {
      session.put("-", true);
    }
  }

  // Compatibility: some interceptors/integrations still call setXxx* methods
  public void setServletRequest(HttpServletRequest request) {
    withServletRequest(request);
  }

  public void setServletResponse(HttpServletResponse response) {
    withServletResponse(response);
  }

  public void setSession(Map<String, Object> session) {
    withSession(session);
  }
}
