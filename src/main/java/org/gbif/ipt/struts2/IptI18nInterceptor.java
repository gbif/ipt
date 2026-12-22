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
package org.gbif.ipt.struts2;

import org.gbif.ipt.config.AppConfig;

import jakarta.inject.Inject;

import java.io.Serial;
import java.util.Locale;

import org.apache.commons.lang3.LocaleUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.struts2.interceptor.I18nInterceptor;

/**
 * Limits the interface language to the languages supported by the IPT, which are those in the language menu.
 * The Struts2 i18n interceptor accepts any language known to the JRE.
 */
public class IptI18nInterceptor extends I18nInterceptor {

  @Serial
  private static final long serialVersionUID = -177385481327691899L;
  private static final Logger LOG = LogManager.getLogger(IptI18nInterceptor.class);

  private AppConfig appConfig;

  /**
   * @param requestedLocale value of the request_locale parameter, e.g. "fr" or "pt_BR"
   * @return the locale of the requested language, or null if the IPT doesn't support it: Struts2 then ignores the
   *     parameter and the current language stays
   */
  @Override
  protected Locale getLocaleFromParam(String requestedLocale) {
    if (requestedLocale == null) {
      return null;
    }

    String language;
    try {
      language = LocaleUtils.toLocale(requestedLocale).getLanguage();
    } catch (IllegalArgumentException e) {
      LOG.debug("Invalid request locale: {}", requestedLocale);
      return null;
    }

    if (!appConfig.isSupportedLanguage(language)) {
      LOG.debug("Unsupported request locale: {}", requestedLocale);
      return null;
    }

    // UK ensures a day-month-year order in formatted dates, as for visitors who didn't choose a language
    return Locale.ENGLISH.getLanguage().equals(language) ? Locale.UK : new Locale(language);
  }

  @Inject
  public void setAppConfig(AppConfig appConfig) {
    this.appConfig = appConfig;
  }
}
