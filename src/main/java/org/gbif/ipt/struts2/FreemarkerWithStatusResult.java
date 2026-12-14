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

import java.io.IOException;
import java.io.Serial;

import jakarta.servlet.http.HttpServletResponse;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.struts2.ActionInvocation;
import org.apache.struts2.ServletActionContext;
import org.apache.struts2.views.freemarker.FreemarkerResult;

import freemarker.template.TemplateException;
import lombok.Getter;
import lombok.Setter;

/**
 * A Struts2 Result using Freemarker, but also setting an HTTP status.
 * <p>
 * Compare HttpHeaderResult.
 */
@Setter
@Getter
public class FreemarkerWithStatusResult extends FreemarkerResult {

  @Serial
  private static final long serialVersionUID = -2494293347333549306L;

  private static final Logger LOG = LogManager.getLogger(FreemarkerWithStatusResult.class);

  private int status = -1;

  public FreemarkerWithStatusResult() {
    super();
  }

  public FreemarkerWithStatusResult(int status) {
    this();
    this.status = status;
  }

  @Override
  public void doExecute(String locationArg, ActionInvocation invocation) throws IOException, TemplateException {
    HttpServletResponse response = ServletActionContext.getResponse();

    if (status != -1) {
      response.setStatus(status);
    }

    // the error page of an exception: logged here, under org.gbif, so it is in admin.log, which the page points
    // admins to. Struts logs it in its own category, if at all, and a template error only in debug.log
    if (status >= 500 && invocation.getStack().findValue("exception") instanceof Throwable exception) {
      LOG.error("Unforeseen error on {}", ServletActionContext.getRequest().getRequestURI(), exception);
    }

    super.doExecute(locationArg, invocation);
  }
}
