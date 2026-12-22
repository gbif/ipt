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

import org.gbif.ipt.IptBaseTest;
import org.gbif.ipt.config.AppConfig;

import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

@ExtendWith(MockitoExtension.class)
public class IptI18nInterceptorTest extends IptBaseTest {

  @InjectMocks
  private IptI18nInterceptor interceptor = new IptI18nInterceptor();

  // inject spy into interceptor
  @Spy
  private AppConfig appConfigSpy;

  @ParameterizedTest
  @ValueSource(strings = {"fr", "zh", "ja", "es", "pt", "ru"})
  public void testSupportedLanguages(String language) {
    assertEquals(new Locale(language), interceptor.getLocaleFromParam(language));
  }

  @ParameterizedTest
  @ValueSource(strings = {"en", "en_GB", "en_US"})
  public void testEnglishUsesUkDates(String requestedLocale) {
    assertEquals(Locale.UK, interceptor.getLocaleFromParam(requestedLocale));
  }

  @Test
  public void testCountryIsIgnored() {
    assertEquals(new Locale("pt"), interceptor.getLocaleFromParam("pt_BR"));
  }

  /**
   * Farsi and Turkish have a translation file, but aren't supported.
   */
  @ParameterizedTest
  @ValueSource(strings = {"fa", "fa_IR", "tr", "it", "$", "", "english"})
  public void testUnsupportedLanguagesAreIgnored(String requestedLocale) {
    assertNull(interceptor.getLocaleFromParam(requestedLocale));
  }

  @Test
  public void testNull() {
    assertNull(interceptor.getLocaleFromParam(null));
  }
}
