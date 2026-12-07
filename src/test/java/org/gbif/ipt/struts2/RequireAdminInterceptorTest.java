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
import org.gbif.ipt.config.Constants;
import org.gbif.ipt.model.User;

import jakarta.servlet.http.HttpServletRequest;
import java.util.HashMap;
import java.util.Map;

import org.apache.struts2.ActionContext;
import org.apache.struts2.ActionInvocation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class RequireAdminInterceptorTest {

  private RequireAdminInterceptor interceptor;
  private ActionInvocation invocation;
  private Map<String, Object> session;

  @BeforeEach
  void setUp() throws Exception {
    interceptor = new RequireAdminInterceptor();
    session = new HashMap<>();
    invocation = mock(ActionInvocation.class);
    when(invocation.invoke()).thenReturn(BaseAction.SUCCESS);
    HttpServletRequest request = mock(HttpServletRequest.class);
    when(request.getMethod()).thenReturn("GET");
    when(request.getServletPath()).thenReturn("/admin/users.do");
    ActionContext context = ActionContext.of(new HashMap<>())
        .withSession(session)
        .withServletRequest(request);
    when(invocation.getInvocationContext()).thenReturn(context);
  }

  private static User user(User.Role role) {
    User u = new User();
    u.setEmail("user@example.org");
    u.setRole(role);
    return u;
  }

  @Test
  public void anonymousUserIsRedirectedToLogin() throws Exception {
    assertEquals(BaseAction.LOGIN, interceptor.intercept(invocation));
    verify(invocation, never()).invoke();
  }

  /**
   * A logged-in manager is forbidden, not asked to log in (#3376).
   */
  @Test
  public void managerIsForbidden() throws Exception {
    session.put(Constants.SESSION_USER, user(User.Role.Manager));
    assertEquals(BaseAction.FORBIDDEN, interceptor.intercept(invocation));
    verify(invocation, never()).invoke();
  }

  @Test
  public void adminIsAllowed() throws Exception {
    session.put(Constants.SESSION_USER, user(User.Role.Admin));
    assertEquals(BaseAction.SUCCESS, interceptor.intercept(invocation));
  }
}
