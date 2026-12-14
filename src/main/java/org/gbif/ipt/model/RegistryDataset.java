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
package org.gbif.ipt.model;

import java.util.UUID;

import lombok.Value;

/**
 * A dataset in the GBIF Registry, as much of it as registering a resource needs to know before it takes the dataset
 * over: whose it is, and which installation serves it now. Titles may be null when the registry has none.
 */
@Value
public class RegistryDataset {

  UUID key;
  String title;
  UUID publishingOrganizationKey;
  String publishingOrganizationTitle;
  UUID installationKey;
  String installationTitle;
  boolean deleted;
}
