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
package org.gbif.ipt.service;

import lombok.Getter;

/**
 * Exception thrown when adding a file or importing a dwc archive has failed.
 */
public class ImportException extends Exception {

  /**
   * Text key telling the user why the import failed, null if there's nothing more specific than the failure.
   */
  @Getter
  private final String reasonKey;

  /**
   * The arguments of the reason's text, never null.
   */
  @Getter
  private final String[] reasonArgs;

  public ImportException(String message) {
    this(message, null, null);
  }

  public ImportException(String message, Throwable cause) {
    this(message, cause, null);
  }

  public ImportException(Throwable cause) {
    super(cause);
    this.reasonKey = null;
    this.reasonArgs = new String[0];
  }

  /**
   * @param reasonKey  text key telling the user why the import failed, null if there's nothing more specific to say
   * @param reasonArgs the arguments of the reason's text
   */
  public ImportException(String message, Throwable cause, String reasonKey, String... reasonArgs) {
    super(message, cause);
    this.reasonKey = reasonKey;
    this.reasonArgs = reasonArgs == null ? new String[0] : reasonArgs;
  }

}
