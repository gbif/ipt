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
package org.gbif.ipt.action.manage;

import org.gbif.ipt.config.AppConfig;
import org.gbif.ipt.model.RegistryDataset;
import org.gbif.ipt.service.RegistryException;
import org.gbif.ipt.service.admin.RegistrationManager;
import org.gbif.ipt.service.manage.RegistrationCheck;
import org.gbif.ipt.service.manage.ResourceManager;
import org.gbif.ipt.service.manage.ResourcePublicationManager;
import org.gbif.ipt.struts2.SimpleTextProvider;

import jakarta.inject.Inject;
import java.io.Serial;
import java.util.HashMap;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import lombok.Getter;

/**
 * What registering the resource will do, fetched by the overview's registration checklist after the page has loaded
 * and by the registration dialog when it opens: it says when registering connects the resource to an existing GBIF
 * dataset, and why registering is refused. Changes nothing.
 * <ul>
 *   <li>outcome: NEW_DATASET, REPLACE, BLOCKED, NO_ORGANISATION when the resource has no publishing organisation yet
 *   to check the datasets against, or UNAVAILABLE when the registry couldn't be asked</li>
 *   <li>dataset (REPLACE, and BLOCKED for one dataset): key, title, publishingOrganizationTitle, installationTitle</li>
 *   <li>reason (BLOCKED): why, and what to change, as HTML</li>
 * </ul>
 */
public class RegistrationCheckAction extends ManagerBaseAction {

  @Serial
  private static final long serialVersionUID = 4520945217032863418L;

  private static final Logger LOG = LogManager.getLogger(RegistrationCheckAction.class);

  private final ResourcePublicationManager resourcePublicationManager;

  @Getter
  private final Map<String, Object> check = new HashMap<>();

  @Inject
  public RegistrationCheckAction(
      SimpleTextProvider textProvider,
      AppConfig cfg,
      RegistrationManager registrationManager,
      ResourceManager resourceManager,
      ResourcePublicationManager resourcePublicationManager) {
    super(textProvider, cfg, registrationManager, resourceManager);
    this.resourcePublicationManager = resourcePublicationManager;
  }

  @Override
  public String execute() {
    if (resource == null) {
      check.put("outcome", "UNAVAILABLE");
      return SUCCESS;
    }
    // registering needs the organisation anyway, and the checklist says so
    if (resource.getOrganisation() == null || resource.getOrganisation().getKey() == null) {
      check.put("outcome", "NO_ORGANISATION");
      return SUCCESS;
    }
    try {
      RegistrationCheck result =
          resourcePublicationManager.checkRegistration(resource, resource.getOrganisation(), this);
      check.put("outcome", result.getOutcome().name());
      if (result.getReason() != null) {
        check.put("reason", result.getReason());
      }
      RegistryDataset dataset = result.getDataset();
      if (dataset != null) {
        Map<String, Object> d = new HashMap<>();
        d.put("key", dataset.getKey().toString());
        d.put("title", dataset.getTitle());
        // the dialog says who publishes it: the key if the title couldn't be had, as the refusal texts do
        d.put("publishingOrganizationTitle", StringUtils.defaultIfBlank(dataset.getPublishingOrganizationTitle(),
            dataset.getPublishingOrganizationKey() == null ? null : dataset.getPublishingOrganizationKey().toString()));
        d.put("installationTitle", dataset.getInstallationTitle());
        check.put("dataset", d);
      }
    } catch (RegistryException e) {
      LOG.warn("Couldn't check the registration of resource {} with the registry: {}", resource.getShortname(),
          e.getMessage());
      check.clear();
      check.put("outcome", "UNAVAILABLE");
    }
    return SUCCESS;
  }
}
