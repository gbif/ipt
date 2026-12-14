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

import org.gbif.dwc.terms.DwcTerm;
import org.gbif.dwc.terms.Term;
import org.gbif.ipt.config.Constants;
import org.gbif.ipt.model.Extension;
import org.gbif.ipt.model.ExtensionMapping;
import org.gbif.ipt.model.Organisation;
import org.gbif.ipt.model.PropertyMapping;
import org.gbif.ipt.model.Resource;
import org.gbif.ipt.model.voc.IdentifierStatus;
import org.gbif.ipt.model.voc.PublicationStatus;
import org.gbif.ipt.service.manage.PublishingCheck.Blocker;
import org.gbif.ipt.service.manage.PublishingCheck.Confirmation;
import org.gbif.ipt.service.manage.PublishingCheck.Facts;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class PublishingCheckTest {

  private static PublishingCheck check(Facts facts) {
    return new PublishingCheck(facts);
  }

  private static void assertPublishable(Confirmation expected, Facts facts) {
    PublishingCheck check = check(facts);
    assertEquals(List.of(), check.getBlockers());
    assertTrue(check.isCanPublish());
    assertEquals(expected, check.getConfirmation());
  }

  private static void assertBlocked(List<Blocker> expected, Facts facts) {
    PublishingCheck check = check(facts);
    assertEquals(expected, check.getBlockers());
    assertFalse(check.isCanPublish());
    assertNull(check.getConfirmation());
  }

  @Test
  public void firstVersionIsMajorWithoutDoi() {
    assertPublishable(Confirmation.MAJOR_VERSION_WITHOUT_DOI, new Facts());
  }

  @Test
  public void laterVersionWithoutDoiIsMinor() {
    assertPublishable(Confirmation.MINOR_VERSION, new Facts().published(true).status(PublicationStatus.PUBLIC));
  }

  @Test
  public void dataPackagesAlwaysAskTheSameQuestion() {
    assertPublishable(Confirmation.PUBLISH, new Facts().dataPackage(true));
    assertPublishable(Confirmation.PUBLISH, new Facts().dataPackage(true).published(true));
    assertPublishable(Confirmation.PUBLISH, new Facts().dataPackage(true).published(true)
        .status(PublicationStatus.REGISTERED).registered(true));
  }

  @Test
  public void deletedHasNoReasonsButCantBePublished() {
    assertBlocked(List.of(), new Facts().deleted(true).validMetadata(false).hasOrganisation(false));
  }

  @Test
  public void missingBasicMetadataIsNotAlsoReportedAsInvalid() {
    assertBlocked(List.of(Blocker.MISSING_BASIC_METADATA),
        new Facts().missingBasicMetadata(true).validMetadata(false));
    assertBlocked(List.of(Blocker.INVALID_METADATA), new Facts().validMetadata(false));
  }

  @Test
  public void organisationIsNeededForDwcaOnly() {
    assertBlocked(List.of(Blocker.NO_ORGANISATION), new Facts().hasOrganisation(false));
    assertPublishable(Confirmation.PUBLISH, new Facts().dataPackage(true).hasOrganisation(false));
  }

  @Test
  public void dataPackageMappings() {
    // no mappings at all: the required fields aren't listed on top
    assertBlocked(List.of(Blocker.NO_MAPPINGS),
        new Facts().dataPackage(true).dataPackageMappingsMissing(true).allRequiredFieldsMapped(false));
    assertBlocked(List.of(Blocker.REQUIRED_FIELDS_NOT_MAPPED, Blocker.MISSING_TABLES),
        new Facts().dataPackage(true).allRequiredFieldsMapped(false).mappingsWithMissingTable(true));
  }

  @Test
  public void registeredResourceNeedsGbifLicense() {
    assertBlocked(List.of(Blocker.NO_GBIF_LICENSE), new Facts().published(true)
        .status(PublicationStatus.REGISTERED).registered(true).gbifSupportedLicense(false));
    // not registered: any license
    assertPublishable(Confirmation.MAJOR_VERSION_WITHOUT_DOI, new Facts().gbifSupportedLicense(false));
  }

  @Test
  public void reasonsAreListedTogetherInOrder() {
    assertBlocked(List.of(Blocker.INVALID_METADATA, Blocker.NO_ORGANISATION, Blocker.NO_GBIF_LICENSE),
        new Facts().validMetadata(false).hasOrganisation(false).published(true)
            .status(PublicationStatus.REGISTERED).registered(true).gbifSupportedLicense(false));
  }

  @Test
  public void reservedDoi() {
    Facts reserved = new Facts().identifierStatus(IdentifierStatus.PUBLIC_PENDING_PUBLICATION);
    // private: registered only once public, so the first version is still a major one without a DOI
    assertPublishable(Confirmation.MAJOR_VERSION_WITHOUT_DOI, reserved);
    assertPublishable(Confirmation.MINOR_VERSION, reserved.published(true));
    // public: publishing registers it
    assertPublishable(Confirmation.MAJOR_VERSION, new Facts()
        .identifierStatus(IdentifierStatus.PUBLIC_PENDING_PUBLICATION).status(PublicationStatus.PUBLIC));
    assertPublishable(Confirmation.MAJOR_VERSION, new Facts().published(true).registered(true)
        .identifierStatus(IdentifierStatus.PUBLIC_PENDING_PUBLICATION).status(PublicationStatus.REGISTERED));
  }

  @Test
  public void registeredDoiOrGbifRegistrationIsMinor() {
    assertPublishable(Confirmation.MINOR_VERSION, new Facts().published(true).alreadyAssignedDoi(true)
        .identifierStatus(IdentifierStatus.PUBLIC).status(PublicationStatus.PUBLIC));
    assertPublishable(Confirmation.MINOR_VERSION, new Facts().published(true).registered(true)
        .status(PublicationStatus.REGISTERED));
  }

  @Test
  public void registrationRights() {
    Facts registered = new Facts().published(true).registered(true).status(PublicationStatus.REGISTERED)
        .userHasRegistrationRights(false);
    // the resource's own managers may publish it
    assertPublishable(Confirmation.MINOR_VERSION, registered);
    assertBlocked(List.of(Blocker.NO_REGISTRATION_RIGHTS), registered.userManagesResource(false));
    // nothing to update elsewhere: no rights needed
    assertPublishable(Confirmation.MINOR_VERSION, new Facts().published(true)
        .userHasRegistrationRights(false).userManagesResource(false));
  }

  @Test
  public void registeredDoiNeedsDoiAccount() {
    assertBlocked(List.of(Blocker.NO_DOI_ACCOUNT), new Facts().published(true).alreadyAssignedDoi(true)
        .identifierStatus(IdentifierStatus.PUBLIC).status(PublicationStatus.PUBLIC).doiAccountActivated(false));
    // only reserved, never registered: the account is checked when it gets registered
    assertPublishable(Confirmation.MAJOR_VERSION_WITHOUT_DOI, new Facts()
        .identifierStatus(IdentifierStatus.PUBLIC_PENDING_PUBLICATION).doiAccountActivated(false));
  }

  /**
   * A pending visibility change is applied by the next publication: a private resource being made public with a
   * reserved DOI registers it, so the DOI question is asked (#3392).
   */
  @Test
  public void pendingVisibilityDecidesTheDoiQuestion() {
    Resource resource = new Resource();
    resource.setOrganisation(new Organisation());
    resource.setStatus(PublicationStatus.PRIVATE);
    resource.setIdentifierStatus(IdentifierStatus.PUBLIC_PENDING_PUBLICATION);
    assertPublishable(Confirmation.MAJOR_VERSION_WITHOUT_DOI, PublishingCheck.factsOf(resource, null, true));

    resource.setPendingStatus(PublicationStatus.PUBLIC);
    assertPublishable(Confirmation.MAJOR_VERSION, PublishingCheck.factsOf(resource, null, true));
  }

  @Test
  public void unsupportedDoiStateIsNotPublished() {
    // a new DOI reserved for a private resource that already had one
    assertBlocked(List.of(Blocker.UNSUPPORTED_DOI_STATE), new Facts().published(true).alreadyAssignedDoi(true)
        .identifierStatus(IdentifierStatus.PUBLIC_PENDING_PUBLICATION).status(PublicationStatus.PRIVATE));
  }

  @Test
  public void occurrencesWithoutIdsAreNotPublished() {
    assertBlocked(List.of(Blocker.NO_OCCURRENCE_IDS), new Facts().occurrencesWithoutIds(true));
    // only a rule for DwC-A
    assertPublishable(Confirmation.PUBLISH, new Facts().dataPackage(true).occurrencesWithoutIds(true));
  }

  @Test
  public void occurrencesNeedAnIdOrAllCatalogueCodes() {
    // an ID column
    assertFalse(PublishingCheck.hasOccurrencesWithoutIds(resource(Constants.DWC_ROWTYPE_OCCURRENCE, 0)));
    // no ID, and none or only some of the catalogue codes
    assertTrue(PublishingCheck.hasOccurrencesWithoutIds(resource(Constants.DWC_ROWTYPE_OCCURRENCE, null)));
    assertTrue(PublishingCheck.hasOccurrencesWithoutIds(resource(Constants.DWC_ROWTYPE_OCCURRENCE,
        ExtensionMapping.NO_ID, DwcTerm.institutionCode, DwcTerm.catalogNumber)));
    // no ID, all three codes: catalogNumber from a column, the others constant values
    assertFalse(PublishingCheck.hasOccurrencesWithoutIds(resource(Constants.DWC_ROWTYPE_OCCURRENCE, null,
        DwcTerm.catalogNumber, DwcTerm.institutionCode, DwcTerm.collectionCode)));
    // a constant catalogNumber gives every record the same three codes
    assertTrue(PublishingCheck.hasOccurrencesWithoutIds(resource(Constants.DWC_ROWTYPE_OCCURRENCE, null,
        DwcTerm.institutionCode, DwcTerm.collectionCode, DwcTerm.catalogNumber)));
    // one core mapping without ID and codes is enough
    Resource two = resource(Constants.DWC_ROWTYPE_OCCURRENCE, 0);
    two.getMappings().add(resource(Constants.DWC_ROWTYPE_OCCURRENCE, null).getMappings().get(0));
    assertTrue(PublishingCheck.hasOccurrencesWithoutIds(two));
    // other cores keep their warning only
    assertFalse(PublishingCheck.hasOccurrencesWithoutIds(resource(Constants.DWC_ROWTYPE_EVENT, null)));
  }

  /**
   * A resource with one core mapping, with the given ID column and the terms mapped: the first to a column, the others
   * to constant values.
   */
  private static Resource resource(String rowType, Integer idColumn, Term... mapped) {
    Extension extension = new Extension();
    extension.setRowType(rowType);
    ExtensionMapping mapping = new ExtensionMapping();
    mapping.setExtension(extension);
    mapping.setIdColumn(idColumn);
    for (int i = 0; i < mapped.length; i++) {
      PropertyMapping pm = new PropertyMapping();
      pm.setTerm(mapped[i]);
      if (i == 0) {
        pm.setIndex(1);
      } else {
        pm.setDefaultValue("value");
      }
      mapping.getFields().add(pm);
    }
    Resource resource = new Resource();
    resource.setMappings(new ArrayList<>(List.of(mapping)));
    return resource;
  }
}
