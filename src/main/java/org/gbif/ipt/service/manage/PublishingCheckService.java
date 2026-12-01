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

import org.gbif.ipt.model.DataPackageMapping;
import org.gbif.ipt.model.Resource;
import org.gbif.ipt.model.User;
import org.gbif.ipt.model.voc.MetadataSection;
import org.gbif.ipt.service.admin.RegistrationManager;
import org.gbif.ipt.validation.ActionValidationResult;
import org.gbif.ipt.validation.DataPackageMetadataValidator;
import org.gbif.ipt.validation.EmlValidator;
import org.gbif.ipt.validation.SectionErrorCollector;

import java.util.List;

import javax.annotation.Nullable;

import jakarta.inject.Inject;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Runs a {@link PublishingCheck} for a resource: gathers its facts, metadata validation included, and applies the
 * overview's rules to them. For publishing that doesn't go through the overview: bulk publishing and auto-publishing.
 */
public class PublishingCheckService {

  private static final Logger LOG = LogManager.getLogger(PublishingCheckService.class);

  private final EmlValidator emlValidator;
  private final DataPackageMetadataValidator dataPackageMetadataValidator;
  private final RegistrationManager registrationManager;

  @Inject
  public PublishingCheckService(EmlValidator emlValidator, DataPackageMetadataValidator dataPackageMetadataValidator,
                                RegistrationManager registrationManager) {
    this.emlValidator = emlValidator;
    this.dataPackageMetadataValidator = dataPackageMetadataValidator;
    this.registrationManager = registrationManager;
  }

  /**
   * @param user who publishes; null for auto-publishing, which has no user
   */
  public PublishingCheck check(Resource resource, @Nullable User user) {
    PublishingCheck.Facts facts = PublishingCheck.factsOf(resource, user,
        registrationManager.findPrimaryDoiAgencyAccount() != null);
    if (resource.isDataPackage()) {
      facts.allRequiredFieldsMapped(allRequiredFieldsMapped(resource));
    }
    // DwC-DP metadata is EML, like for DwC-A
    if (!resource.isDataPackage() || resource.isDwcDp()) {
      SectionErrorCollector ec = emlValidator.validateAllSections(resource);
      facts.validMetadata(ec.getResult().values().stream().noneMatch(ActionValidationResult::hasErrors))
          .missingBasicMetadata(hasErrors(ec, MetadataSection.BASIC_SECTION)
              || hasErrors(ec, MetadataSection.CONTACTS_SECTION));
    } else {
      facts.validMetadata(dataPackageMetadataValidator.isValid(resource));
    }
    return new PublishingCheck(facts);
  }

  /**
   * True if every mapping has its table's required fields mapped. A schema that can't be read counts as mapped, as on
   * the overview, which logs it.
   */
  private static boolean allRequiredFieldsMapped(Resource resource) {
    List<DataPackageMapping> mappings = resource.getDataPackageMappings();
    if (mappings == null) {
      return true;
    }
    try {
      return mappings.stream().allMatch(m -> m.getMissingRequiredFields().isEmpty());
    } catch (RuntimeException e) {
      LOG.error("Failed to check if all required fields are mapped for data package resource {}",
          resource.getShortname(), e);
      return true;
    }
  }

  private static boolean hasErrors(SectionErrorCollector ec, MetadataSection section) {
    ActionValidationResult result = ec.getResult().get(section.toString());
    return result != null && result.hasErrors();
  }
}
