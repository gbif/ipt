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

import org.gbif.ipt.action.BaseAction;
import org.gbif.ipt.action.HealthAction;
import org.gbif.ipt.config.Constants;
import org.gbif.ipt.config.ConfigWarnings;
import org.gbif.ipt.config.SetupAction;
import org.gbif.ipt.model.User;
import org.gbif.ipt.service.admin.ConfigManager;

import jakarta.inject.Inject;
import java.io.Serial;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.struts2.dispatcher.Parameter;
import org.apache.struts2.ActionInvocation;
import org.apache.struts2.interceptor.AbstractInterceptor;

import static org.gbif.ipt.config.Constants.CANCEL;

/**
 * An Interceptor that checks if the basic IPT setup is complete and redirects to the respective setup page otherwise.
 * It also looks for a request parameter "cancel" and returns a result with the same name in case there is any non
 * empty content existing.
 * This helps setting up forms to avoid the execution of the params interceptor early on.
 */
public class SetupAndCancelInterceptor extends AbstractInterceptor {

  @Serial
  private static final long serialVersionUID = 1988717332926909383L;

  private static final Logger LOG = LogManager.getLogger(SetupAndCancelInterceptor.class);

  public static final String SETUP_RESULTNAME = "setupIncomplete";

  private ConfigManager configManager;
  private ConfigWarnings warnings;

  @Override
  public String intercept(ActionInvocation invocation) throws Exception {
    if (!configManager.setupComplete()) {
      Object action = invocation.getAction();
      if (action instanceof SetupAction) {
        return invocation.invoke();
      } else {
        LOG.info("Setup incomplete - redirect to setup");
        return SETUP_RESULTNAME;
      }
    }

    // check if any non empty content exists in cancel request parameter
    Parameter cancel = invocation.getInvocationContext().getParameters().get(CANCEL);
    if (cancel.isDefined()) {
      Object action = invocation.getAction();
      if (action instanceof BaseAction) {
        BaseAction ba = (BaseAction) action;
        ba.setCancel("true");
      } else {
        return CANCEL;
      }
    }

    // admins only, one line pointing to the health page, which lists the problems
    if (warnings.hasStartupErrors()) {
      Object action = invocation.getAction();
      if (action instanceof BaseAction ba && !(action instanceof HealthAction) && isAdmin(invocation)) {
        String msg = ba.getAlertText("admin.startup.warnings", ba.getBaseURL());
        if (!ba.getActionWarnings().contains(msg)) {
          ba.addActionWarning(msg);
        }
      }
    }

    return invocation.invoke();
  }

  private static boolean isAdmin(ActionInvocation invocation) {
    Map<String, Object> session = invocation.getInvocationContext().getSession();
    return session != null && session.get(Constants.SESSION_USER) instanceof User user && user.hasAdminRights();
  }

  @Inject
  public void setConfigManager(ConfigManager configManager) {
    this.configManager = configManager;
  }

  @Inject
  public void setWarnings(ConfigWarnings warnings) {
    this.warnings = warnings;
  }
}
