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

import org.gbif.ipt.config.AppConfig;
import org.gbif.ipt.config.Constants;
import org.gbif.ipt.model.User;
import org.gbif.ipt.service.admin.LoginThrottle;
import org.gbif.ipt.service.admin.RegistrationManager;
import org.gbif.ipt.service.admin.UserAccountManager;
import org.gbif.ipt.struts2.CsrfInterceptor;
import org.gbif.ipt.struts2.RequirePost;
import org.gbif.ipt.struts2.SimpleTextProvider;
import org.gbif.ipt.utils.CsrfTokenUtils;

import jakarta.inject.Inject;
import java.io.IOException;
import java.io.Serial;
import java.util.List;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.struts2.interceptor.parameter.StrutsParameter;

import lombok.Getter;

/**
 * Action handling login and logout only. Login happens on the login page, which also provides the IPT administrator
 * contact in case of problems or to create a new account.
 */
public class LoginAction extends POSTAction {

  private static final Logger LOG = LogManager.getLogger(LoginAction.class);

  @Serial
  private static final long serialVersionUID = -863287752175768744L;

  private final UserAccountManager userManager;
  private final LoginThrottle loginThrottle;

  @Getter
  private String redirectUrl;
  @Getter
  private String email;
  @Getter
  private String password;
  @Getter
  private String adminEmail;
  private String csrfToken;

  @Inject
  public LoginAction(
      SimpleTextProvider textProvider,
      AppConfig cfg,
      RegistrationManager registrationManager,
      UserAccountManager userManager,
      LoginThrottle loginThrottle) {
    super(textProvider, cfg, registrationManager);
    this.userManager = userManager;
    this.loginThrottle = loginThrottle;
  }

  @Override
  public void prepare() {
    super.prepare();

    // If the user clicked "login" from a public page, no interceptor stored the original URL.
    // Capture it from the HTTP Referer header (only if it points to our own base URL).
    if (session.get(Constants.SESSION_REFERER) == null && req != null) {
      String refererHeader = req.getHeader("Referer");
      String base = getBase();

      if (StringUtils.isNotBlank(refererHeader) && StringUtils.isNotBlank(base) && refererHeader.startsWith(base)) {
        String relative = refererHeader.substring(base.length());
        // normalize to something like "/resource?r=..."
        if (StringUtils.isBlank(relative)) {
          relative = "/";
        } else if (!relative.startsWith("/")) {
          relative = "/" + relative;
        }

        // avoid redirecting back to the login page itself
        if (!(relative.endsWith("login.do") || relative.endsWith("login"))) {
          LOG.debug("Storing referer from header into session: {}", relative);
          session.put(Constants.SESSION_REFERER, relative);
        }
      }
    }

    adminEmail = userManager.getDefaultAdminEmail();
    if (StringUtils.isBlank(adminEmail)) {
      // a deactivated admin cannot be reached
      List<User> users = userManager.list(User.Role.Admin).stream().filter(u -> !u.isDeactivated()).toList();

      if (!users.isEmpty()) {
        adminEmail = users.get(0).getEmail();
      } else {
        LOG.error("Failed to load the default admin email");
      }
    }
  }

  public String login() throws IOException {
    // user already logged in, return
    if (session.get(Constants.SESSION_USER) != null) {
      setRedirectUrl();
      return SUCCESS;
    }

    if (email != null) {
      // prevent login CSRF: the form must send the token of this session, which another site can't know
      if (!CsrfTokenUtils.matches((String) session.get(Constants.SESSION_CSRF_TOKEN), csrfToken)) {
        LOG.warn("Login rejected: missing or wrong CSRF token, e.g. an expired session or a malicious attack");
        addActionError(getText("login.token.invalid"));
      } else if (!loginThrottle.tryAttempt(email)) {
        // checked before the password, so a paused account gives the same answer whether the password is right or not
        addActionError(getText("login.paused"));
        LOG.debug("Login as {} rejected: paused after repeated failed attempts", email);
      } else {
        User authUser = userManager.authenticate(email.trim(), StringUtils.trimToEmpty(password));
        if (authUser == null) {
          addActionError(getText("admin.user.wrong.email.password.combination"));
          LOG.info("User {} failed to log in", email);
        } else if (authUser.isDeactivated()) {
          addActionError(getText("admin.user.login.deactivated"));
          LOG.info("Deactivated user {} attempted to log in", email);
        } else {
          LOG.info("User {} logged in successfully", email);
          loginThrottle.recordSuccess(email);
          authUser.setLastLoginToNow();
          userManager.save();
          logIn(authUser);

          int sessionTimeout = cfg.getSessionTimeout();
          LOG.debug("Setting session timeout to {} seconds", sessionTimeout);
          req.getSession().setMaxInactiveInterval(sessionTimeout);

          // remember the previous URL to redirect back to
          setRedirectUrl();
          return SUCCESS;
        }
      }
    }
    return INPUT;
  }

  /**
   * POST only, so another site can't log the user out with a link or an image.
   */
  @RequirePost
  public String logout() {
    redirectUrl = getBase() + "/";
    session.clear();
    return SUCCESS;
  }

  private void setRedirectUrl() {
    redirectUrl = getBase() + "/";
    // if we have a request, refer back to the originally requested page
    String referer = (String) session.get(Constants.SESSION_REFERER);
    LOG.debug("Session's referer: {}", referer);

    if (StringUtils.isNotEmpty(referer) && !(referer.endsWith("login.do") || referer.endsWith("login"))) {
      redirectUrl = getBase() + referer;
    }

    // remove referer from session
    session.remove(Constants.SESSION_REFERER);

    LOG.info("Redirecting to {}", redirectUrl);
  }

  public void setRedirectUrl(String redirectUrl) {
    this.redirectUrl = redirectUrl;
  }

  @StrutsParameter
  public void setEmail(String email) {
    this.email = email;
  }

  @StrutsParameter
  public void setPassword(String password) {
    this.password = password;
  }

  @StrutsParameter
  public void setAdminEmail(String adminEmail) {
    this.adminEmail = adminEmail;
  }

  /**
   * @return the CSRF token of the session for the login form, created when the form is first shown. Login replaces
   * it with a new one (see {@link BaseAction#logIn(User)}).
   */
  public String getLoginToken() {
    return CsrfInterceptor.getOrCreateToken(session);
  }

  /**
   * @return the menu key of the section the user goes to after login, for "Log in to continue to …", when they were
   * sent to the login page from a manager or admin page; null otherwise
   */
  public String getContinueToKey() {
    String referer = session == null ? null : (String) session.get(Constants.SESSION_REFERER);
    if (referer == null) {
      return null;
    } else if (referer.startsWith("/manage/")) {
      return "menu.manage";
    } else if (referer.startsWith("/admin/")) {
      return "menu.admin";
    }
    return null;
  }

  @StrutsParameter
  public void setCsrfToken(String csrfToken) {
    this.csrfToken = csrfToken;
  }
}
