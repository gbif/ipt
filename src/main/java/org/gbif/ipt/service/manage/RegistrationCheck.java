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
package org.gbif.ipt.service.manage;

import org.gbif.ipt.model.RegistryDataset;

import javax.annotation.Nullable;

import lombok.Value;

/**
 * What registering a resource will do, decided from its alternative identifiers (for Camtrap DP: GBIF dataset URLs in
 * its related identifiers): create a new GBIF dataset, take over an existing one, or nothing yet. The registration
 * dialog shows it before the user confirms, and registration itself goes by it.
 * <p>
 * Only identifiers that are keys of GBIF datasets count. Other UUIDs, and keys of other organisations' deleted
 * datasets, are plain identifiers and don't stop a new dataset from being created. A deleted dataset of the
 * organisation blocks registration until GBIF restores it.
 */
@Value
public class RegistrationCheck {

  public enum Outcome {
    /** No alternative identifier is a GBIF dataset: registration creates a new dataset. */
    NEW_DATASET,
    /** One alternative identifier is a dataset of the publishing organisation: registration takes it over. */
    REPLACE,
    /** The identifiers point at datasets that can't be taken over: registration is refused, see the reason. */
    BLOCKED
  }

  Outcome outcome;
  /** For REPLACE: the dataset taken over. For BLOCKED, the dataset concerned if there is one. */
  @Nullable
  RegistryDataset dataset;
  /** For BLOCKED: why, and what to change, as HTML (translated text, values escaped). */
  @Nullable
  String reason;

  public static RegistrationCheck newDataset() {
    return new RegistrationCheck(Outcome.NEW_DATASET, null, null);
  }

  public static RegistrationCheck replace(RegistryDataset dataset) {
    return new RegistrationCheck(Outcome.REPLACE, dataset, null);
  }

  public static RegistrationCheck blocked(@Nullable RegistryDataset dataset, String reason) {
    return new RegistrationCheck(Outcome.BLOCKED, dataset, reason);
  }
}
