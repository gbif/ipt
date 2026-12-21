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

import org.gbif.ipt.service.admin.impl.BaseUrlCorrector;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.FilterConfig;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.support.WebApplicationContextUtils;

/**
 * Answers {@link BaseUrlCorrector#CHECK_PATH} with the running IPT's check token, so the IPT can tell whether a URL
 * reaches it and not another server. Mapped to that path only, before the Struts filter, and works before setup.
 */
public class BaseUrlCheckFilter implements Filter {

  private BaseUrlCorrector corrector;

  @Override
  public void init(FilterConfig filterConfig) throws ServletException {
    WebApplicationContext ctx = WebApplicationContextUtils.getWebApplicationContext(filterConfig.getServletContext());
    if (ctx != null) {
      corrector = ctx.getBean(BaseUrlCorrector.class);
    }
  }

  @Override
  public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
      throws IOException, ServletException {
    if (corrector == null || !(response instanceof HttpServletResponse httpRes)) {
      chain.doFilter(request, response);
      return;
    }
    httpRes.setStatus(HttpServletResponse.SC_OK);
    httpRes.setContentType("text/plain");
    httpRes.setCharacterEncoding(StandardCharsets.UTF_8.name());
    // a cached answer would come from an earlier start, or from another server
    httpRes.setHeader("Cache-Control", "no-store");
    httpRes.getWriter().write(corrector.getToken());
  }
}
