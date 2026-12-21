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
import org.gbif.ipt.model.Resource;
import org.gbif.ipt.model.voc.PublicationStatus;
import org.gbif.ipt.service.admin.RegistrationManager;
import org.gbif.ipt.service.manage.ResourceManager;
import org.gbif.ipt.service.manage.ResourcePublicationManager;
import org.gbif.ipt.utils.URLUtils;
import org.gbif.utils.ExtendedResponse;
import org.gbif.utils.HttpClient;

import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import javax.annotation.Nullable;
import jakarta.servlet.ServletContext;

import org.apache.commons.lang3.StringUtils;
import org.apache.http.HttpHost;
import org.apache.http.client.config.RequestConfig;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Corrects the public URL (base URL) when it is missing or has an extra context path, e.g. {@code https://host} while
 * the IPT runs as {@code https://host/ipt} after being deployed as ipt.war instead of ROOT.war. With a wrong base URL
 * every link, style sheet and form on the pages points outside the IPT, so admins can't log in to fix it.
 * <p>
 * Shortly after start-up, on one background thread, the IPT asks for its own check token at the base URL. When the
 * answer isn't its token, it tries the same scheme and host with its own context path, and switches to that URL only
 * when the token comes back from there. Whatever fails to answer changes nothing: a server often can't reach its own
 * public address. Local URLs (localhost, the machine name) are left alone.
 * <p>
 * The GBIF Registry isn't updated: for a registered IPT a startup problem asks admins to update the registration, and
 * stays, across restarts too, until they do.
 */
public class BaseUrlCorrector {

  private static final Logger LOG = LogManager.getLogger(BaseUrlCorrector.class);

  /**
   * Served by {@link org.gbif.ipt.struts2.BaseUrlCheckFilter}, which answers with {@link #getToken()}.
   */
  public static final String CHECK_PATH = "/base-url-check";
  // the base URL before a correction, kept until the registration is updated
  static final String CORRECTED_FROM = "ipt.baseURL.correctedFrom";

  // the web server accepts requests by then; tried again in case it was slow to start
  static final List<Long> DELAYS_MS = List.of(
      TimeUnit.SECONDS.toMillis(30), TimeUnit.MINUTES.toMillis(2), TimeUnit.MINUTES.toMillis(10));
  private static final int TIMEOUT_MS = 5000;

  private final AppConfig cfg;
  private final DataDir dataDir;
  private final HttpClient http;
  private final ConfigWarnings warnings;
  private final RegistrationManager registrationManager;
  private final ResourceManager resourceManager;
  private final ResourcePublicationManager publicationManager;
  private final String contextPath;
  private final String token = UUID.randomUUID().toString();
  private ScheduledExecutorService executor;

  public BaseUrlCorrector(AppConfig cfg, DataDir dataDir, HttpClient http, ConfigWarnings warnings,
      RegistrationManager registrationManager, ResourceManager resourceManager,
      ResourcePublicationManager publicationManager, ServletContext servletContext) {
    this.cfg = cfg;
    this.dataDir = dataDir;
    this.http = http;
    this.warnings = warnings;
    this.registrationManager = registrationManager;
    this.resourceManager = resourceManager;
    this.publicationManager = publicationManager;
    this.contextPath = StringUtils.stripEnd(StringUtils.trimToEmpty(servletContext.getContextPath()), "/");
  }

  /**
   * The answer at {@link #CHECK_PATH}: new on every start, so only this running IPT knows it.
   */
  public String getToken() {
    return token;
  }

  /**
   * Shows a correction the registration hasn't caught up with yet and schedules the check (Spring init-method).
   */
  public synchronized void start() {
    if (executor != null) {
      return;
    }
    String correctedFrom = StringUtils.trimToNull(cfg.getProperty(CORRECTED_FROM));
    if (correctedFrom != null && isRegistered()) {
      warnings.addStepError(ConfigWarnings.BASE_URL, registrationMessage(correctedFrom, cfg.getBaseUrl()));
    }
    executor = Executors.newSingleThreadScheduledExecutor(r -> {
      Thread t = new Thread(r, "base-url-check");
      // never keeps the IPT from shutting down
      t.setDaemon(true);
      return t;
    });
    schedule(0);
  }

  /**
   * Stops the background thread (Spring destroy-method).
   */
  public synchronized void stop() {
    if (executor != null) {
      executor.shutdownNow();
      executor = null;
    }
  }

  /**
   * The registration was updated: the GBIF Registry has the current base URL, so a correction needs no more notice.
   */
  public void registrationUpdated() {
    if (StringUtils.isNotBlank(cfg.getProperty(CORRECTED_FROM))) {
      cfg.setProperty(CORRECTED_FROM, "");
      try {
        cfg.saveConfig();
      } catch (IOException e) {
        LOG.error("Couldn't save the IPT configuration", e);
      }
    }
    warnings.clearStepErrors(ConfigWarnings.BASE_URL);
  }

  private synchronized void schedule(int attempt) {
    if (executor == null || executor.isShutdown()) {
      return;
    }
    if (attempt >= DELAYS_MS.size()) {
      executor.shutdown();
      executor = null;
      return;
    }
    executor.schedule(() -> {
      boolean done;
      try {
        done = check();
      } catch (RuntimeException e) {
        LOG.error("Checking the public URL failed", e);
        done = false;
      }
      if (done) {
        stop();
      } else {
        schedule(attempt + 1);
      }
    }, DELAYS_MS.get(attempt), TimeUnit.MILLISECONDS);
  }

  /**
   * @return false when it is worth trying again later: neither the base URL nor the corrected one reached this IPT
   */
  boolean check() {
    String baseUrl = StringUtils.trimToNull(cfg.getBaseUrl());
    // before setup the wizard sets the base URL
    if (!dataDir.isConfigured() || baseUrl == null) {
      return true;
    }
    URL url;
    try {
      url = new URL(baseUrl);
    } catch (MalformedURLException e) {
      LOG.warn("The public URL {} isn't a valid URL", baseUrl);
      return true;
    }
    if (URLUtils.isLocalhost(url) || URLUtils.isHostName(url)) {
      return true;
    }
    if (reachesThisIpt(baseUrl)) {
      LOG.debug("The public URL {} reaches this IPT", baseUrl);
      return true;
    }
    String candidate = candidate(url, contextPath);
    if (candidate == null || !reachesThisIpt(candidate)) {
      LOG.info("The public URL {} doesn't reach this IPT, or this IPT couldn't check it", baseUrl);
      return false;
    }
    correct(baseUrl, candidate);
    return true;
  }

  /**
   * @return the base URL with the IPT's context path in place of its path, or null when that is the base URL already
   */
  @Nullable
  static String candidate(URL baseUrl, String contextPath) {
    String path = StringUtils.stripEnd(baseUrl.getPath(), "/");
    if (path.equals(contextPath)) {
      return null;
    }
    String port = baseUrl.getPort() == -1 ? "" : ":" + baseUrl.getPort();
    return baseUrl.getProtocol() + "://" + baseUrl.getHost() + port + contextPath;
  }

  private boolean reachesThisIpt(String baseUrl) {
    String checkUrl = StringUtils.stripEnd(baseUrl, "/") + CHECK_PATH;
    try {
      RequestConfig.Builder config = RequestConfig.custom()
          .setConnectTimeout(TIMEOUT_MS)
          .setSocketTimeout(TIMEOUT_MS);
      // a request with its own configuration doesn't get the client's proxy
      String proxy = StringUtils.trimToNull(cfg.getProperty(AppConfig.PROXY));
      if (proxy != null) {
        HttpHost proxyHost = URLUtils.getHost(proxy);
        config.setProxy(proxyHost);
      }
      ExtendedResponse response = http.get(checkUrl, config.build());
      return response != null && response.getStatusCode() == 200
          && token.equals(StringUtils.trim(response.getContent()));
    } catch (Exception e) {
      LOG.debug("Couldn't check {}: {}", checkUrl, e.getMessage());
      return false;
    }
  }

  private void correct(String from, String to) {
    LOG.warn("The public URL {} doesn't reach this IPT, but {} does: the public URL is changed to it", from, to);
    cfg.setProperty(AppConfig.BASEURL, to);
    boolean registered = isRegistered();
    if (registered && StringUtils.isBlank(cfg.getProperty(CORRECTED_FROM))) {
      // the Registry has the URL from before the first correction
      cfg.setProperty(CORRECTED_FROM, from);
    }
    try {
      cfg.saveConfig();
    } catch (IOException e) {
      LOG.error("Couldn't save the corrected public URL {}: it is used until the IPT restarts", to, e);
    }
    updateResourceUrlIdentifiers();
    if (registered) {
      warnings.addStepError(ConfigWarnings.BASE_URL, registrationMessage(from, to));
    } else {
      warnings.addStepError(ConfigWarnings.BASE_URL, "The public URL " + from + " didn't reach this IPT."
          + " It was changed to " + to + ", which does. Check it in the IPT settings.");
    }
  }

  private static String registrationMessage(String from, String to) {
    return "The public URL " + from + " didn't reach this IPT. It was changed to " + to + ", which does. The GBIF"
        + " Registry still has the old URL: update the registration under Administration > GBIF registration.";
  }

  /**
   * Like changing the public URL in the settings: public resources list their page URL as an identifier.
   */
  private void updateResourceUrlIdentifiers() {
    List<Resource> resources = new ArrayList<>(resourceManager.list(PublicationStatus.PUBLIC));
    resources.addAll(resourceManager.list(PublicationStatus.REGISTERED));
    for (Resource resource : resources) {
      try {
        publicationManager.updateAlternateIdentifierForIPTURLToResource(resource);
      } catch (RuntimeException e) {
        LOG.error("Couldn't update the URL identifier of resource {}", resource.getShortname(), e);
      }
    }
  }

  private boolean isRegistered() {
    return registrationManager.getIpt() != null;
  }
}
