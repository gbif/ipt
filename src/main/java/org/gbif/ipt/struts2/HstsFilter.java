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

import java.io.IOException;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.FilterConfig;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.apache.commons.lang3.StringUtils;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.support.WebApplicationContextUtils;

/**
 * Adds the Strict-Transport-Security header to HTTPS responses when enabled in ipt.properties.
 * <p>
 * Container-wide filters (e.g. Tomcat's HttpHeaderSecurityFilter in conf/web.xml) are mapped after the IPT's own
 * filters, and the Struts filter does not continue the chain for actions, so they never reach IPT pages.
 * This filter must therefore be mapped before the Struts filter.
 */
public class HstsFilter implements Filter {

  static final String HEADER = "Strict-Transport-Security";
  private static final String FORWARDED_PROTO = "X-Forwarded-Proto";

  private AppConfig cfg;

  public HstsFilter() {
  }

  HstsFilter(AppConfig cfg) {
    this.cfg = cfg;
  }

  @Override
  public void init(FilterConfig filterConfig) throws ServletException {
    WebApplicationContext ctx = WebApplicationContextUtils.getWebApplicationContext(filterConfig.getServletContext());
    if (ctx != null) {
      cfg = ctx.getBean(AppConfig.class);
    }
  }

  @Override
  public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
      throws IOException, ServletException {
    if (cfg != null && cfg.isHstsEnabled()
        && request instanceof HttpServletRequest httpReq && response instanceof HttpServletResponse httpRes
        && isHttps(httpReq)) {
      String value = "max-age=" + cfg.getHstsMaxAge();
      if (cfg.isHstsIncludeSubDomains()) {
        value += "; includeSubDomains";
      }
      httpRes.setHeader(HEADER, value);
    }

    chain.doFilter(request, response);
  }

  /**
   * Browsers ignore the header over plain HTTP, so trusting X-Forwarded-Proto from a TLS-terminating proxy is safe.
   */
  private static boolean isHttps(HttpServletRequest request) {
    if (request.isSecure()) {
      return true;
    }
    // with several proxies the header can be a list, the first value is the client's protocol
    String proto = StringUtils.substringBefore(request.getHeader(FORWARDED_PROTO), ",");
    return "https".equalsIgnoreCase(StringUtils.trim(proto));
  }
}
