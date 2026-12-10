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

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HstsFilterTest {

  @Mock
  private AppConfig cfg;

  @Mock
  private HttpServletRequest request;

  @Mock
  private HttpServletResponse response;

  @Mock
  private FilterChain chain;

  private void givenHsts(boolean enabled, long maxAge, boolean includeSubDomains) {
    when(cfg.isHstsEnabled()).thenReturn(enabled);
    lenient().when(cfg.getHstsMaxAge()).thenReturn(maxAge);
    lenient().when(cfg.isHstsIncludeSubDomains()).thenReturn(includeSubDomains);
  }

  private void runFilter() throws Exception {
    new HstsFilter(cfg).doFilter(request, response, chain);
    verify(chain).doFilter(request, response);
  }

  @Test
  void disabledSendsNoHeader() throws Exception {
    givenHsts(false, 31536000, false);

    runFilter();

    verify(response, never()).setHeader(anyString(), anyString());
  }

  @Test
  void secureRequestGetsHeader() throws Exception {
    givenHsts(true, 31536000, false);
    when(request.isSecure()).thenReturn(true);

    runFilter();

    verify(response).setHeader(HstsFilter.HEADER, "max-age=31536000");
  }

  @Test
  void includeSubDomainsIsAppended() throws Exception {
    givenHsts(true, 600, true);
    when(request.isSecure()).thenReturn(true);

    runFilter();

    verify(response).setHeader(HstsFilter.HEADER, "max-age=600; includeSubDomains");
  }

  @Test
  void forwardedHttpsGetsHeader() throws Exception {
    givenHsts(true, 31536000, false);
    when(request.getHeader("X-Forwarded-Proto")).thenReturn("HTTPS, http");

    runFilter();

    verify(response).setHeader(HstsFilter.HEADER, "max-age=31536000");
  }

  @Test
  void plainHttpSendsNoHeader() throws Exception {
    givenHsts(true, 31536000, false);
    when(request.getHeader("X-Forwarded-Proto")).thenReturn(null);

    runFilter();

    verify(response, never()).setHeader(anyString(), anyString());
  }

  @Test
  void missingConfigSendsNoHeader() throws Exception {
    new HstsFilter().doFilter(request, response, chain);

    verify(chain).doFilter(request, response);
    verify(response, never()).setHeader(anyString(), anyString());
  }
}
