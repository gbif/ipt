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

import org.gbif.api.model.common.DOI;
import org.gbif.api.model.common.DoiData;
import org.gbif.api.model.common.DoiStatus;
import org.gbif.api.vocabulary.DatasetType;
import org.gbif.doi.metadata.datacite.DataCiteMetadata;
import org.gbif.doi.service.DoiException;
import org.gbif.doi.service.DoiExistsException;
import org.gbif.doi.service.InvalidMetadataException;
import org.gbif.dwc.Archive;
import org.gbif.dwc.ArchiveFile;
import org.gbif.dwc.terms.Term;
import org.gbif.dwc.terms.TermFactory;
import org.gbif.ipt.config.AppConfig;
import org.gbif.ipt.config.Constants;
import org.gbif.ipt.config.SupportedDataPackageType;
import org.gbif.ipt.model.DataPackageField;
import org.gbif.ipt.model.DataPackageMapping;
import org.gbif.ipt.model.DataPackageSchema;
import org.gbif.ipt.model.Extension;
import org.gbif.ipt.model.ExtensionMapping;
import org.gbif.ipt.model.KeyNamePair;
import org.gbif.ipt.model.Organisation;
import org.gbif.ipt.model.Resource;
import org.gbif.ipt.model.Source;
import org.gbif.ipt.model.User;
import org.gbif.ipt.model.User.Role;
import org.gbif.ipt.model.VersionHistory;
import org.gbif.ipt.model.datapackage.metadata.DataPackageMetadata;
import org.gbif.ipt.model.datapackage.metadata.FrictionlessLicense;
import org.gbif.ipt.model.datapackage.metadata.camtrap.CamtrapLicense;
import org.gbif.ipt.model.datapackage.metadata.camtrap.CamtrapMetadata;
import org.gbif.ipt.model.datapackage.metadata.col.ColMetadata;
import org.gbif.ipt.model.voc.IdentifierStatus;
import org.gbif.ipt.model.voc.MetadataSection;
import org.gbif.ipt.model.voc.PublicationStatus;
import org.gbif.ipt.service.DeletionNotAllowedException;
import org.gbif.ipt.service.ImportException;
import org.gbif.ipt.service.InvalidConfigException;
import org.gbif.ipt.service.PublicationException;
import org.gbif.ipt.service.RegistryException;
import org.gbif.ipt.service.UndeletNotAllowedException;
import org.gbif.ipt.service.admin.DataPackageSchemaManager;
import org.gbif.ipt.service.admin.ExtensionManager;
import org.gbif.ipt.service.admin.RegistrationManager;
import org.gbif.ipt.service.admin.UserAccountManager;
import org.gbif.ipt.service.admin.VocabulariesManager;
import org.gbif.ipt.service.manage.MetadataReader;
import org.gbif.ipt.service.manage.PublishingCheck;
import org.gbif.ipt.service.manage.ResourceManager;
import org.gbif.ipt.service.manage.ResourcePublicationManager;
import org.gbif.ipt.service.manage.SourceManager;
import org.gbif.ipt.service.registry.RegistryManager;
import org.gbif.ipt.struts2.SimpleTextProvider;
import org.gbif.ipt.task.DataPackageRowsPreview;
import org.gbif.ipt.task.GenerateDataPackageFactory;
import org.gbif.ipt.task.GenerateDwca;
import org.gbif.ipt.task.GenerateDwcaFactory;
import org.gbif.ipt.task.ReportHandler;
import org.gbif.ipt.task.StatusReport;
import org.gbif.ipt.task.TaskMessage;
import org.gbif.ipt.utils.ActionLogger;
import org.gbif.ipt.utils.DOIUtils;
import org.gbif.ipt.utils.DataCiteMetadataBuilder;
import org.gbif.ipt.utils.IptFileUtils;
import org.gbif.ipt.utils.MapUtils;
import org.gbif.ipt.utils.MetadataUtils;
import org.gbif.ipt.utils.ResourceUtils;
import org.gbif.ipt.validation.ActionValidationResult;
import org.gbif.ipt.validation.DataPackageMetadataValidator;
import org.gbif.ipt.validation.EmlValidator;
import org.gbif.ipt.i18n.I18n;
import org.gbif.ipt.validation.SectionErrorCollector;
import org.gbif.ipt.i18n.StrutsI18n;
import org.gbif.ipt.struts2.RequirePost;
import org.gbif.metadata.eml.InvalidEmlException;
import org.gbif.metadata.eml.ipt.EmlFactory;
import org.gbif.metadata.eml.ipt.model.Citation;
import org.gbif.metadata.eml.ipt.model.Eml;
import org.gbif.metadata.eml.ipt.model.MaintenanceUpdateFrequency;
import org.gbif.utils.file.csv.CSVReader;
import org.gbif.utils.file.csv.CSVReaderFactory;

import jakarta.inject.Inject;
import jakarta.validation.constraints.NotNull;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Serial;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;
import javax.annotation.Nullable;
import javax.xml.parsers.ParserConfigurationException;

import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.time.DateFormatUtils;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.struts2.action.UploadedFilesAware;
import org.apache.struts2.dispatcher.multipart.UploadedFile;
import org.apache.struts2.interceptor.parameter.StrutsParameter;
import org.xml.sax.SAXException;

import lombok.Getter;
import lombok.Setter;

import static org.gbif.ipt.config.Constants.CAMTRAP_DP;
import static org.gbif.ipt.config.Constants.COL_DP;
import static org.gbif.ipt.config.Constants.GBIF_SUPPORTED_LICENSES_CODES;
import static org.gbif.ipt.service.UndeletNotAllowedException.Reason.DOI_NOT_DELETED;
import static org.gbif.ipt.service.UndeletNotAllowedException.Reason.DOI_PREFIX_NOT_MATCHING;
import static org.gbif.ipt.service.UndeletNotAllowedException.Reason.ORGANISATION_NOT_ASSOCIATED_TO_IPT;
import static org.gbif.ipt.task.GenerateDwca.CHARACTER_ENCODING;

public class OverviewAction extends ManagerBaseAction implements ReportHandler, UploadedFilesAware {

  @Serial
  private static final long serialVersionUID = -8224519285804551170L;

  private static final Logger LOG = LogManager.getLogger(OverviewAction.class);

  private static final DateFormat DATE_FORMAT = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm");
  private static final DateFormat DATE_FORMAT_UI = new SimpleDateFormat("d MMMM yyyy HH:mm");
  private static final String PUBLISHING = "publishing";
  private static final TermFactory TERM_FACTORY = TermFactory.instance();

  @Getter
  private List<User> potentialManagers;
  @Getter
  private List<Extension> potentialCores;
  @Getter
  private List<Extension> potentialExtensions;
  @Getter
  private List<Organisation> organisations;
  private final Organisation doiAccount;
  private final EmlValidator emlValidator;
  private final DataPackageMetadataValidator dataPackageMetadataValidator;
  @Getter
  private boolean missingBasicMetadata;
  @Getter
  private boolean validMetadata;
  @Getter
  private SectionErrorCollector errorCollector;
  // ColDP metadata errors, one message each
  @Getter
  private List<String> colMetadataErrors = Collections.emptyList();
  private boolean missingRegistrationMetadata;

  // true if resource is missing valid publishing organisation, false otherwise.
  @Getter
  private boolean missingValidPublishingOrganisation;
  // true if metadata has been modified since last publication, false otherwise
  @Getter
  private boolean metadataModifiedSinceLastPublication;
  // true if source mappings has been modified since last publication, false otherwise.
  @Getter
  private boolean mappingsModifiedSinceLastPublication;
  // true if sources have been modified since last publication, false otherwise.
  @Getter
  private boolean sourcesModifiedSinceLastPublication;
  @Getter
  private Map<String, String> autoPublishFrequencies;
  @Getter
  private StatusReport report;
  private List<UploadedFile> uploadedFiles = new ArrayList<>();
  @Setter
  private File datapackageMetadataFile;
  @Getter
  private String datapackageMetadataRaw;
  private boolean unpublish = false;
  // GBIF dataset type selected when registering a DwC-DP resource
  private String dwcDpDatasetType;
  // key of the GBIF dataset the registration dialog said would be replaced; null if it said a new one is created
  private UUID replaceDatasetKey;
  private boolean reserveDoi = false;
  private boolean deleteDoi = false;
  private boolean undelete = false;
  private boolean publish = false;
  @Getter
  private boolean validateEml = false;
  @Getter
  private boolean outdatedExtensions = false;
  @Getter
  private boolean validateDatapackageMetadata = false;
  private String summary;
  @Getter
  private String makePublicDateTime;
  @Getter
  private long usableSpace;
  @Getter
  private String freeDiscSpaceReadable;
  @Getter
  private boolean allRequiredFieldsMappedDataPackage;
  @Getter
  private Map<String, List<DataPackageField>> missingRequiredFieldsDataPackage;
  @Getter
  private String installedSchemaVersion;
  // labels of the mappings to tables not in the installed schema, preventing publication
  @Getter
  private final List<String> dataPackageMappingsWithMissingTable = new ArrayList<>();
  // worked out on first use, see getPublishingCheck()
  private PublishingCheck publishingCheck;
  // names of the mapped fields not in the installed schema by mapping label, published without them
  @Getter
  private final Map<String, List<String>> dataPackageUnresolvedFields = new LinkedHashMap<>();

  // preview
  private final GenerateDwcaFactory dwcaFactory;
  private final GenerateDataPackageFactory dataPackageFactory;
  @Getter
  private List<String> columns;
  @Getter
  private List<String[]> peek;
  @Getter
  private Integer mid;
  private static final int PEEK_ROWS = 100;

  private final VocabulariesManager vocabManager;
  private final RegistryManager registryManager;
  private final UserAccountManager userManager;
  private final ExtensionManager extensionManager;
  private final DataPackageSchemaManager schemaManager;
  private final ResourcePublicationManager resourcePublicationManager;
  private final MetadataReader metadataReader;

  @Inject
  public OverviewAction(
      SimpleTextProvider textProvider,
      AppConfig cfg,
      RegistrationManager registrationManager,
      ResourceManager resourceManager,
      UserAccountManager userAccountManager,
      ExtensionManager extensionManager,
      GenerateDwcaFactory dwcaFactory,
      GenerateDataPackageFactory dataPackageFactory,
      VocabulariesManager vocabManager,
      RegistryManager registryManager,
      DataPackageSchemaManager schemaManager,
      ResourcePublicationManager resourcePublicationManager,
      MetadataReader metadataReader) {
    super(textProvider, cfg, registrationManager, resourceManager);
    this.userManager = userAccountManager;
    this.extensionManager = extensionManager;
    this.emlValidator = new EmlValidator(cfg, registrationManager, textProvider);
    this.dataPackageMetadataValidator = new DataPackageMetadataValidator();
    this.dwcaFactory = dwcaFactory;
    this.dataPackageFactory = dataPackageFactory;
    this.doiAccount = registrationManager.findPrimaryDoiAgencyAccount();
    this.vocabManager = vocabManager;
    this.registryManager = registryManager;
    this.schemaManager = schemaManager;
    this.resourcePublicationManager = resourcePublicationManager;
    this.metadataReader = metadataReader;
  }

  // set by Guice; not in the constructor, so the tests constructing this action stay as they are
  private SourceManager sourceManager;

  @Inject
  public void setSourceManager(SourceManager sourceManager) {
    this.sourceManager = sourceManager;
  }

  // mapping label, e.g. "messy \u2192 event", to the number of failed checks in its result rows; computed once
  private Map<String, Integer> dataPackageResultProblems;

  /**
   * The data package mappings whose result rows (the first rows of their source, as on the mapping page) fail a check
   * that stops publishing: rows with the same key but different values, broken links... Only a sample, so an empty
   * map doesn't mean publishing works.
   * <p>
   * The overview is opened often, so it reads sources sparingly: a mapping's last check is reused until the resource's
   * sources or mappings change, and only file and Excel sources are read here. A database or URL source is read when
   * its mapping page shows the Result, which remembers the count for the overview.
   *
   * @return mapping label to the number of failed checks, in mapping order
   */
  public Map<String, Integer> getDataPackageResultProblems() {
    if (dataPackageResultProblems == null) {
      dataPackageResultProblems = new LinkedHashMap<>();
      if (resource != null && resource.getDataPackageMappings() != null && sourceManager != null) {
        Date changed = latest(resource.getSourcesModified(), resource.getMappingsModified());
        for (DataPackageMapping m : resource.getDataPackageMappings()) {
          if (m.getSource() == null || !m.getSource().isReadable() || m.getDataPackageTableSchemaName() == null
              || m.getTableSchema() == null) {
            continue;
          }
          Integer n = m.getResultProblems(changed);
          if (n == null && (m.getSource().isFileSource() || m.getSource().isExcelSource())) {
            try {
              n = new DataPackageRowsPreview(m, resource.getDataPackageMappings(), sourceManager, 50, 0).getProblemCount();
              m.rememberResultProblems(n);
            } catch (Exception e) {
              LOG.debug("Couldn't check the result rows of a mapping of source {}: {}", m.getSource().getName(), e.getMessage());
            }
          }
          if (n != null && n > 0) {
            dataPackageResultProblems.merge(m.getSource().getName() + " \u2192 " + m.getDataPackageTableSchemaName().getName(), n, Integer::sum);
          }
        }
      }
    }
    return dataPackageResultProblems;
  }

  private static Date latest(Date a, Date b) {
    return a == null ? b : b == null || a.after(b) ? a : b;
  }

  /**
   * Triggered by add network button on manage resource page.
   */
  @RequirePost
  public String addNetwork() throws Exception {
    if (resource == null) {
      return NOT_FOUND;
    }

    try {
      registryManager.addResourceToNetwork(resource, id);
      saveResource();
      addActionMessage(getAlertText("manage.overview.networks.add.success", networkName(id)));
    } catch (IllegalArgumentException | RegistryException e) {
      LOG.error("Failed to add resource {} to network {}", resource.getShortname(), id, e);
      addActionError(getText("manage.overview.networks.add.failed"));
    }
    return execute();
  }

  /**
   * Triggered by add manager button on manage resource page.
   */
  @RequirePost
  public String addManager() throws Exception {
    if (resource == null) {
      return NOT_FOUND;
    }
    User u = userManager.get(id);
    if (u != null && !potentialManagers.contains(u)) {
      addActionError(getAlertText("manage.overview.manager.not.available", id));
    } else if (u != null) {
      resource.addManager(u);
      addActionMessage(getAlertText("manage.overview.user.added", u.getName()));
      saveResource();
      potentialManagers.remove(u);
    }
    return execute();
  }

  /**
   * Cancel resource publication. Publication is all or nothing. If incomplete, the version number of the resource
   * must be rolled back. POST only: a link on another site must not be able to cancel a publication.
   *
   * @return Struts2 result string
   */
  @Override
  @RequirePost
  public String cancel() throws Exception {
    if (resource == null) {
      return NOT_FOUND;
    }
    boolean cancelled = resourcePublicationManager.cancelPublishing(resource.getShortname());
    if (cancelled) {
      // final logging
      BigDecimal version = resource.getMetadataVersion();
      String msg = getAlertText("publishing.cancelled", version.toPlainString(), resource.getShortname());
      LOG.warn(msg);
      addActionMessage(msg);

      // restore the previous version of the resource
      resourcePublicationManager.restoreVersion(resource, version, this);

      // update next publication date if auto-publication is enabled
      resourcePublicationManager.updatePublicationMode(resource);
      return SUCCESS;
    }
    addActionError(getText("manage.overview.failed.stop.publishing"));
    return ERROR;
  }

  /**
   * Deletes a resource from the IPT only.
   */
  @RequirePost
  public String deleteFromIpt() {
    if (resource == null) {
      return NOT_FOUND;
    }
    if (delete) {
      if (resource.getStatus().equals(PublicationStatus.DELETED)) {
        addActionWarning(getAlertText("manage.overview.resource.invalid.operation", resource.getShortname(),
            resource.getStatus().toString()));
        return INPUT;
      }
      try {
        resourceManager.deleteResourceFromIpt(resource);
        addActionMessage(getAlertText("manage.overview.resource.deleteFromIpt.successful", resource.getShortname()));
        return HOME;
      } catch (IOException e) {
        String msg = getText("manage.resource.delete.failed");
        LOG.error(msg, e);
        addActionError(msg);
        addActionExceptionWarning(e);
      }
    } else {
      addActionWarning(getAlertText("manage.overview.resource.invalid.operation", resource.getShortname(),
          resource.getStatus().toString()));
    }
    return SUCCESS;
  }

  /**
   * Deletes a resource different ways depending on whether it was ever assigned a DOI or not.
   * </br>
   * If this resource was assigned a DOI, it makes the DOI unavailable meaning it still resolves, but to a page
   * explaining the resource has been removed. Furthermore, its archived published versions must be preserved in case
   * the resource is made available again in the future.
   * </br>
   * If this resource was not assigned a DOI, it's safe to just delete the resource and all its archived published
   * versions.
   * </br>
   * Regardless of whether the resource was assigned a DOI, it deletes the resource from GBIF if this resource was
   * registered with GBIF.
   * </br>
   */
  @Override
  @RequirePost
  public String delete() {
    if (resource == null) {
      return NOT_FOUND;
    }
    if (delete) {
      if (resource.getStatus().equals(PublicationStatus.DELETED)) {
        addActionWarning(getAlertText("manage.overview.resource.invalid.operation", resource.getShortname(),
            resource.getStatus().toString()));
        return INPUT;
      }
      try {
        DOI doi = resource.getDoi();
        if (doi != null) {
          // prevent deletion if it will trigger a DOI operation, but no DOI agency account has been activated yet
          if (registrationManager.getDoiService() == null) {
            String msg = getText("manage.overview.doi.operation.failed.noAccount");
            LOG.error(msg);
            addActionError(msg);
            return INPUT;
          }

          // de-register resource, but don't delete resource directory
          if (resource.isRegistered()) {
            resourceManager.delete(resource, false);
          }

          // next try to deactivate as many DOIs assigned to the resource as possible (and delete DOI if reserved)
          doDeactivateDOI(doi);
          resource.setIdentifierStatus(
              resource.getIdentifierStatus().equals(IdentifierStatus.PUBLIC_PENDING_PUBLICATION)
                  ? IdentifierStatus.UNRESERVED : IdentifierStatus.UNAVAILABLE);

          // delete previously assigned DOIs also
          Set<String> deleted = new HashSet<>();
          deleted.add(doi.toString());

          if (!resource.getVersionHistory().isEmpty()) {
            for (VersionHistory history : resource.getVersionHistory()) {
              DOI formerDoi = history.getDoi();
              if (formerDoi != null && !deleted.contains(formerDoi.toString())) {
                doDeactivateDOI(formerDoi);
                deleted.add(formerDoi.toString());
              }
            }
          }

          resource.setStatus(PublicationStatus.DELETED);
          resource.updateAlternateIdentifierForDOI();
          resource.updateCitationIdentifierForDOI(); // unset DOI as citation identifier
          saveResource();
          LOG.info("Resource {} is deleted by {}", resource.toString(), getCurrentUser().getEmail());
          addActionMessage(getAlertText("manage.overview.resource.deleted", resource.toString()));
        } else {
          // de-register resource, and delete resource directory
          boolean registered = resource.isRegistered();
          resourceManager.delete(resource, true);
          addActionMessage(getText(registered
              ? "manage.overview.resource.deleteFromIptAndGbif.successful"
              : "manage.overview.resource.deleteFromIpt.successful", new String[]{resource.getShortname()}));
        }
        return HOME;
      } catch (IOException | DeletionNotAllowedException e) {
        String msg = getText("manage.resource.delete.failed");
        LOG.error(msg, e);
        addActionError(msg);
        addActionExceptionWarning(e);
      }
    } else {
      addActionWarning(getAlertText("manage.overview.resource.invalid.operation", resource.getShortname(),
          resource.getStatus().toString()));
    }
    return SUCCESS;
  }

  /**
   * Resolve DOI, then depending on its state delete it (if reserved) or deactivate it (if registered).
   *
   * @param doi DOI to delete/deactivate
   * @throws org.gbif.ipt.service.DeletionNotAllowedException if deletion failed
   */
  private void doDeactivateDOI(DOI doi) throws DeletionNotAllowedException {
    Objects.requireNonNull(registrationManager.getDoiService());
    Objects.requireNonNull(doi);
    try {
      DoiData doiData = registrationManager.getDoiService().resolve(doi);
      if (doiData.getStatus() != null) {
        if (doiData.getStatus().equals(DoiStatus.RESERVED)) {
          LOG.info("Deleting reserved DOI: {}...", doi);
          registrationManager.getDoiService().delete(doi);
          String msg = getAlertText("manage.overview.publishing.doi.delete.success", doi.toString());
          LOG.info(msg);
          addActionMessage(msg);
        } else if (doiData.getStatus().equals(DoiStatus.REGISTERED)) {
          LOG.info("Deactivating registered DOI: {}...", doi);
          registrationManager.getDoiService().delete(doi);
          String msg = getAlertText("manage.overview.publishing.doi.deactivate.success", doi.toString());
          LOG.info(msg);
          addActionMessage(msg);
        } else {
          LOG.error("Not appropriate to delete DOI: {}. DOI status={}", doi, doiData.getStatus().toString());
        }
      } else {
        throw new DeletionNotAllowedException(
            DeletionNotAllowedException.Reason.DOI_REGISTRATION_AGENCY_ERROR,
            getText("manage.overview.publishing.doi.delete.failed.notResolved", new String[]{doi.toString()}));
      }
    } catch (DoiException e) {
      throw new DeletionNotAllowedException(
          DeletionNotAllowedException.Reason.DOI_REGISTRATION_AGENCY_ERROR,
          getText(
              "manage.overview.publishing.doi.delete.failed.exception",
              new String[]{doi.toString(), e.getMessage()}));
    }
  }

  /**
   * Undeletes a resource (only applicable to resources that were previously assigned a DOI).
   * </br>
   * Undeleting a resource makes the DOI available, resolving to the resource homepage of the last published version.
   * It also undeletes all previous DOIs assigned to the resource, resolving them to the appropriate versioned resource
   * homepages.
   * </br>
   * Undeleting a resource should also undelete the resource from GBIF if it was previously registered with GBIF,
   * however, at this time the GBIF registry api or GBIF registry legacy apis do not support the undelete operation and
   * thus require communication with the GBIF Helpdesk.   *
   */
  @RequirePost
  public String undelete() {
    if (resource == null) {
      return NOT_FOUND;
    }
    if (undelete) {
      if (!resource.getStatus().equals(PublicationStatus.DELETED)) {
        addActionWarning(getAlertText("manage.overview.resource.invalid.operation",
            resource.getShortname(), resource.getStatus().toString()));
        return INPUT;
      }
      // note: the DOI of the last published version is undeleted
      DOI doi = resource.getAssignedDoi();
      if (doi != null) {
        try {
          // prevent deletion if it will trigger a DOI operation, but no DOI agency account has been activated yet
          if (registrationManager.getDoiService() == null) {
            String msg = getText("manage.overview.doi.operation.failed.noAccount");
            LOG.error(msg);
            addActionError(msg);
            return INPUT;
          }

          Organisation organisation = resource.getOrganisation();
          if (organisation == null) {
            throw new InvalidConfigException(InvalidConfigException.TYPE.RESOURCE_CONFIG,
                "Resource being undeleted missing publishing organisation!");
          } else {
            Organisation retrieved = registrationManager.get(organisation.getKey());
            if (retrieved == null) {
              throw new UndeletNotAllowedException(
                  ORGANISATION_NOT_ASSOCIATED_TO_IPT,
                  getText(
                      "manage.overview.publishing.doi.undelete.failed.noOrganisation",
                      new String[]{organisation.getKey().toString()}));
            } else {
              Organisation doiAccountActivated = registrationManager.findPrimaryDoiAgencyAccount();
              if (doiAccountActivated != null && doiAccountActivated.getDoiPrefix() != null
                  && !doi.getDoiName().toLowerCase().startsWith(doiAccountActivated.getDoiPrefix().toLowerCase())) {
                throw new UndeletNotAllowedException(
                    DOI_PREFIX_NOT_MATCHING,
                    getText(
                        "manage.overview.publishing.doi.undelete.failed.badPrefix",
                        new String[]{doi.toString(), doiAccountActivated.getDoiPrefix()}));
              }
            }
          }

          // reconstruct version being undeleted
          String shortname = resource.getShortname();
          BigDecimal versionToUndelete = resource.getLastPublishedVersionsVersion();
          UUID key = resource.getKey();
          File versionToUndeleteEmlFile = cfg.getDataDir().resourceEmlFile(shortname, versionToUndelete);
          Resource reconstructed = ResourceUtils.reconstructVersion(versionToUndelete, shortname, resource.getCoreType(), resource.getDataPackageIdentifier(), doi, organisation,
              resource.findVersionHistory(versionToUndelete), versionToUndeleteEmlFile, key);
          URI target = cfg.getResourceUri(shortname);
          // perform undelete
          doUndeleteDOI(doi, reconstructed, target);
          // reassign DOI of last published version
          resource.setDoi(doi);
          resource.setIdentifierStatus(IdentifierStatus.PUBLIC);
          resource.updateCitationIdentifierForDOI();

          // undelete previously assigned DOIs also, which were all deleted/deactivated
          Set<String> undeleted = new HashSet<>();
          undeleted.add(doi.toString());
          if (!resource.getVersionHistory().isEmpty()) {
            for (VersionHistory history : resource.getVersionHistory()) {
              DOI formerDoi = history.getDoi();
              if (formerDoi != null && !undeleted.contains(formerDoi.toString())) {
                // reconstruct version being undeleted
                BigDecimal formerVersionToUndelete = new BigDecimal(history.getVersion());
                File formerVersionToUndeleteEmlFile =
                    cfg.getDataDir().resourceEmlFile(shortname, formerVersionToUndelete);
                Resource formerVersionReconstructed = ResourceUtils
                    .reconstructVersion(formerVersionToUndelete, shortname, resource.getCoreType(), resource.getDataPackageIdentifier(), formerDoi, organisation,
                        resource.findVersionHistory(formerVersionToUndelete), formerVersionToUndeleteEmlFile, key);
                // prepare target URI equal to version resource page
                URI formerTarget = cfg.getResourceVersionUri(shortname, formerVersionToUndelete);
                // perform undelete
                doUndeleteDOI(formerDoi, formerVersionReconstructed, formerTarget);
                undeleted.add(formerDoi.toString());
              }
            }
          }

          // revert resource status back to PUBLIC/REGISTERED
          if (reconstructed.isRegistered()) {
            resource.setStatus(PublicationStatus.REGISTERED);
            // TODO: undelete it from GBIF if it was registered (requires GBIF API change)
            addActionWarning(getText("manage.overview.resource.undelete.warning.gbif"));
          } else {
            resource.setStatus(PublicationStatus.PUBLIC);
          }

          saveResource();
          addActionMessage(
              getAlertText("manage.overview.resource.undeleted", resource.getTitleAndShortname()));
          return SUCCESS;
        } catch (UndeletNotAllowedException | IllegalArgumentException e) {
          String msg = getText("manage.resource.undelete.failed");
          LOG.error(msg, e);
          addActionError(msg);
          addActionExceptionWarning(e);
        }

      } else {
        addActionWarning(getAlertText("manage.overview.resource.invalid.operation",
            resource.getShortname(), resource.getStatus().toString()));
      }
    } else {
      addActionWarning(getAlertText("manage.overview.resource.invalid.operation",
          resource.getShortname(), resource.getStatus().toString()));
    }
    return INPUT;
  }

  /**
   * Resolve DOI, then depending on its state reactivate/undelete it if deleted.
   *
   * @param doi      DOI to undelete
   * @param resource resource version to undelete
   * @param target   target URI of DOI to undelete
   * @throws org.gbif.ipt.service.UndeletNotAllowedException if undelete failed
   */
  private void doUndeleteDOI(DOI doi, Resource resource, URI target) throws UndeletNotAllowedException {
    Objects.requireNonNull(registrationManager.getDoiService());
    Objects.requireNonNull(doi);
    Objects.requireNonNull(resource);
    Objects.requireNonNull(target);
    try {
      DoiData doiData = registrationManager.getDoiService().resolve(doi);
      if (doiData.getStatus() == DoiStatus.NEW || doiData.getStatus() == DoiStatus.DELETED) {
        LOG.info("Undeleting deleted DOI: {}...", doi);
        DataCiteMetadata dataCiteMetadata = DataCiteMetadataBuilder.createDataCiteMetadata(doi, resource);
        registrationManager.getDoiService().register(doi, target, dataCiteMetadata);
        String msg = getAlertText("manage.overview.publishing.doi.undelete.success", doi.toString());
        LOG.info(msg);
        addActionMessage(msg);
      } else {
        throw new UndeletNotAllowedException(
            DOI_NOT_DELETED,
            getText(
                "manage.overview.publishing.doi.undelete.failed.badStatus",
                new String[]{doi.toString(), doiData.getStatus().toString()}));
      }
    } catch (DoiException e) {
      throw new UndeletNotAllowedException(
          UndeletNotAllowedException.Reason.DOI_REGISTRATION_AGENCY_ERROR,
          getText(
              "manage.overview.publishing.doi.undelete.failed.exception",
              new String[]{doi.toString(), e.getMessage()}));
    }
  }

  /**
   * Deletes every mapping of the resource, Darwin Core and data package alike; the sources stay. From the data card's
   * menu on the overview.
   */
  @RequirePost
  public String deleteAllMappings() {
    if (resource == null) {
      return NOT_FOUND;
    }
    if (resource.deleteAllMappings()) {
      resource.setMappingsModified(new Date());
      saveResource();
      addActionMessage(getText("manage.overview.data.deleteAllMappings.done"));
    }
    return SUCCESS;
  }

  /**
   * Deletes every source of the resource with its files, and so every mapping. From the data card's menu on the
   * overview.
   */
  @RequirePost
  public String deleteAllSources() {
    if (resource == null) {
      return NOT_FOUND;
    }
    if (!resource.getSources().isEmpty()) {
      boolean hadMappings = resource.hasAnyMapping();
      List<String> notDeleted = new ArrayList<>();
      for (Source src : resource.getSources()) {
        if (!sourceManager.delete(resource, src)) {
          notDeleted.add(src.getName());
        }
      }
      // deleting a source deletes its mappings; with every source gone none can be left, even one without a source
      if (notDeleted.isEmpty()) {
        resource.deleteAllMappings();
      }
      resource.setSourcesModified(new Date());
      if (hadMappings) {
        resource.setMappingsModified(new Date());
      }
      saveResource();
      if (notDeleted.isEmpty()) {
        addActionMessage(getText(hadMappings
            ? "manage.overview.data.deleteAllSources.done"
            : "manage.overview.data.deleteAllSources.doneNoMappings"));
      } else {
        for (String name : notDeleted) {
          addActionError(getAlertText("manage.source.deleted.couldnt", name));
        }
      }
    }
    return SUCCESS;
  }

  /**
   * Triggered by delete network link on manage resource page.
   */
  @RequirePost
  public String deleteNetwork() throws Exception {
    if (resource == null) {
      return NOT_FOUND;
    }
    try {
      registryManager.removeResourceFromNetwork(resource, id);
      saveResource();

      addActionMessage(getAlertText("manage.overview.networks.delete.success", networkName(id)));
    } catch (IllegalArgumentException | RegistryException e) {
      LOG.error("Failed to remove resource {} from network {}", resource.getShortname(), id, e);
      addActionError(getText("manage.overview.networks.delete.failed"));
    }

    return execute();
  }

  /**
   * Triggered by delete manager link on manage resource page.
   */
  @RequirePost
  public String deleteManager() throws Exception {
    if (resource == null) {
      return NOT_FOUND;
    }
    User u = userManager.get(id);
    if (u == null || !resource.getManagers().contains(u)) {
      addActionError(getAlertText("manage.overview.manager.not.available", id));
    } else {
      resource.getManagers().remove(u);
      addActionMessage(getAlertText("manage.overview.user.removed", u.getName()));
      saveResource();
      potentialManagers.add(u);
    }
    return execute();
  }

  @Override
  public String execute() throws Exception {
    if (resource == null) {
      return NOT_FOUND;
    }
    return SUCCESS;
  }

  /**
   * Determine whether the metadata has been modified since the last publication.
   *
   * @param resource resource
   * @return true if metadata has been modified since last publication, false otherwise
   */
  public boolean setMetadataModifiedSinceLastPublication(@NotNull Resource resource) {
    if (resource.getLastPublished() == null) {
      return resource.getMetadataModified() != null;
    } else {
      if (resource.getMetadataModified() != null) {
        return resource.getMetadataModified().compareTo(resource.getLastPublished()) > 0;
      }
    }
    return false;
  }

  /**
   * Determine whether the source mappings has been modified since the last publication.
   *
   * @param resource resource
   * @return true if source mappings has been modified since last publication, false otherwise
   */
  public boolean setMappingsModifiedSinceLastPublication(@NotNull Resource resource) {
    if (resource.getLastPublished() == null) {
      return resource.getMappingsModified() != null;
    } else {
      if (resource.getMappingsModified() != null) {
        return resource.getMappingsModified().compareTo(resource.getLastPublished()) > 0;
      }
    }
    return false;
  }

  /**
   * Determine whether the sources have been modified since the last publication.
   *
   * @param resource resource
   * @return true if sources have been modified since last publication, false otherwise
   */
  public boolean setSourcesModifiedSinceLastPublication(@NotNull Resource resource) {
    if (resource.getLastPublished() == null) {
      return resource.getSourcesModified() != null;
    } else {
      if (resource.getSourcesModified() != null) {
        return resource.getSourcesModified().compareTo(resource.getLastPublished()) > 0;
      }
    }
    return false;
  }

  /**
   * @return true if there are something missing metadata, false otherwise.
   */
  public boolean getMissingRegistrationMetadata() {
    return missingRegistrationMetadata;
  }

  /**
   * The network's name for the add/remove message, or its key when the registry can't list the networks.
   * The overview page itself loads networks from the registry with NetworksAction, so a slow registry doesn't hold
   * up the page.
   */
  private String networkName(String networkKey) {
    try {
      return registryManager.getNetworksBrief().stream()
          .filter(n -> Objects.equals(n.getKey(), networkKey))
          .map(KeyNamePair::getName)
          .findFirst()
          .orElse(networkKey);
    } catch (RegistryException e) {
      LOG.warn("Couldn't load networks from the registry to name network {}", networkKey);
      return networkKey;
    }
  }

  /**
   * Checks if the resource currently has minimum mandatory metadata filled in, and has been published prior. This
   * check is performed before registering with the GBIF Network.
   *
   * @param resource resource
   * @return true if the resource meets the minimum requirements to be published
   */
  private boolean hasMinimumRegistryInfo(Resource resource) {
    if (missingBasicMetadata) {
      return false;
    }
    return resource.isPublished();
  }

  /**
   * Checks if the resource's publishing organisation is a valid organisation. The default
   * organisation named "No organisation" can only be used to designate the resource has no publishing organisation,
   * and cannot be used during registration.
   *
   * @return true if resource has a valid publishing organisation, or false otherwise
   */
  public boolean hasValidPublishingOrganisation(Resource resource) {
    if (resource.getOrganisation() == null) {
      return false;
    } else return !resource.getOrganisation().getKey().equals(Constants.DEFAULT_ORG_KEY);
  }

  /**
   * The publishing page (locked.do) and its report (report.do). Publishing redirects here; the page shows the result
   * too, so a reload or a publication that ended before the page loaded shows how it went.
   */
  public String locked() {
    return SUCCESS;
  }

  /**
   * Change the visibility of a resource from public to private. This operation cannot be performed, if the resource
   * has been assigned a DOI (DOI that is registered, not reserved), or if the resource has been registered with GBIF.
   */
  @RequirePost
  public String makePrivate() throws Exception {
    if (resource == null) {
      return NOT_FOUND;
    }
    if (unpublish) {
      if (PublicationStatus.PUBLIC == resource.getStatus() && !resource.isAlreadyAssignedDoi()) {
        // makePrivate
        try {
          resourcePublicationManager.visibilityToPrivate(resource, this);
          if (resource.getPendingStatus() != null) {
            addActionMessage(
                getAlertText("manage.overview.changed.publication.status", resource.getPendingStatus().toString())
                    + " "
                    + getText("manage.overview.changed.publication.status.republication"));
          }
        } catch (InvalidConfigException e) {
          LOG.error("Cant unpublish resource {}", resource, e);
        }
      } else {
        addActionWarning(getAlertText("manage.overview.resource.invalid.operation", resource.getShortname(),
            resource.getStatus().toString()));
      }
    } else {
      addActionWarning(getAlertText("manage.overview.resource.invalid.operation",
          resource.getShortname(), resource.getStatus().toString()));
    }
    return execute();
  }

  @RequirePost
  public String makePublic() throws Exception {
    if (resource == null) {
      return NOT_FOUND;
    }
    if (PublicationStatus.PRIVATE == resource.getStatus()) {
      // set "make public" date
      if (StringUtils.isNotEmpty(makePublicDateTime) && !isAutoPublishingConfigurable()) {
        // the date is published by auto-publishing (#3409)
        addActionWarning(getAlertText(cfg.isAutoPublishingEnabled()
            ? "manage.overview.autopublish.adminOnly" : "manage.overview.autopublish.disabledByAdmin"));
      } else if (StringUtils.isNotEmpty(makePublicDateTime)) {
        try {
          Date date = DATE_FORMAT.parse(makePublicDateTime);
          resource.setMakePublicDate(date);
          saveResource();
          // a new version is published on that date (#3409)
          addActionMessage(
              getAlertText("manage.overview.changed.publication.status.become.public", DATE_FORMAT_UI.format(date)));
        } catch (Exception e) {
          LOG.error("Can't set make public date {}", resource, e);
        }
      } else {
        try {
          resourcePublicationManager.visibilityToPublic(resource, this);
          if (resource.getPendingStatus() != null) {
            addActionMessage(
                getAlertText("manage.overview.changed.publication.status", resource.getPendingStatus().toString())
                    + " "
                    + getText("manage.overview.changed.publication.status.republication"));
          }
        } catch (InvalidConfigException e) {
          LOG.error("Can't publish resource {}", resource, e);
        }
      }
    } else {
      addActionWarning(getAlertText("manage.overview.resource.invalid.operation",
          resource.getShortname(), resource.getStatus().toString()));
    }
    return execute();
  }

  @RequirePost
  public String cancelVisibilityChange() throws Exception {
    if (resource == null) {
      return NOT_FOUND;
    }
    resource.setPendingStatus(null);
    resource.setMakePublicDate(null);
    saveResource();
    addActionMessage(getAlertText("manage.overview.changed.publication.status", resource.getStatus()
        .toString()));

    return execute();
  }

  /**
   * Reserve a DOI for a resource. Constructs the DOI metadata document, and registers it without making it public.
   * <p>
   * Can be done for any resource with any status.
   * <p>
   * To accommodate resources with existing DOIs, this method checks if the resource has an existing DOI.
   * If the prefix of the existing DOI matches the prefix of the IPT primary DOI account, the DOI will be automatically
   * reused. Otherwise, the user must remove the DOI to reserve a new one, or update the DOI prefix used by the IPT
   * primary DOI account.
   * <p>
   * Must add DOI to EML alternative identifiers, and set DOI as EML citation identifier (unpublished EML)
   * <p>
   * DOI can be used on mapping core (datasetID field).
   * <p>
   * If the resource has an existing DOI already, its an indication the resource is being transitioned to a new DOI.
   * In this case, the previous DOI must be replaced by the new DOI.
   */
  @RequirePost
  public String reserveDoi() throws Exception {
    if (resource == null) {
      return NOT_FOUND;
    }
    if (reserveDoi) {
      // prevent reservation if no DOI registration agency account configured
      if (registrationManager.getDoiService() == null) {
        String msg = getText("manage.overview.doi.operation.failed.noAccount");
        LOG.error(msg);
        addActionError(msg);
        return INPUT;
      }
      DOI existingDoi = findExistingDoi(resource);
      if ((existingDoi == null && resource.getIdentifierStatus() == IdentifierStatus.UNRESERVED && !resource
          .isAlreadyAssignedDoi()) || (resource.getIdentifierStatus() == IdentifierStatus.PUBLIC && resource
          .isAlreadyAssignedDoi())) {
        DOI doi = DOIUtils.mintDOI(doiAccount.getDoiRegistrationAgency(), doiAccount.getDoiPrefix());
        LOG.info("Reserving {} for {}", doi, resource.getTitleAndShortname());
        try {
          doReserveDOI(doi, resource);
          String msg = getAlertText("manage.overview.publishing.doi.reserve.success", doi.toString());
          LOG.info(msg);
          addActionMessage(msg);
        } catch (DoiExistsException e) {
          LOG.error("Failed to reserve {} because it exists already. Trying again...", doi, e);
          reserveDoi();
        } catch (InvalidMetadataException e) {
          String errorMsg = getAlertText("manage.overview.publishing.doi.reserve.failed.metadata", doi.toString(), e.getMessage());
          LOG.error(errorMsg, e);
          addActionError(errorMsg);
        } catch (DoiException e) {
          String errorMsg = getAlertText("manage.overview.publishing.doi.reserve.failed", doi.toString(), e.getMessage());
          LOG.error(errorMsg, e);
          addActionError(errorMsg);
        }
      } else if (existingDoi != null && resource.getIdentifierStatus() == IdentifierStatus.UNRESERVED && !resource
          .isAlreadyAssignedDoi()) {

        String prefixAllowed = doiAccount.getDoiPrefix();
        // ensure the prefix of the DOI account configured for this IPT matches the prefix of the existing DOI
        if (prefixAllowed != null && existingDoi.getDoiName().startsWith(prefixAllowed.toLowerCase())) {
          try {
            DoiData doiData = registrationManager.getDoiService().resolve(existingDoi);
            // verify the existing DOI is either reserved or registered already
            if (doiData.getStatus().equals(DoiStatus.RESERVED)) {
              LOG.info("Assigning {} (existing reserved DOI) to {}", existingDoi, resource.getTitleAndShortname());
              doReuseDOI(existingDoi, resource);
            } else if (doiData.getStatus().equals(DoiStatus.REGISTERED)) {
              LOG.info("Assigning {} (existing registered DOI) to {}", existingDoi, resource.getTitleAndShortname());

              // the DOI is registered and should resolve to this resource's public homepage, so verify the homepage is publicly accessible
              LOG.debug("Resource {} has status={}", resource.getShortname(), resource.getStatus());
              if (!resource.isPubliclyAvailable()) {
                String errorMsg = getAlertText("manage.overview.publishing.doi.reserve.failed.notPublic", existingDoi.toString());
                LOG.error(errorMsg);
                addActionError(errorMsg);
              } else {
                // the DOI is registered and its target URI should be equal to the public resource homepage URI
                URI target = doiData.getTarget();
                LOG.debug("{} has target URI={}", existingDoi, target);
                URI homepage = cfg.getResourceUri(resource.getShortname());
                if (target != null && target.equals(homepage)) {
                  LOG.debug("Verified target URI of existing registered DOI is equal to public resource homepage URI");
                  doReuseDOI(existingDoi, resource);
                } else {
                  String errorMsg = getAlertText("manage.overview.publishing.doi.reserve.failed.invalid.target", existingDoi.toString(), homepage.toString());
                  LOG.error(errorMsg);
                  addActionError(errorMsg);
                }
              }
            } else {
              String errorMsg = getAlertText("manage.overview.publishing.doi.reserve.reused.failed", existingDoi.toString());
              LOG.error(errorMsg);
              addActionError(errorMsg);
            }
          } catch (DoiException e) {
            String errorMsg = getAlertText("manage.overview.publishing.doi.reserve.reused.failed.exception", existingDoi.toString(), e.getMessage());
            LOG.error(errorMsg, e);
            addActionError(errorMsg);
          }
        } else {
          addActionError(getAlertText("manage.overview.publishing.doi.reserve.notRreused", existingDoi.toString(), prefixAllowed));
        }
      } else {
        addActionWarning(getAlertText("manage.overview.resource.doi.invalid.operation",
            resource.getShortname(), resource.getIdentifierStatus().toString()));
      }
    } else {
      addActionWarning(getAlertText("manage.overview.resource.doi.invalid.operation",
          resource.getShortname(), resource.getIdentifierStatus().toString()));
    }
    return execute();
  }

  /**
   * Do the changes to the resource, necessary to reuse an existing DOI.
   *
   * @param doi      existing DOI to reuse
   * @param resource resource to apply changes to
   */
  private void doReuseDOI(DOI doi, Resource resource) {
    resource.setDoi(doi);
    resource.setDoiOrganisationKey(registrationManager.findPrimaryDoiAgencyAccount().getKey());
    resource.setIdentifierStatus(IdentifierStatus.PUBLIC_PENDING_PUBLICATION);
    resource.updateAlternateIdentifierForDOI();
    resource.updateCitationIdentifierForDOI(); // set DOI as citation identifier
    saveResource();
    String msg = getAlertText("manage.overview.publishing.doi.reserve.reused", doi.toString());
    LOG.info(msg);
    addActionMessage(msg);
  }

  /**
   * Reserve a DOI for the resource.
   *
   * @param doi      DOI to reserve
   * @param resource resource to reserve DOI for
   * @throws DoiExistsException if the DOI being reserved already exists so that reserving can be retried with new DOI
   */
  private void doReserveDOI(DOI doi, Resource resource) throws DoiException {
    Objects.requireNonNull(registrationManager.getDoiService());
    // reserve a new DOI for this resource using the primary DOI account, and update EML alternateIdentifier list
    DataCiteMetadata dataCiteMetadata = DataCiteMetadataBuilder.createDataCiteMetadata(doi, resource);
    registrationManager.getDoiService().reserve(doi, dataCiteMetadata);
    resource.setDoi(doi);
    resource.setDoiOrganisationKey(registrationManager.findPrimaryDoiAgencyAccount().getKey());
    resource.setIdentifierStatus(IdentifierStatus.PUBLIC_PENDING_PUBLICATION);
    resource.updateAlternateIdentifierForDOI();
    resource.updateCitationIdentifierForDOI(); // set DOI as citation identifier
    saveResource();
  }

  /**
   * Delete a DOI for the resource. Optionally reassign DOI.
   *
   * @param reservedDoi   DOI to delete
   * @param resource      resource to delete DOI for (optional)
   * @param reassignedDoi DOI to reassign
   * @throws DoiException if the deletion failed
   */
  private void doDeleteReservedDOI(DOI reservedDoi, Resource resource, @Nullable DOI reassignedDoi) throws DoiException {
    Objects.requireNonNull(registrationManager.getDoiService());

    // safeguard - prevent deleting existing registered DOIs
    DoiData doiData = registrationManager.getDoiService().resolve(reservedDoi);
    if (doiData.getStatus() != null && !doiData.getStatus().equals(DoiStatus.REGISTERED)) {
      LOG.debug("Deleting reserved DOI={}", reservedDoi.toString());
      // delete reserved DOI for this resource
      registrationManager.getDoiService().delete(reservedDoi);
    } else {
      LOG.debug("Deleting reserved DOI bypassed because this is an existing registered DOI: {}", reservedDoi.toString());
    }

    // reset resource DOI
    resource.setIdentifierStatus(IdentifierStatus.UNRESERVED);
    resource.updateAlternateIdentifierForDOI(); // remove DOI from list of alternate ids
    resource.updateCitationIdentifierForDOI(); // unset DOI as citation identifier
    resource.setDoi(null);
    resource.setDoiOrganisationKey(null);

    // reassign resource DOI if necessary
    if ((reassignedDoi != null)) {
      resource.setIdentifierStatus(IdentifierStatus.PUBLIC);
      resource.setDoi(reassignedDoi);
      resource.updateAlternateIdentifierForDOI(); // add DOI to list of alternate ids
      resource.updateCitationIdentifierForDOI(); // set DOI as citation identifier
      resource.setDoiOrganisationKey(registrationManager.findPrimaryDoiAgencyAccount().getKey());
    }

    saveResource();
  }

  /**
   * Return the existing DOI assigned to this resource. An existing DOI is set as the citation identifier.
   *
   * @return the existing DOI assigned to this resource, or null if none was found.
   */
  public DOI findExistingDoi(Resource resource) {
    if (resource != null && resource.getEml() != null) {
      Citation citation = resource.getEml().getCitation();
      if (citation != null) {
        // be sure to trim identifier, user may have added extra space which causes resolve to fail!
        if (DOI.isParsable(StringUtils.trimToNull(citation.getIdentifier()))) {
          return new DOI(citation.getIdentifier());
        }
      }
    }
    return null;
  }

  /**
   * Deletes a reserved DOI.
   * <p>
   * Can only be done to a resource whose DOI is reserved but not public. If the resource previously had been assigned
   * a DOI, that DOI is reassigned.
   */
  @RequirePost
  public String deleteDoi() throws Exception {
    if (resource == null) {
      return NOT_FOUND;
    }
    if (registrationManager.getDoiService() == null) {
      String msg = getText("manage.overview.doi.operation.failed.noAccount");
      LOG.error(msg);
      addActionError(msg);
    }
    if (deleteDoi) {
      DOI reservedDoi = resource.getDoi();
      if (reservedDoi != null && resource.getIdentifierStatus() == IdentifierStatus.PUBLIC_PENDING_PUBLICATION) {
        DOI assignedDoi = resource.getAssignedDoi();
        if (assignedDoi != null) {
          LOG.info("Deleting reserved {} and reassigning {}", reservedDoi, assignedDoi);
          try {
            // delete reserved DOI, reassign previous DOI to resource, and update EML alternateIdentifier list
            doDeleteReservedDOI(reservedDoi, resource, assignedDoi);
            String msg = getAlertText("manage.overview.publishing.doi.delete.reassign.success", reservedDoi.toString(), assignedDoi.toString());
            LOG.info(msg);
            addActionMessage(msg);
          } catch (DoiException e) {
            String errorMsg = getAlertText("manage.overview.publishing.doi.delete.failed.exception", resource.getDoi().toString(), e.getMessage());
            LOG.error(errorMsg, e);
            addActionError(errorMsg);
          }
        } else {
          LOG.info("Deleting reserved {}", reservedDoi);
          try {
            // delete reserved DOI, and update EML alternateIdentifier list
            doDeleteReservedDOI(reservedDoi, resource, null);
            String msg = getAlertText("manage.overview.publishing.doi.delete.success", reservedDoi.toString());
            LOG.info(msg);
            addActionMessage(msg);
          } catch (DoiException e) {
            String errorMsg = getAlertText("manage.overview.publishing.doi.delete.failed.exception", resource.getDoi().toString(), e.getMessage());
            LOG.error(errorMsg, e);
            addActionError(errorMsg);
          }
        }
      } else {
        addActionWarning(getAlertText("manage.overview.resource.doi.invalid.operation",
            resource.getShortname(), resource.getIdentifierStatus().toString()));
      }
    } else {
      addActionWarning(getAlertText("manage.overview.resource.doi.invalid.operation",
          resource.getShortname(), resource.getIdentifierStatus().toString()));
    }
    return execute();
  }

  @Override
  public void prepare() {
    super.prepare();
    if (resource != null) {
      // refresh archive report; this also finishes a publication whose task is done, which unlocks the resource
      updateReport();

      // publishing reads the resource in memory. report.do, cancel.do, locked.do and mappingPeek.do have no lock
      // check, so while it runs only the report is loaded: the rest below changes the resource, e.g. deletes
      // mappings without fields, and only the overview page shows it
      if (resourcePublicationManager.isLocked(resource.getShortname())) {
        return;
      }

      // check all extensions are up to date
      outdatedExtensions = resource.getMappings().stream()
          .map(ExtensionMapping::getExtension)
          .anyMatch(e -> !e.isLatest());

      try {
        if (COL_DP.equals(resource.getCoreType())) {
          File metadataFile = cfg.getDataDir().resourceDatapackageMetadataFile(resource.getShortname(), resource.getCoreType());
          // a ColDP doesn't have metadata until it's uploaded
          if (metadataFile.isFile()) {
            datapackageMetadataRaw = org.apache.commons.io.FileUtils.readFileToString(metadataFile, StandardCharsets.UTF_8);
          }
        }
      } catch (Exception e) {
        LOG.error("Failed to read ColDP metadata", e);
      }

      // get potential new managers
      potentialManagers = userManager.list(Role.Publisher);
      potentialManagers.addAll(userManager.list(Role.Manager));
      potentialManagers.removeIf(User::isDeactivated);
      // remove already associated ones
      for (User u : resource.getManagers()) {
        potentialManagers.remove(u);
      }

      // enabled registry organisations
      organisations = registrationManager.list();

      // remove all DwC mappings with 0 terms mapped
      // this is important to do before populating potential extensions since an empty mapping to occurrence can
      // indicate the resource hasCore is true
      for (ExtensionMapping em : resource.getCoreMappings()) {
        if (em.getFields().isEmpty()) {
          LOG.debug("Deleting mapping {}→{} for resource {}: no mapped fields",
              Optional.ofNullable(em.getSource()).map(Source::getName).orElse("NULL"),
              Optional.ofNullable(em.getExtension()).map(Extension::getName).orElse("NULL"),
              resource.getShortname());
          resource.deleteMapping(em);
        }
      }

      // Does the resource already have a source mapped to core type?
      // The core type can be set from the basic metadata page, and determines which core extensions to show
      String coreRowType = resource.getCoreRowType();
      potentialCores = new ArrayList<>();
      potentialExtensions = new ArrayList<>();

      if (!resource.getSources().isEmpty()) {
        if (coreRowType != null) {
          Extension core = extensionManager.get(coreRowType);
          if (core == null) {
            addActionError(getAlertText("manage.overview.no.DwC.extension", coreRowType));
          } else {
            // core always appears first in list
            potentialCores.add(core);

            // are there other cores that can be used as extensions for this core?
            List<Extension> otherCores = extensionManager.listCore(coreRowType);
            potentialExtensions.addAll(otherCores);

            // are there other extensions suited for this core?
            List<Extension> others = extensionManager.list(coreRowType);
            potentialExtensions.addAll(others);
          }
        } else {
          potentialCores = extensionManager.listCore();
          if (potentialCores.isEmpty()) {
            addActionError(getText("manage.overview.no.DwC.extensions"));
          }
        }
      }

      if (isDataPackageResource()) {
        loadDataPackageSchemaVersions();

        for (DataPackageMapping mapping : resource.getDataPackageMappings()) {
          if (mapping.isTableSchemaMissing()) {
            dataPackageMappingsWithMissingTable.add(mapping.getLabel());
          } else if (!mapping.getUnresolvedFieldNames().isEmpty()) {
            dataPackageUnresolvedFields.put(mapping.getLabel(), mapping.getUnresolvedFieldNames());
          }
        }

        missingRequiredFieldsDataPackage = computeAllRequiredFieldsMappedDataPackage();
        allRequiredFieldsMappedDataPackage = missingRequiredFieldsDataPackage.isEmpty();
      }

      // check metadata
      // DwC-DP relies on EML too
      if (!isDataPackageResource() || resource.isDwcDp()) {
        errorCollector = new SectionErrorCollector();
        I18n i18n = new StrutsI18n(this);
        validMetadata = emlValidator.areAllSectionsValid(resource, errorCollector, i18n);

        ActionValidationResult basicMetadataValidationResult
            = errorCollector.getResult().get(MetadataSection.BASIC_SECTION.toString());
        ActionValidationResult contactsValidationResult
            = errorCollector.getResult().get(MetadataSection.CONTACTS_SECTION.toString());

        missingBasicMetadata = basicMetadataValidationResult.hasErrors()
            || contactsValidationResult.hasErrors();
      } else if (resource.getDataPackageMetadata() instanceof ColMetadata colMetadata) {
        // shown in the validation report, ColDP metadata isn't edited in the IPT
        colMetadataErrors = dataPackageMetadataValidator.metadataErrors(this, colMetadata);
        validMetadata = colMetadataErrors.isEmpty();
      } else {
        validMetadata = dataPackageMetadataValidator.isValid(resource);
      }

      // check resource has been assigned a valid publishing organisation
      missingValidPublishingOrganisation = !hasValidPublishingOrganisation(resource);
      // check resource meets all the conditions required in order to be registered
      missingRegistrationMetadata = !hasMinimumRegistryInfo(resource);
      // check the metadata has been modified since the last publication
      metadataModifiedSinceLastPublication = setMetadataModifiedSinceLastPublication(resource);
      // check the source mappings has been modified since the last publication
      mappingsModifiedSinceLastPublication = setMappingsModifiedSinceLastPublication(resource);
      // check if the sources have been modified since the last publication
      sourcesModifiedSinceLastPublication = setSourcesModifiedSinceLastPublication(resource);

      // auto publish frequencies
      autoPublishFrequencies = new LinkedHashMap<>();

      Map<String, String> filteredFrequencies =
          vocabManager.getI18nVocab(Constants.VOCAB_URI_UPDATE_FREQUENCIES, getLocaleLanguage(), false);
      MapUtils.removeNonMatchingKeys(filteredFrequencies, MaintenanceUpdateFrequency.NON_ZERO_DAYS_UPDATE_PERIODS);
      autoPublishFrequencies.putAll(filteredFrequencies);

      usableSpace = cfg.getDataDir().getDataDirUsableSpace();
      freeDiscSpaceReadable = org.apache.commons.io.FileUtils.byteCountToDisplaySize(usableSpace);
    }
  }

  /**
   * Updates report to be displayed on overview page.
   */
  private void updateReport() {
    report = resourcePublicationManager.status(resource.getShortname());
  }

  /**
   * Executes the instruction to publish the resource, handles update GBIF registrations, and handles all DOI
   * registrations and DOI update registrations.
   * </br>
   * It's refused for the same reasons the overview blocks its publish button ({@link #getPublishingCheck()}), so a
   * request sent directly, or from a page loaded before the resource changed, can't publish what the page wouldn't.
   * </br>
   * If the resource is public, and its DOI is reserved (not public), its DOI is registered if publication is successful
   * otherwise the previous version has to be restored. This is done for all new major versions (e.g. the first time a
   * DOI is assigned to the resource, and to transition the resource to a new DOI in case of major scientific changes).
   * It is impossible to transition a DOI from one prefix to another, so a check should ensure this doesn't happen.
   * </br>
   * If the resource is public, and its DOI is registered (public), its DOI registration is updated if publication is
   * successful otherwise the previous version has to be restored. This is done for all new minor versions.
   * </br>
   * Publication should fail, and the previous version restored if the DOI operation fails.
   * </br>
   * The method must check if resource has been configured to be auto-published.
   * </br>
   * In addition, the method must clear the processFailures for the resource being published. If a resource has
   * exceeded the maximum number of failed publish events during auto-publication, auto-publication for the resource is
   * suspended. By publishing the resource manually, it is assumed the manager is trying to debug the problem. Without
   * this safeguard in place, a resource can auto-publish in an endless number of failures.
   *
   * @return Struts2 result string
   * @throws Exception if method fails
   */
  @RequirePost
  public String publish() throws Exception {
    if (resource == null) {
      return NOT_FOUND;
    }
    if (publish) {
      // already being published (e.g. a second click, or another tab): prepare() skipped the checks below, so their
      // facts aren't known and would give wrong reasons
      if (resourcePublicationManager.isLocked(resource.getShortname())) {
        LOG.error("Publishing {} refused: it is currently being published", resource.getShortname());
        addActionError(getAlertText("manage.overview.resource.being.published", resource.getTitleAndShortname()));
        return INPUT;
      }
      // the same rules as the overview's publish button: a request sent directly is refused for the same reasons
      if (!getPublishingCheck().isCanPublish()) {
        addPublishingBlockerErrors();
        return INPUT;
      }
      // prevent publishing if publishing will trigger a DOI operation, but no DOI agency account has been activated yet.
      // The visibility is the one this version is published with: a pending change is applied by it (#3392)
      PublicationStatus publishedStatus =
          resource.getPendingStatus() != null ? resource.getPendingStatus() : resource.getStatus();
      if (resource.getDoi() != null
          && (publishedStatus == PublicationStatus.PUBLIC || publishedStatus == PublicationStatus.REGISTERED)) {
        if (registrationManager.getDoiService() == null) {
          String msg = getText("manage.overview.doi.operation.failed.noAccount");
          LOG.error(msg);
          addActionError(msg);
          return INPUT;
        }

        // prevent publishing if DOI does not resolve/exist, or if DOI agency account cannot resolve this DOI
        try {
          DoiData doiData = registrationManager.getDoiService().resolve(resource.getDoi());
          if (doiData.getStatus() != null) {
            if (doiData.getStatus().compareTo(DoiStatus.RESERVED) == 0 || doiData.getStatus().compareTo(DoiStatus.REGISTERED) == 0) {
              LOG.info("Pre-publication check: successfully resolved {}", resource.getDoi().toString());
            } else {
              String errorMsg = getAlertText("manage.overview.publishing.doi.publish.check.registered.failed", resource.getDoi().toString(), doiData.getStatus().toString());
              LOG.error(errorMsg);
              addActionError(errorMsg);
              return INPUT;
            }
          } else {
            String errorMsg = getAlertText("manage.overview.publishing.doi.publish.check.existing.failed", resource.getDoi().toString());
            LOG.error(errorMsg);
            addActionError(errorMsg);
            return INPUT;
          }
        } catch (DoiException e) {
          String errorMsg = getAlertText("manage.overview.publishing.doi.publish.check.existing.failed.exception", resource.getDoi().toString(), e.getMessage());
          LOG.error(errorMsg, e);
          addActionError(errorMsg);
          return INPUT;
        }
      }

      // clear the processFailures for the resource, allowing auto-publication to proceed
      if (resourcePublicationManager.getProcessFailures().containsKey(resource.getShortname())) {
        logProcessFailures(resource);
        LOG.info("Clearing publish event failures for resource: {}", resource.getTitleAndShortname());
        resourcePublicationManager.getProcessFailures().remove(resource.getShortname());
      }

      BigDecimal nextVersion = new BigDecimal(resource.getNextVersion().toPlainString());

      // set resource's change summary as entered in confirm popup (defaults to empty string)
      resource.setChangeSummary(getSummary());

      try {
        // publish a new version of the resource
        if (resourcePublicationManager.publish(resource, nextVersion, this)) {
          return PUBLISHING;
        } else {
          // show action warning there is no source data and mapping, as long as resource isn't metadata-only
          if (resource.getCoreType() != null
              && resource.getDataPackageIdentifier() == null // not a data schema base resource
              && !resource.getCoreType().equalsIgnoreCase(Constants.DATASET_TYPE_METADATA_IDENTIFIER)) {
            addActionWarning(getText("manage.overview.data.missing"));
          }

          if (resource.getDataPackageIdentifier() != null && CollectionUtils.isEmpty(resource.getDataPackageMappings())) {
            addActionWarning(getText("manage.overview.data.missing"));
          }

          // published in this request (no mapped data): the redirect to the overview shows the result
          return SUCCESS;
        }
      } catch (PublicationException e) {
        if (PublicationException.TYPE.LOCKED == e.getType()) {
          if (e.getAdditionalParameter("source") != null) {
            LOG.info("Resource {} not published: {}", resource.getShortname(), e.getMessage());
            addActionError(getAlertText("manage.overview.resource.source.being.processed",
                (String) e.getAdditionalParameter("source")));
          } else {
            LOG.info("Resource {} not published: it is being published already", resource.getShortname());
            addActionError(getAlertText("manage.overview.resource.being.published",
                resource.getTitleAndShortname()));
          }
        } else {
          LOG.error("Publication of resource {} failed", resource.getShortname(), e);
          // alert user publication failed
          addActionError(getAlertText("publishing.failed",
              String.valueOf(nextVersion), resource.getShortname(), e.getMessage()));
          // restore the previous version since publication was unsuccessful
          resourcePublicationManager.restoreVersion(resource, nextVersion, this);
          // keep track of how many failures on auto publication have happened
          resourcePublicationManager.getProcessFailures()
              .computeIfAbsent(resource.getShortname(), k -> new CopyOnWriteArrayList<>())
              .add(new Date());
        }
      } catch (InvalidConfigException e) {
        // with this type of error, the version cannot be rolled back - just alert user publication failed
        String msg =
            getText("publishing.failed", new String[]{String.valueOf(nextVersion), resource.getShortname(), e.getMessage()});
        LOG.error(msg, e);
        addActionError(msg);
      }
    } else {
      // just return the user to the manage resources page
      return HOME;
    }
    return ERROR;
  }

  /**
   * For tests that don't run {@link #prepare()}: what it would have found about the metadata. Package-private and not
   * a {@link StrutsParameter}, so a request can't set it.
   */
  void setMetadataChecks(boolean validMetadata, boolean missingBasicMetadata) {
    this.validMetadata = validMetadata;
    this.missingBasicMetadata = missingBasicMetadata;
    this.publishingCheck = null;
  }

  /**
   * An action error for each reason the next version can't be published, as the overview gives them, with the fields
   * or tables when it's about them.
   */
  private void addPublishingBlockerErrors() {
    if (resource.getStatus() == PublicationStatus.DELETED) {
      String msg = getText("manage.overview.published.deleted");
      LOG.error("Publishing {} refused: {}", resource.getShortname(), msg);
      addActionError(msg);
      return;
    }
    for (PublishingCheck.Blocker blocker : getPublishingCheck().getBlockers()) {
      String msg = getText(blocker.getTextKey());
      if (blocker == PublishingCheck.Blocker.REQUIRED_FIELDS_NOT_MAPPED && missingRequiredFieldsDataPackage != null) {
        msg += " " + missingRequiredFieldsDataPackage.entrySet().stream()
            .map(e -> escapeHtml(e.getKey()) + ": " + e.getValue().stream()
                .map(field -> escapeHtml(field.getName()))
                .collect(Collectors.joining(", ")))
            .collect(Collectors.joining("; "));
      } else if (blocker == PublishingCheck.Blocker.MISSING_TABLES) {
        msg += " " + dataPackageMappingsWithMissingTable.stream()
            .map(label -> escapeHtml(label))
            .collect(Collectors.joining(", "));
      }
      LOG.error("Publishing {} refused: {}", resource.getShortname(), blocker);
      addActionError(msg);
    }
  }

  @RequirePost
  public synchronized String registerResource() throws Exception {
    if (resource == null) {
      return NOT_FOUND;
    }

    // prevent registration if resource already registered
    if (resource.isRegistered()) {
      String msg = getText("manage.overview.failed.resource.registration.alreadyRegistered");
      addActionError(msg);
      LOG.error(msg);
      return INPUT;
    }

    // prevent registration of a type GBIF doesn't support in production yet
    if (isTypeNotRegistrableInProduction()) {
      String msg = getText("manage.overview.prevented.resource.registration.testModeOnly");
      addActionError(msg);
      LOG.error(msg);
      return INPUT;
    }

    // prevent registration if last published version was not public (at the time of publishing)
    if (!resource.isLastPublishedVersionPublic()) {
      String msg = getText("manage.overview.failed.resource.registration.notPublic");
      addActionError(msg);
      LOG.error(msg);
      return INPUT;
    }

    // prevent registration if last published version was not assigned a GBIF-supported license
    // this requirement applies to occurrence datasets, or datasets with associated occurrence records
    // not applicable for data packages
    if (!resource.isDataPackage() && resource.hasOccurrenceMapping() && !isLastPublishedVersionAssignedGBIFSupportedLicense(resource)) {
      String msg = getText("manage.overview.prevented.resource.registration.noGBIFLicense");
      addActionError(msg);
      LOG.error(msg);
      return INPUT;
    }

    // DwC-DP resources must be registered with a dataset type selected by the user
    if (resource.isDwcDp()) {
      DatasetType datasetType = resolveDwcDpDatasetType();

      if (datasetType == null) {
        String msg = getText("manage.overview.failed.resource.registration.datasetType");
        addActionError(msg);
        LOG.error(msg);
        return INPUT;
      }

      resource.setDwcDpDatasetType(datasetType);
    }

    if (PublicationStatus.PUBLIC == resource.getStatus()) {
      if (unpublish) {
        addActionWarning(getAlertText("manage.overview.resource.invalid.operation", resource.getShortname(),
            resource.getStatus().toString()));

      } else {
        // plain managers are not allowed to register a resource
        if (getCurrentUser().hasRegistrationRights()) {
          Organisation org;
          try {
            org = resource.getOrganisation();

            // http://code.google.com/p/gbif-providertoolkit/issues/detail?id=594
            // It is safe to test the Organisation here. A resource cannot be registered without an organisation being
            // provided, and the issue 594 is an example how one can produce this sequence of events. A more
            // robust improvement might be to submit a state transition from the form "makePublic",
            // "makePrivate" which would be more atomic.
            if (org == null) {
              return execute();
            }

            // perform registration
            resourcePublicationManager.register(resource, org, registrationManager.getIpt(), replaceDatasetKey, this);

            // associate resource with the default IPT network
            org.gbif.ipt.model.Network defaultIptNetwork = registrationManager.getNetwork();
            if (defaultIptNetwork != null && defaultIptNetwork.getKey() != null) {
              // the resource is registered either way: a network failure is only a warning
              try {
                registryManager.addResourceToNetwork(resource, defaultIptNetwork.getKey().toString());
              } catch (RegistryException e) {
                LOG.error("Failed to add resource {} to the default network", resource.getShortname(), e);
                addActionWarning(getText("manage.overview.networks.add.failed"));
              }
            }
          } catch (InvalidConfigException e) {
            if (e.getType() == InvalidConfigException.TYPE.INVALID_RESOURCE_MIGRATION) {
              String msg = getText("manage.resource.migrate.failed");
              // concatenate reason
              msg = StringUtils.isBlank(msg) ? e.getMessage() : msg + " " + e.getMessage();
              addActionError(msg);
              LOG.error(msg);
            } else {
              String msg = getText("manage.overview.failed.resource.registration");
              addActionError(msg);
              LOG.error(msg);
            }
          } catch (RegistryException e) {
            // log as specific error message as possible about why the Registry error occurred
            String msg = RegistryException.logRegistryException(e, this);
            // add error message about Registry error
            addActionError(msg);
            LOG.error(msg);

            // add an error message that explains the consequence of the Registry error
            msg = getText("manage.overview.failed.resource.registration");
            addActionError(msg);
            LOG.error(msg);
          }
        } else {
          String sb = getText("manage.resource.status.registration.forbidden") +
              " " +
              getText("manage.resource.role.change");
          addActionError(sb);
        }
      }
    } else {
      addActionWarning(getAlertText("manage.overview.resource.invalid.operation", resource.getShortname(),
          resource.getStatus().toString()));
    }
    return execute();
  }

  /**
   * Used before registering the current (last) published version.
   *
   * @return true if the last published version has been assigned a GBIF-supported license, false otherwise
   */
  public boolean isLastPublishedVersionAssignedGBIFSupportedLicense(Resource resource) {
    List<VersionHistory> history = resource.getVersionHistory();
    if (!history.isEmpty()) {
      VersionHistory latestVersionHistory = history.get(0);
      BigDecimal latestVersion = new BigDecimal(latestVersionHistory.getVersion());

      if (resource.isDataPackage()) {
        if (CAMTRAP_DP.equals(resource.getCoreType())) {
          DataPackageMetadata published = loadPublishedDataPackageMetadata(resource, latestVersion);
          if (published == null) {
            return false;
          } else if (published instanceof CamtrapMetadata metadata) {
            Optional<CamtrapLicense> dataLicenceWrapped = metadata.getLicenses().stream()
                .filter(camtrapLicense -> camtrapLicense.getScope() == CamtrapLicense.Scope.DATA)
                .findFirst();

            return dataLicenceWrapped
                .map(FrictionlessLicense::getName)
                .map(GBIF_SUPPORTED_LICENSES_CODES::contains)
                .orElse(false);
          } else {
            LOG.error("Wrong metadata type for Camtrap DP resource {}: {}",
                resource.getShortname(),
                published.getClass().getSimpleName());
            return false;
          }
        } else if (COL_DP.equals(resource.getCoreType())) {
          DataPackageMetadata published = loadPublishedDataPackageMetadata(resource, latestVersion);
          if (published == null) {
            return false;
          } else if (published instanceof ColMetadata metadata) {
            Optional<String> license = Optional.ofNullable(metadata.getLicense());

            return license
                .map(MetadataUtils::colDpLicenseToGbifCode)
                .map(GBIF_SUPPORTED_LICENSES_CODES::contains)
                .orElse(false);
          } else {
            LOG.error("Wrong metadata type for ColDP resource {}: {}",
                resource.getShortname(),
                published.getClass().getSimpleName());
            return false;
          }
        } else if (resource.isDwcDp()) {
          return isLastPublishedVersionAssignedGBIFSupportedLicenseEML(resource, latestVersion);
        } else {
          LOG.error("Unknown core type for resource {}: {}", resource.getShortname(), resource.getCoreType());
        }
      } else {
        return isLastPublishedVersionAssignedGBIFSupportedLicenseEML(resource, latestVersion);
      }
    }
    return false;
  }

  /**
   * The metadata a data package was published with in a version, not its current metadata: that may have been edited
   * since.
   *
   * @return the metadata, null if it can't be read
   */
  private DataPackageMetadata loadPublishedDataPackageMetadata(Resource resource, BigDecimal version) {
    File metadataFile = cfg.getDataDir()
        .resourceDatapackageMetadataFile(resource.getShortname(), resource.getCoreType(), version);
    // checked on each overview, a missing file is logged without the stack trace
    if (!metadataFile.exists()) {
      LOG.error("Metadata file of resource {} version {} does not exist", resource.getShortname(),
          version.toPlainString());
      return null;
    }
    try {
      LOG.debug("Loading metadata from file: {}", metadataFile.getAbsolutePath());
      return metadataReader.readValue(metadataFile, MetadataUtils.metadataClassForType(resource.getCoreType()));
    } catch (IOException e) {
      LOG.error("Failed to read metadata of resource {} version {}: {}", resource.getShortname(),
          version.toPlainString(), e.getMessage(), e);
      return null;
    }
  }

  private boolean isLastPublishedVersionAssignedGBIFSupportedLicenseEML(Resource resource, BigDecimal latestVersion) {
    File emlFile = cfg.getDataDir().resourceEmlFile(resource.getShortname(), latestVersion);
    if (emlFile.exists()) {
      LOG.debug("Loading EML from file: {}", emlFile.getAbsolutePath());
      try (InputStream in = new FileInputStream(emlFile)) {
        Eml eml = EmlFactory.build(in);
        boolean isSupported = MetadataUtils.gbifLicense(eml) != null;
        LOG.debug("License {} supported by GBIF: {}", MetadataUtils.licenseLabel(eml), isSupported);
        return isSupported;
      } catch (Exception e) {
        LOG.error("Failed to check if last published version of resource has been assigned a GBIF-supported license: {}", e
            .getMessage(), e);
      }
    } else {
      LOG.error("EML file for resource {} version {} does not exist", resource.getShortname(), latestVersion);
    }
    return false;
  }

  /**
   * @return license URL assigned to the last published version, empty if it was published without one, null if that's
   * unknown: e.g. DwC-DP versions published before DwC-DP wrote a versioned EML
   */
  public String getLastPublishedVersionAssignedLicense(Resource resource) {
    List<VersionHistory> history = resource.getVersionHistory();
    if (!history.isEmpty()) {
      VersionHistory latestVersionHistory = history.get(0);
      BigDecimal latestVersion = new BigDecimal(latestVersionHistory.getVersion());
      File emlFile = cfg.getDataDir().resourceEmlFile(resource.getShortname(), latestVersion);
      if (emlFile.exists()) {
        try (InputStream in = new FileInputStream(emlFile)) {
          LOG.debug("Loading EML from file: {}", emlFile.getAbsolutePath());
          Eml eml = EmlFactory.build(in);
          return StringUtils.defaultString(eml.parseLicenseUrl());
        } catch (Exception e) {
          LOG.error("Failed to check if last published version of resource has been assigned a GBIF-supported license: {}", e
              .getMessage(), e);
        }
      }
    }
    return null;
  }

  /**
   * @return true if the IPT is in production mode and GBIF doesn't support the resource's type (DwC-DP) in production yet
   */
  public boolean isTypeNotRegistrableInProduction() {
    return cfg.getRegistryType() == AppConfig.REGISTRY_TYPE.PRODUCTION
        && resource.isDwcDp()
        && !SupportedDataPackageType.DWC_DP.isProductionType();
  }

  /**
   * Changes the GBIF dataset type of a registered DwC-DP resource and updates its registration.
   */
  @RequirePost
  public synchronized String updateDwcDpDatasetType() throws Exception {
    if (resource == null) {
      return NOT_FOUND;
    }

    if (!resource.isDwcDp() || !resource.isRegistered()) {
      addActionWarning(getAlertText("manage.overview.resource.invalid.operation", resource.getShortname(),
          resource.getStatus().toString()));
      return execute();
    }

    if (!getCurrentUser().hasRegistrationRights()) {
      addActionError(getText("manage.resource.status.registration.forbidden") + " "
          + getText("manage.resource.role.change"));
      return execute();
    }

    DatasetType datasetType = resolveDwcDpDatasetType();
    if (datasetType == null) {
      addActionError(getText("manage.overview.failed.resource.registration.datasetType"));
      return execute();
    }

    DatasetType previousDatasetType = resource.getDwcDpDatasetType();
    resource.setDwcDpDatasetType(datasetType);
    try {
      resourcePublicationManager.updateRegistration(resource, this);
    } catch (PublicationException e) {
      // error messages were already added, keep the previous type since the registry was not updated
      resource.setDwcDpDatasetType(previousDatasetType);
      return execute();
    }
    saveResource();
    addActionMessage(getText("manage.overview.registration.datasetType.updated"));
    return execute();
  }

  /**
   * @return the submitted DwC-DP dataset type if it is one of the supported ones, null otherwise
   */
  @Nullable
  private DatasetType resolveDwcDpDatasetType() {
    return Resource.DWC_DP_REGISTRATION_DATASET_TYPES.stream()
        .filter(type -> type.name().equalsIgnoreCase(dwcDpDatasetType))
        .findFirst()
        .orElse(null);
  }

  /**
   * GBIF dataset type a DwC-DP resource is registered as, e.g. OCCURRENCE or SAMPLING_EVENT.
   */
  @StrutsParameter
  public void setDwcDpDatasetType(String dwcDpDatasetType) {
    this.dwcDpDatasetType = StringUtils.trimToNull(dwcDpDatasetType);
  }

  /**
   * @return GBIF dataset types a DwC-DP resource can be registered as
   */
  public List<DatasetType> getDwcDpRegistrationDatasetTypes() {
    return Resource.DWC_DP_REGISTRATION_DATASET_TYPES;
  }

  /**
   * The GBIF dataset the user agreed to replace in the registration dialog: registration refuses to replace another,
   * or any if this is empty.
   */
  @StrutsParameter
  public void setReplaceDatasetKey(String replaceDatasetKey) {
    try {
      this.replaceDatasetKey = StringUtils.isBlank(replaceDatasetKey) ? null : UUID.fromString(replaceDatasetKey.trim());
    } catch (IllegalArgumentException e) {
      // not a key the dialog sends: no takeover was confirmed
      this.replaceDatasetKey = null;
    }
  }

  /**
   * To hold the state transition request, so the same request triggered purely by a URL will not work.
   */
  @StrutsParameter
  public void setUnpublish(String unpublish) {
    this.unpublish = StringUtils.trimToNull(unpublish) != null;
  }

  /**
   * To hold the identifier state transition request, so the same request triggered purely by a URL will not work.
   */
  @StrutsParameter
  public void setReserveDoi(String reserveDoi) {
    this.reserveDoi = StringUtils.trimToNull(reserveDoi) != null;
  }

  /**
   * To hold the identifier state transition request, so the same request triggered purely by a URL will not work.
   */
  @StrutsParameter
  public void setDeleteDoi(String deleteDoi) {
    this.deleteDoi = StringUtils.trimToNull(deleteDoi) != null;
  }

  /**
   * To hold the state transition request, so the same request triggered purely by a URL will not work.
   */
  @StrutsParameter
  public void setUndelete(String undelete) {
    this.undelete = StringUtils.trimToNull(undelete) != null;
  }

  /**
   * To hold the publish request, so the same request triggered purely by a URL will not work.
   */
  @StrutsParameter
  public void setPublish(String publish) {
    this.publish = StringUtils.trimToNull(publish) != null;
  }

  @StrutsParameter
  public void setValidateDatapackageMetadata(boolean validateDatapackageMetadata) {
    this.validateDatapackageMetadata = validateDatapackageMetadata;
  }

  @StrutsParameter
  public void setMid(Integer mid) {
    this.mid = mid;
  }

  @StrutsParameter
  public void setMakePublicDateTime(String makePublicDateTime) {
    this.makePublicDateTime = makePublicDateTime;
  }

  @RequirePost
  public String replaceEml() {
    try {
      UploadedFile upload = requireSingleUpload("EML");
      File uploadedTempFile = (File) upload.getContent();

      resourceManager.replaceEml(resource, uploadedTempFile, validateEml);
      addActionMessage(getText("manage.overview.success.replace.eml"));
      MetadataUtils.warnIfLicenseUnsupported(resource.getEml(), new ActionLogger(LOG, this));
      return SUCCESS;
    } catch (ImportException e) {
      LOG.error("Failed to replace EML", e);
      addActionError(e.getReasonKey() != null
          ? getAlertText(e.getReasonKey(), (Object[]) e.getReasonArgs())
          : getText("manage.overview.failed.replace.eml"));
      return ERROR;
    } catch (SAXException | ParserConfigurationException e) {
      LOG.error("Failed to create EML validator", e);
      addActionError(getText("manage.overview.failed.replace.eml.validator"));
      return ERROR;
    } catch (IllegalArgumentException | IOException e) {
      LOG.error("Failed to read EML from file", e);
      addActionError(getText("manage.overview.failed.replace.eml.read"));
      return ERROR;
    } catch (InvalidEmlException e) {
      LOG.error("Validation failed for EML document", e);
      addActionError(getText("manage.overview.failed.replace.eml.validation") + " " + escapeHtml(e.getMessage()));
      return ERROR;
    }
  }

  @RequirePost
  public String replaceDatapackageMetadata() {
    try {
      UploadedFile upload = requireSingleUpload("Metadata");
      File uploadedTempFile = (File) upload.getContent();

      resourceManager.replaceDatapackageMetadata(this, resource, uploadedTempFile, validateDatapackageMetadata);
      addActionMessage(getText("manage.overview.success.replace.metadata"));
      return SUCCESS;
    } catch (ImportException e) {
      LOG.error("Failed to replace data package metadata", e);
      addActionError(getText("manage.overview.failed.replace.metadata"));
      return ERROR;
    } catch (IllegalArgumentException | IOException e) {
      LOG.error("Failed to read data package metadata from file", e);
      addActionError(getText("manage.overview.failed.replace.metadata.read"));
      return ERROR;
    } catch (org.gbif.ipt.service.InvalidMetadataException e) {
      LOG.error("Validation failed for metadata file", e);
      // the summary first, the validator's problems (a line per field) after it
      List<String> problems = new ArrayList<>(getActionErrors());
      clearActionErrors();
      addActionError(getText("manage.overview.failed.replace.metadata.validation"));
      problems.forEach(this::addActionError);
      return ERROR;
    }
  }

  /**
   * Log how many times publication has failed for a resource, also detailing when the failures occurred.
   *
   * @param resource resource
   */
  protected void logProcessFailures(Resource resource) {
    StringBuilder sb = new StringBuilder();
    sb.append("Resource [");
    sb.append(resource.getTitleAndShortname());
    sb.append("] has ");
    if (resourcePublicationManager.getProcessFailures().containsKey(resource.getShortname())) {
      List<Date> failures = resourcePublicationManager.getProcessFailures().get(resource.getShortname());
      sb.append(failures.size());
      sb.append(" failed publications on: ");
      Iterator<Date> iter = failures.iterator();
      while (iter.hasNext()) {
        sb.append(DateFormatUtils.format(iter.next(), "yyyy-MM-dd HH:mm:ss"));
        if (iter.hasNext()) {
          sb.append(", ");
        } else {
          sb.append(".");
        }
      }
    } else {
      sb.append("0 failed publications");
    }
    LOG.debug(sb.toString());
  }

  /**
   * Preview the first "peekRows" number of rows for a given mapping. The mapping is specified by the combination
   * of rowType and mapping ID.
   */
  public String peek() {
    if (resource == null) {
      return NOT_FOUND;
    }

    peek = new ArrayList<>();
    columns = new ArrayList<>();
    Exception exception = null;
    List<TaskMessage> messages = new ArrayList<>();
    String result = SUCCESS;

    if (resource.getDataPackageIdentifier() != null) {
      // TODO: 06/04/2022 implement for schema resources?
      // There are many files inside, how to display that?
    } else {
      if (id != null && mid != null) {
        ExtensionMapping mapping = resource.getMapping(id, mid);
        if (mapping != null) {
          // the row type of the mapping's extension: findTerm would register the raw id in the global TermFactory
          Term rowType = TERM_FACTORY.findTerm(mapping.getExtension().getRowType());
          try {
            GenerateDwca worker = dwcaFactory.create(resource, this);
            worker.report();
            File tmpDir = IptFileUtils.createTempDir();
            worker.setDwcaFolder(tmpDir);
            Archive archive = new Archive();
            worker.setArchive(archive);
            // create the data file inside the temp directory
            List<ExtensionMapping> mappings = new ArrayList<>();
            mappings.add(mapping);
            worker.addDataFile(mappings, PEEK_ROWS);
            // preview the data file, by writing header and rows
            File[] files = tmpDir.listFiles();
            if (files != null && files.length > 0) {
              // file either represents a core file or an extension
              ArchiveFile core = archive.getCore();
              ArchiveFile ext = archive.getExtension(rowType);
              String delimiter = (core == null) ? ext.getFieldsTerminatedBy() : core.getFieldsTerminatedBy();
              Character quotes = (core == null) ? ext.getFieldsEnclosedBy() : core.getFieldsEnclosedBy();
              int headerRows = (core == null) ? ext.getIgnoreHeaderLines() : core.getIgnoreHeaderLines();

              CSVReader reader = CSVReaderFactory.build(files[0], CHARACTER_ENCODING, delimiter, quotes, headerRows);
              while (reader.hasNext()) {
                peek.add(reader.next());
                if (columns.isEmpty()) {
                  columns = Arrays.asList(reader.header);
                }
              }
            } else {
              messages.add(new TaskMessage(Level.ERROR, getText("mapping.preview.not.found")));
            }
          } catch (Exception e) {
            exception = e;
            messages.add(new TaskMessage(Level.ERROR, getText("mapping.preview.error", new String[]{e.getMessage()})));
          }
        } else {
          messages.add(new TaskMessage(Level.ERROR, getText("mapping.preview.mapping.not.found", new String[]{id, String.valueOf(mid)})));
          result = NOT_FOUND;
        }
      } else {
        messages.add(new TaskMessage(Level.ERROR, getText("mapping.preview.bad.request")));
        result = BAD_REQUEST;
      }
    }

    if (exception != null) {
      report = new StatusReport(exception, "failed", messages);
    } else if (!SUCCESS.equals(result)) {
      // no preview was generated, so report is still the resource's publishing report (or null): show only the
      // message, as not completed, so peek.ftl doesn't say the preview finished successfully
      report = new StatusReport("failed", messages);
    } else {
      // messages collected while generating the preview, then ours; a new list, as report may be shared
      List<TaskMessage> allMessages = new ArrayList<>();
      if (report != null) {
        allMessages.addAll(report.getMessages());
      }
      allMessages.addAll(messages);
      report = new StatusReport(true, "succeeded", allMessages);
    }

    return result;
  }

  @Override
  public void report(String resourceShortname, StatusReport report) {
    this.report = report;
  }

  /**
   * @return the organisation associated to this IPT that has a DOI registration agency account, which has been
   * activated enabling it to register DOIs for datasets.
   */
  public Organisation getOrganisationWithPrimaryDoiAccount() {
    return doiAccount;
  }

  /**
   * @param summary change summary for new published version, entered by the user in the confirm dialog defaulting to
   *                empty string
   */
  @StrutsParameter
  public void setSummary(String summary) {
    this.summary = StringUtils.trimToEmpty(summary);
  }

  /**
   * @return the change summary for new published version, entered by the user in the confirm dialog
   */
  public String getSummary() {
    return StringUtils.trimToNull(summary);
  }

  /**
   * @return true if the resource has a data package validation report, i.e. validation ran in its last publication
   */
  public boolean isValidationReportAvailable() {
    return resource != null
        && cfg.getDataDir().resourceDataPackageValidationReportFile(resource.getShortname()).exists();
  }

  public boolean isDataPackageResource() {
    return resource.getDataPackageIdentifier() != null;
  }

  public boolean isDataPackageMappingsMissing() {
    return resource.getDataPackageMappings().isEmpty();
  }

  /**
   * Sets the installed schema version, shown next to the resource type.
   */
  void loadDataPackageSchemaVersions() {
    DataPackageSchema dataPackageSchema = schemaManager.get(resource.getDataPackageIdentifier());
    if (dataPackageSchema == null) {
      return;
    }
    installedSchemaVersion = dataPackageSchema.getVersion();
  }

  private Map<String, List<DataPackageField>> computeAllRequiredFieldsMappedDataPackage() {
    Map<String, List<DataPackageField>> result = new HashMap<>();

    if (resource.getDataPackageMappings() == null) {
      return result;
    }

    try {
      resource.getDataPackageMappings()
          .stream()
          .filter(p -> !p.getMissingRequiredFields().isEmpty())
          .forEach(p ->
              result.put(
                  p.getDataPackageTableSchemaName().getName(),
                  p.getMissingRequiredFields()
              )
          );
      return result;
    } catch (RuntimeException e) {
      LOG.error(
          "Failed to check if all required fields are mapped for data package resource {}",
          resource.getShortname(), e);
      return new HashMap<>();
    }
  }

  public boolean isVisibilityChangePending() {
    return resource != null && resource.getPendingStatus() != null;
  }

  public PublicationStatus getCurrentVisibilityStatus() {
    return resource != null ? resource.getStatus() : null;
  }

  public PublicationStatus getNextVisibilityStatus() {
    if (resource == null) {
      return null;
    }
    return resource.getPendingStatus() != null ? resource.getPendingStatus() : resource.getStatus();
  }

  public boolean isNextVisibilityPublic() {
    PublicationStatus nextStatus = getNextVisibilityStatus();
    return PublicationStatus.PUBLIC == nextStatus || PublicationStatus.REGISTERED == nextStatus;
  }

  public boolean isNextVisibilityPrivate() {
    return PublicationStatus.PRIVATE == getNextVisibilityStatus();
  }

  public boolean canBeMadePublic() {
    return resource != null
        && PublicationStatus.PRIVATE == resource.getStatus()
        && resource.getPendingStatus() == null;
  }

  public boolean canBeMadePrivate() {
    return resource != null
        && PublicationStatus.PUBLIC == resource.getStatus()
        && resource.getPendingStatus() == null
        && (resource.getIdentifierStatus() == IdentifierStatus.PUBLIC_PENDING_PUBLICATION
        || resource.getIdentifierStatus() == IdentifierStatus.UNRESERVED);
  }

  /**
   * Resource's organisation is not synchronized, use this method to make sure use actual data.
   */
  public boolean isResourceOrganisationAssociatedWithDoiAgency() {
    if (resource.getOrganisation() != null && resource.getOrganisation().getKey() != null) {
      Optional<Organisation> firstOrganisationMatch = organisations.stream()
          .filter(org -> resource.getOrganisation().getKey().equals(org.getKey()))
          .findFirst();

      if (firstOrganisationMatch.isPresent()) {
        return firstOrganisationMatch.get().isAssociatedWithDoiRegistrationAgency();
      }
    }

    return false;
  }

  @StrutsParameter
  public void setValidateEml(boolean validateEml) {
    this.validateEml = validateEml;
  }

  private UploadedFile requireSingleUpload(String label) {
    if (uploadedFiles == null || uploadedFiles.isEmpty()) {
      throw new IllegalArgumentException(getText("manage.overview.failed.replace.eml.read"));
    }

    UploadedFile upload = uploadedFiles.get(0);
    if (upload == null || upload.getContent() == null) {
      throw new IllegalArgumentException(label + " upload: file was empty");
    }
    return upload;
  }

  @Override
  public void withUploadedFiles(List<UploadedFile> uploadedFiles) {
    this.uploadedFiles = uploadedFiles;
  }

  public boolean hasMaxProcessFailures() {
    return resourcePublicationManager.hasMaxProcessFailures(resource, false);
  }

  /**
   * The metadata validation report (EML based resources): per section, its problems and those of each item. Empty
   * when the metadata wasn't validated with sections (data packages).
   */
  public List<MetadataReport.Section> getMetadataReport() {
    if (errorCollector == null) {
      return Collections.emptyList();
    }
    return MetadataReport.of(errorCollector.getResult(), resource.getEml());
  }

  /**
   * Whether the next version can be published by hand, and the question the publish button asks. Worked out once per
   * request, from what {@link #prepare()} found.
   */
  public PublishingCheck getPublishingCheck() {
    if (publishingCheck == null) {
      // the mapping facts as prepare() found them, so the blockers match the tables and fields the overview names
      publishingCheck = new PublishingCheck(
          PublishingCheck.factsOf(resource, getCurrentUser(), getOrganisationWithPrimaryDoiAccount() != null)
              .missingBasicMetadata(missingBasicMetadata)
              .validMetadata(validMetadata)
              .allRequiredFieldsMapped(!resource.isDataPackage() || allRequiredFieldsMappedDataPackage)
              .mappingsWithMissingTable(!dataPackageMappingsWithMissingTable.isEmpty()));
    }
    return publishingCheck;
  }

  /**
   * What publishing does to the data of a DwC-A resource that is meant to have data (a data type, or sources) but has
   * nothing mapped to the core (#2742).
   *
   * @return "" when it has data, or is meant to be metadata only; "metadataOnly" when the next version has no data;
   * "dataRemoved" when the current version has data that the next one doesn't
   */
  public String getNoDataPublication() {
    if (resource.isDataPackage()
        || resource.getStatus() == PublicationStatus.DELETED
        || resource.hasAnyMappedData()
        || Constants.DATASET_TYPE_METADATA_IDENTIFIER.equalsIgnoreCase(resource.getCoreType())
        || (StringUtils.isBlank(resource.getCoreType()) && resource.getSources().isEmpty())) {
      return "";
    }
    return resource.getRecordsPublished() > 0 ? "dataRemoved" : "metadataOnly";
  }
}
