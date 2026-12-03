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
package org.gbif.ipt.config;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ConfigWarningsTest {

  @Test
  public void testClearingAStepKeepsTheOthers() {
    ConfigWarnings warnings = new ConfigWarnings();
    warnings.addStartupError("Resources directory cannot be read");
    warnings.addStepError(ConfigWarnings.REGISTRY_VOCABULARIES, "Registry down");
    warnings.addStepError(ConfigWarnings.REGISTRY_VOCABULARIES, "Couldn't load vocabularies");
    warnings.addStepError(ConfigWarnings.REGISTRY_EXTENSIONS, "Registry down");

    // the same message of two steps is shown once
    assertEquals(List.of("Resources directory cannot be read", "Registry down", "Couldn't load vocabularies"),
        warnings.getStartupErrors());

    warnings.clearStepErrors(ConfigWarnings.REGISTRY_VOCABULARIES);
    assertEquals(List.of("Resources directory cannot be read", "Registry down"), warnings.getStartupErrors());

    warnings.clearStepErrors(ConfigWarnings.REGISTRY_EXTENSIONS);
    assertEquals(List.of("Resources directory cannot be read"), warnings.getStartupErrors());
    assertTrue(warnings.hasStartupErrors());
  }

  @Test
  public void testClearingTheOnlyStep() {
    ConfigWarnings warnings = new ConfigWarnings();
    warnings.addStepError(ConfigWarnings.PROXY, "Proxy unreachable");
    warnings.clearStepErrors(ConfigWarnings.PROXY);
    assertFalse(warnings.hasStartupErrors());

    // clearing a step that never failed changes nothing
    warnings.clearStepErrors(ConfigWarnings.PROXY);
    assertFalse(warnings.hasStartupErrors());
  }

  @Test
  public void testNullMessageIsIgnored() {
    ConfigWarnings warnings = new ConfigWarnings();
    warnings.addStartupError(new RuntimeException());
    warnings.addStepError(ConfigWarnings.PROXY, null);
    assertFalse(warnings.hasStartupErrors());
  }
}
