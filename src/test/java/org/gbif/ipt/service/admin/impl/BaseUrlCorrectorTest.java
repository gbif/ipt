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
import org.gbif.ipt.model.Ipt;
import org.gbif.ipt.model.voc.PublicationStatus;
import org.gbif.ipt.service.admin.RegistrationManager;
import org.gbif.ipt.service.manage.ResourceManager;
import org.gbif.ipt.service.manage.ResourcePublicationManager;
import org.gbif.utils.ExtendedResponse;
import org.gbif.utils.HttpClient;

import java.io.IOException;
import java.net.URL;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.servlet.ServletContext;

import org.apache.http.HttpResponse;
import org.apache.http.HttpVersion;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.message.BasicStatusLine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class BaseUrlCorrectorTest {

  private static final String HOST = "https://ipt.example.org";

  private final Map<String, String> properties = new HashMap<>();
  private AppConfig cfg;
  private HttpClient http;
  private ConfigWarnings warnings;
  private RegistrationManager registrationManager;
  private ResourceManager resourceManager;

  @BeforeEach
  public void setUp() throws IOException {
    cfg = mock(AppConfig.class);
    when(cfg.getProperty(anyString())).thenAnswer(i -> properties.get(i.<String>getArgument(0)));
    when(cfg.getBaseUrl()).thenAnswer(i -> properties.get(AppConfig.BASEURL));
    doAnswer(i -> properties.put(i.getArgument(0), i.getArgument(1))).when(cfg).setProperty(anyString(), anyString());
    http = mock(HttpClient.class);
    warnings = new ConfigWarnings();
    registrationManager = mock(RegistrationManager.class);
    resourceManager = mock(ResourceManager.class);
    when(resourceManager.list(any(PublicationStatus.class))).thenReturn(List.of());
  }

  private BaseUrlCorrector corrector(String contextPath) {
    DataDir dataDir = mock(DataDir.class);
    when(dataDir.isConfigured()).thenReturn(true);
    ServletContext servletContext = mock(ServletContext.class);
    when(servletContext.getContextPath()).thenReturn(contextPath);
    return new BaseUrlCorrector(cfg, dataDir, http, warnings, registrationManager, resourceManager,
        mock(ResourcePublicationManager.class), servletContext);
  }

  private static ExtendedResponse response(int statusCode, String content) {
    HttpResponse httpResponse = mock(HttpResponse.class);
    when(httpResponse.getStatusLine()).thenReturn(new BasicStatusLine(HttpVersion.HTTP_1_1, statusCode, ""));
    ExtendedResponse resp = new ExtendedResponse(httpResponse);
    resp.setContent(content);
    return resp;
  }

  private void answers(String baseUrl, int status, String content) throws Exception {
    // built first: Mockito refuses a mock created inside another stubbing
    ExtendedResponse response = response(status, content);
    when(http.get(eq(baseUrl + BaseUrlCorrector.CHECK_PATH), any(RequestConfig.class))).thenReturn(response);
  }

  @Test
  public void addsMissingContextPath() throws Exception {
    properties.put(AppConfig.BASEURL, HOST);
    BaseUrlCorrector corrector = corrector("/ipt");
    answers(HOST, 404, "Not Found");
    answers(HOST + "/ipt", 200, corrector.getToken() + "\n");

    assertTrue(corrector.check());

    assertEquals(HOST + "/ipt", properties.get(AppConfig.BASEURL));
    verify(cfg).saveConfig();
    // not registered: nothing to update in the Registry
    assertNull(properties.get(BaseUrlCorrector.CORRECTED_FROM));
    assertTrue(warnings.hasStepErrors(ConfigWarnings.BASE_URL));
  }

  @Test
  public void removesExtraContextPath() throws Exception {
    properties.put(AppConfig.BASEURL, HOST + "/ipt/");
    BaseUrlCorrector corrector = corrector("");
    answers(HOST + "/ipt", 404, "");
    answers(HOST, 200, corrector.getToken());

    assertTrue(corrector.check());

    assertEquals(HOST, properties.get(AppConfig.BASEURL));
  }

  @Test
  public void keepsBaseUrlThatReachesThisIpt() throws Exception {
    // e.g. a proxy maps https://ipt.example.org/ to the /ipt context
    properties.put(AppConfig.BASEURL, HOST);
    BaseUrlCorrector corrector = corrector("/ipt");
    answers(HOST, 200, corrector.getToken());

    assertTrue(corrector.check());

    assertEquals(HOST, properties.get(AppConfig.BASEURL));
    verify(cfg, never()).saveConfig();
    assertFalse(warnings.hasStepErrors(ConfigWarnings.BASE_URL));
  }

  @Test
  public void keepsBaseUrlWhenTheCandidateIsAnotherServer() throws Exception {
    properties.put(AppConfig.BASEURL, HOST);
    BaseUrlCorrector corrector = corrector("/ipt");
    answers(HOST, 404, "");
    // another IPT, or anything else that answers 200
    answers(HOST + "/ipt", 200, "some-other-token");

    assertFalse(corrector.check());

    assertEquals(HOST, properties.get(AppConfig.BASEURL));
    verify(cfg, never()).saveConfig();
  }

  @Test
  public void keepsBaseUrlWhenNothingAnswers() throws Exception {
    // a server that can't reach its own public address
    properties.put(AppConfig.BASEURL, HOST);
    BaseUrlCorrector corrector = corrector("/ipt");
    when(http.get(anyString(), any(RequestConfig.class))).thenThrow(new IOException("Connection refused"));

    assertFalse(corrector.check());

    assertEquals(HOST, properties.get(AppConfig.BASEURL));
  }

  @Test
  public void leavesLocalhostAlone() throws Exception {
    properties.put(AppConfig.BASEURL, "http://localhost:8080");
    BaseUrlCorrector corrector = corrector("/ipt");

    assertTrue(corrector.check());

    verify(http, never()).get(anyString(), any(RequestConfig.class));
  }

  @Test
  public void registeredIptKeepsTheNoticeUntilTheRegistrationIsUpdated() throws Exception {
    when(registrationManager.getIpt()).thenReturn(new Ipt());
    properties.put(AppConfig.BASEURL, HOST);
    BaseUrlCorrector corrector = corrector("/ipt");
    answers(HOST, 404, "");
    answers(HOST + "/ipt", 200, corrector.getToken());

    assertTrue(corrector.check());
    assertEquals(HOST, properties.get(BaseUrlCorrector.CORRECTED_FROM));

    // after a restart the notice is back
    ConfigWarnings afterRestart = new ConfigWarnings();
    warnings = afterRestart;
    BaseUrlCorrector restarted = corrector("/ipt");
    restarted.start();
    restarted.stop();
    assertTrue(afterRestart.hasStepErrors(ConfigWarnings.BASE_URL));

    restarted.registrationUpdated();
    assertFalse(afterRestart.hasStepErrors(ConfigWarnings.BASE_URL));
    assertEquals("", properties.get(BaseUrlCorrector.CORRECTED_FROM));
  }

  @Test
  public void candidate() throws Exception {
    assertEquals(HOST + "/ipt", BaseUrlCorrector.candidate(new URL(HOST), "/ipt"));
    assertEquals(HOST + "/ipt", BaseUrlCorrector.candidate(new URL(HOST + "/"), "/ipt"));
    assertEquals(HOST, BaseUrlCorrector.candidate(new URL(HOST + "/ipt"), ""));
    assertEquals("http://ipt.example.org:8080/ipt",
        BaseUrlCorrector.candidate(new URL("http://ipt.example.org:8080"), "/ipt"));
    assertEquals(HOST + "/ipt", BaseUrlCorrector.candidate(new URL(HOST + "/old"), "/ipt"));
    assertNull(BaseUrlCorrector.candidate(new URL(HOST + "/ipt/"), "/ipt"));
    assertNull(BaseUrlCorrector.candidate(new URL(HOST), ""));
  }
}
