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

import lombok.Getter;
import lombok.Setter;
import lombok.experimental.Accessors;
import org.gbif.dwc.terms.DwcTerm;
import org.gbif.ipt.config.Constants;
import org.gbif.ipt.model.DataPackageMapping;
import org.gbif.ipt.model.ExtensionMapping;
import org.gbif.ipt.model.PropertyMapping;
import org.gbif.ipt.model.Resource;
import org.gbif.ipt.model.User;
import org.gbif.ipt.model.voc.IdentifierStatus;
import org.gbif.ipt.model.voc.PublicationStatus;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.annotation.Nullable;

import org.apache.commons.lang3.StringUtils;

/**
 * Whether the next version of a resource can be published, and if so which confirmation the publish button asks for.
 * The one place for these rules: the overview's banner, its "Needs attention" list and its publish button all read
 * them, and publish.do, bulk publishing and auto-publishing refuse to publish for the same reasons.
 * </br>
 * It only applies the rules to {@link Facts}, and looks nothing up. The overview gathers the facts in its prepare();
 * {@link PublishingCheckService} gathers them for bulk and auto-publishing.
 */
public final class PublishingCheck {

  /**
   * Why the next version can't be published: the sentence for the banner, the short line for "Needs attention", and
   * where to fix it. A {@code {r}} in the link is the resource's shortname.
   */
  @Getter
  public enum Blocker {
    MISSING_BASIC_METADATA("manage.overview.published.missing.metadata", "manage.overview.attention.basicMetadata",
        "metadata-basic.do?r={r}", "submenu.basic", ""),
    INVALID_METADATA("manage.overview.published.metadata.invalid", "manage.overview.attention.invalidMetadata",
        "#", "manage.overview.metadata.modal.validation.report", "show-metadata-validation-result"),
    NO_ORGANISATION("manage.overview.published.missing.organisation", "manage.overview.attention.noOrganisation",
        "publication-settings.do?r={r}", "manage.overview.publication.settings", ""),
    NO_MAPPINGS("manage.overview.published.missing.mappings", "manage.overview.attention.noMappings",
        "#anchor-data", "manage.overview.go.mappings", ""),
    REQUIRED_FIELDS_NOT_MAPPED("manage.overview.published.missing.requiredFields",
        "manage.overview.attention.requiredFields", "#anchor-data", "manage.overview.go.mappings", ""),
    MISSING_TABLES("manage.overview.published.missing.tables", "manage.overview.attention.missingTables",
        "#anchor-data", "manage.overview.go.mappings", ""),
    /** GBIF can't tell the occurrences apart: no occurrenceID, and not all catalogue codes mapped (#3109). */
    NO_OCCURRENCE_IDS("manage.overview.published.missing.occurrenceIds", "manage.overview.attention.occurrenceIds",
        "#anchor-data", "manage.overview.go.mappings", ""),
    NO_GBIF_LICENSE("manage.overview.prevented.resource.publishing.noGBIFLicense",
        "manage.overview.attention.noGbifLicense", "metadata-basic.do?r={r}", "submenu.basic", ""),
    NO_REGISTRATION_RIGHTS("manage.resource.status.publication.forbidden", "manage.overview.attention.noRights",
        "", "", ""),
    NO_DOI_ACCOUNT("manage.resource.status.publication.forbidden.account.missing",
        "manage.overview.attention.noDoiAccount", "", "", ""),
    /** The DOI and visibility are in a combination publishing has no rule for: nothing is published, to be safe. */
    UNSUPPORTED_DOI_STATE("manage.overview.published.unsupportedDoiState",
        "manage.overview.attention.unsupportedDoiState", "", "", "");

    private final String textKey;
    private final String shortKey;
    private final String link;
    private final String linkKey;
    private final String linkClass;

    Blocker(String textKey, String shortKey, String link, String linkKey, String linkClass) {
      this.textKey = textKey;
      this.shortKey = shortKey;
      this.link = link;
      this.linkKey = linkKey;
      this.linkClass = linkClass;
    }
  }

  /**
   * The question the publish button asks (jConfirmAction, by CSS class): what the next version is, for DwC-A
   * resources depending on their DOI.
   */
  @Getter
  public enum Confirmation {
    PUBLISH("confirmPublish"),
    MINOR_VERSION("confirmPublishMinorVersion"),
    MAJOR_VERSION("confirmPublishMajorVersion"),
    MAJOR_VERSION_WITHOUT_DOI("confirmPublishMajorVersionWithoutDOI");

    private final String cssClass;

    Confirmation(String cssClass) {
      this.cssClass = cssClass;
    }

  }

  /**
   * What the rules look at. The defaults are a DwC-A resource that has never been published, with valid metadata and
   * an organisation, and no DOI: it can be published.
   */
  @Setter
  @Accessors(fluent = true, chain = true)
  public static final class Facts {
    boolean deleted;
    boolean dataPackage;
    boolean published;
    PublicationStatus status = PublicationStatus.PRIVATE;
    IdentifierStatus identifierStatus = IdentifierStatus.UNRESERVED;
    boolean alreadyAssignedDoi;
    boolean missingBasicMetadata;
    boolean validMetadata = true;
    boolean hasOrganisation = true;
    boolean dataPackageMappingsMissing;
    boolean allRequiredFieldsMapped = true;
    boolean mappingsWithMissingTable;
    boolean occurrencesWithoutIds;
    boolean registered;
    boolean gbifSupportedLicense = true;
    boolean userHasRegistrationRights = true;
    boolean userManagesResource = true;
    boolean doiAccountActivated = true;
  }

  /**
   * What the rules look at about the resource itself. The metadata checks ({@link Facts#missingBasicMetadata},
   * {@link Facts#validMetadata}) and the required fields check ({@link Facts#allRequiredFieldsMapped}) are left to the
   * caller: the overview shows their details, bulk and auto-publishing only need the outcome
   * ({@link PublishingCheckService}).
   *
   * @param user who publishes; null for auto-publishing, which has no user, so the registration rights rule doesn't
   *             apply
   */
  public static Facts factsOf(Resource resource, @Nullable User user, boolean doiAccountActivated) {
    IdentifierStatus identifierStatus = resource.getIdentifierStatus();
    boolean dataPackage = resource.isDataPackage();
    List<DataPackageMapping> mappings = resource.getDataPackageMappings() != null
        ? resource.getDataPackageMappings()
        : Collections.emptyList();
    return new Facts()
        .deleted(resource.getStatus() == PublicationStatus.DELETED)
        .dataPackage(dataPackage)
        .published(resource.getLastPublished() != null)
        // the visibility the next version is published with: a pending change is applied by that publication (#3392)
        .status(resource.getPendingStatus() != null ? resource.getPendingStatus() : resource.getStatus())
        .identifierStatus(identifierStatus != null ? identifierStatus : IdentifierStatus.UNRESERVED)
        .alreadyAssignedDoi(resource.isAlreadyAssignedDoi())
        .hasOrganisation(resource.getOrganisation() != null)
        .dataPackageMappingsMissing(dataPackage && mappings.isEmpty())
        .mappingsWithMissingTable(dataPackage && mappings.stream().anyMatch(DataPackageMapping::isTableSchemaMissing))
        .occurrencesWithoutIds(!dataPackage && hasOccurrencesWithoutIds(resource))
        .registered(resource.isRegistered())
        .gbifSupportedLicense(resource.isAssignedGBIFSupportedLicense())
        .userHasRegistrationRights(user == null || user.hasRegistrationRights())
        .userManagesResource(user == null || resource.isManagedBy(user))
        .doiAccountActivated(doiAccountActivated);
  }

  /** What GBIF tells occurrences apart by when they have no occurrenceID. */
  private static final List<DwcTerm> CATALOGUE_CODE_TERMS =
      List.of(DwcTerm.institutionCode, DwcTerm.collectionCode, DwcTerm.catalogNumber);

  /**
   * True if an Occurrence core mapping has no record ID and doesn't map all of institutionCode, collectionCode and
   * catalogNumber: GBIF couldn't tell its records apart, and publishing would fail validating them. The codes may be
   * constant values, but catalogNumber must come from a column: as a constant, every record gets the same three.
   */
  static boolean hasOccurrencesWithoutIds(Resource resource) {
    if (!Constants.DWC_ROWTYPE_OCCURRENCE.equalsIgnoreCase(resource.getCoreRowType())) {
      return false;
    }
    return resource.getCoreMappings().stream()
        .anyMatch(m -> !hasRecordIds(m) && !hasCatalogueCodes(m));
  }

  private static boolean hasCatalogueCodes(ExtensionMapping mapping) {
    return CATALOGUE_CODE_TERMS.stream().allMatch(t -> isMapped(mapping, t))
        && isMappedToColumn(mapping, DwcTerm.catalogNumber);
  }

  /** A column, line numbers or UUIDs; null and {@link ExtensionMapping#NO_ID} are no ID. */
  private static boolean hasRecordIds(ExtensionMapping mapping) {
    Integer id = mapping.getIdColumn();
    return id != null && !id.equals(ExtensionMapping.NO_ID);
  }

  /** Mapped to a column, or a constant value. */
  private static boolean isMapped(ExtensionMapping mapping, DwcTerm term) {
    PropertyMapping pm = mapping.getField(term.qualifiedName());
    return isMappedToColumn(mapping, term) || (pm != null && StringUtils.isNotBlank(pm.getDefaultValue()));
  }

  private static boolean isMappedToColumn(ExtensionMapping mapping, DwcTerm term) {
    PropertyMapping pm = mapping.getField(term.qualifiedName());
    return pm != null && pm.getIndex() != null && pm.getIndex() >= 0;
  }

  private final boolean deleted;
  private final List<Blocker> blockers;
  private final Confirmation confirmation;

  public PublishingCheck(Facts f) {
    this.deleted = f.deleted;
    if (f.deleted) {
      // undeleting comes first; the overview says so instead of listing reasons
      this.blockers = Collections.emptyList();
      this.confirmation = null;
      return;
    }
    List<Blocker> found = new ArrayList<>();
    if (f.missingBasicMetadata) {
      found.add(Blocker.MISSING_BASIC_METADATA);
    } else if (!f.validMetadata) {
      found.add(Blocker.INVALID_METADATA);
    }
    if (!f.dataPackage && !f.hasOrganisation) {
      found.add(Blocker.NO_ORGANISATION);
    }
    if (f.dataPackage && f.dataPackageMappingsMissing) {
      found.add(Blocker.NO_MAPPINGS);
    }
    if (f.dataPackage && !f.dataPackageMappingsMissing && !f.allRequiredFieldsMapped) {
      found.add(Blocker.REQUIRED_FIELDS_NOT_MAPPED);
    }
    if (f.dataPackage && f.mappingsWithMissingTable) {
      found.add(Blocker.MISSING_TABLES);
    }
    if (!f.dataPackage && f.occurrencesWithoutIds) {
      found.add(Blocker.NO_OCCURRENCE_IDS);
    }
    if (f.registered && !f.gbifSupportedLicense) {
      found.add(Blocker.NO_GBIF_LICENSE);
    }
    // a reserved or registered DOI, or a registration with GBIF: publishing updates them
    boolean doiPending = f.identifierStatus == IdentifierStatus.PUBLIC_PENDING_PUBLICATION;
    boolean doiPublic = f.identifierStatus == IdentifierStatus.PUBLIC && f.alreadyAssignedDoi;
    boolean updatesRegistrations = doiPending || doiPublic || f.status == PublicationStatus.REGISTERED;
    if (updatesRegistrations && !f.userHasRegistrationRights && !f.userManagesResource) {
      found.add(Blocker.NO_REGISTRATION_RIGHTS);
    } else if (updatesRegistrations && f.alreadyAssignedDoi && (doiPending || doiPublic) && !f.doiAccountActivated) {
      found.add(Blocker.NO_DOI_ACCOUNT);
    }

    Confirmation next = found.isEmpty() ? confirmationFor(f, doiPending, doiPublic) : null;
    if (found.isEmpty() && next == null) {
      found.add(Blocker.UNSUPPORTED_DOI_STATE);
    }
    this.blockers = Collections.unmodifiableList(found);
    this.confirmation = next;
  }

  /**
   * The next version: a new major version the first time, and when a reserved DOI gets registered; a new minor version
   * otherwise. Data packages always ask the same question. Null when no rule covers the DOI and visibility.
   */
  @Nullable
  private static Confirmation confirmationFor(Facts f, boolean doiPending, boolean doiPublic) {
    Confirmation dwca;
    if (f.published && f.identifierStatus == IdentifierStatus.UNRESERVED && f.status != PublicationStatus.REGISTERED) {
      dwca = Confirmation.MINOR_VERSION;
    } else if (doiPending) {
      if (!f.alreadyAssignedDoi && f.status == PublicationStatus.PRIVATE) {
        // a reserved DOI on a private resource is registered only once the resource is public
        dwca = f.published ? Confirmation.MINOR_VERSION : Confirmation.MAJOR_VERSION_WITHOUT_DOI;
      } else if (f.status == PublicationStatus.PUBLIC || f.status == PublicationStatus.REGISTERED) {
        dwca = Confirmation.MAJOR_VERSION;
      } else {
        dwca = null;
      }
    } else if (doiPublic || f.status == PublicationStatus.REGISTERED) {
      dwca = Confirmation.MINOR_VERSION;
    } else if (!f.published && f.identifierStatus == IdentifierStatus.UNRESERVED) {
      dwca = Confirmation.MAJOR_VERSION_WITHOUT_DOI;
    } else {
      dwca = null;
    }
    if (dwca == null) {
      return null;
    }
    return f.dataPackage ? Confirmation.PUBLISH : dwca;
  }

  /** Why the next version can't be published, in the order the overview lists them; empty when it can be. */
  public List<Blocker> getBlockers() {
    return blockers;
  }

  /** The question the publish button asks; null when the next version can't be published. */
  @Nullable
  public Confirmation getConfirmation() {
    return confirmation;
  }

  public boolean isCanPublish() {
    return !deleted && confirmation != null;
  }
}
