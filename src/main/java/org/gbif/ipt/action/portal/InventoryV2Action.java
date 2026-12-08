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
package org.gbif.ipt.action.portal;

import org.gbif.api.model.common.DOI;
import org.gbif.ipt.config.AppConfig;
import org.gbif.ipt.config.Constants;
import org.gbif.ipt.model.MetadataFiles;
import org.gbif.ipt.model.Resource;
import org.gbif.ipt.model.VersionHistory;
import org.gbif.ipt.model.voc.PublicationStatus;
import org.gbif.ipt.service.manage.ResourceManager;
import org.gbif.ipt.utils.ResourceUtils;

import jakarta.inject.Inject;
import java.io.File;
import java.io.Serial;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.struts2.json.annotations.JSON;
import org.apache.struts2.ActionSupport;
import org.apache.struts2.interceptor.parameter.StrutsParameter;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Action serialized into JSON - used to get a simple JSON inventory of registered resources.
 */
public class InventoryV2Action extends ActionSupport {

  @Serial
  private static final long serialVersionUID = 2207415310987539257L;

  private static final Logger LOG = LogManager.getLogger(InventoryV2Action.class);

  private final AppConfig cfg;
  private final ResourceManager resourceManager;
  @Setter
  private List<DatasetItemV2> inventory = new ArrayList<>();
  private String status;
  private String type;

  @Inject
  public InventoryV2Action(
      AppConfig cfg,
      ResourceManager resourceManager) {
    this.cfg = cfg;
    this.resourceManager = resourceManager;
  }

  @Override
  public String execute() {
    List<Resource> resources;

    PublicationStatus parsedStatus =
        Optional.ofNullable(status)
            .flatMap(s -> {
              try {
                return Optional.of(PublicationStatus.valueOf(s.toUpperCase()));
              } catch (IllegalArgumentException e) {
                return Optional.empty();
              }
            })
            // the inventory is public: private and deleted resources are never listed
            .filter(s -> s == PublicationStatus.PUBLIC || s == PublicationStatus.REGISTERED)
            .orElse(null);

    boolean statusIsPresent = parsedStatus != null;

    resources = statusIsPresent ? resourceManager.list(parsedStatus) : resourceManager.listPublishedPublicVersions();

    if (StringUtils.isNotEmpty(type)) {
      resources = resources.stream()
          .filter(r -> filterByType(r, type))
          .collect(Collectors.toList());
    }

    if (!resources.isEmpty()) {
      populateInventory(resources);
    }
    return SUCCESS;
  }

  private boolean filterByType(Resource resource, String type) {
    String archiveType = resource.getCoreType();
    String dp = resource.getDataPackageIdentifier();
    String t = type.toLowerCase();

    return switch (t) {
      case "camtrap", "camtrapdp", "camtrap-dp" -> "camtrap-dp".equalsIgnoreCase(archiveType);
      case "coldp" -> "coldp".equalsIgnoreCase(archiveType);
      case "dwc-dp", "dwcdp" -> Constants.DWC_DP.equalsIgnoreCase(archiveType);
      case "dwca" -> dp == null && resource.getCoreRowType() != null;
      case "datapackage" -> dp != null;
      default -> false;
    };
  }

  @StrutsParameter
  public void setStatus(String status) {
    this.status = status;
  }

  @StrutsParameter
  public void setType(String type) {
    this.type = type;
  }

  @JSON(name = "resources")
  public List<DatasetItemV2> getInventory() {
    return inventory;
  }

  /**
   * Class representing dataset item returned in inventory response serialized into JSON.
   */
  @Setter
  public static class DatasetItemV2 {
    @Getter
    private String id;
    @Getter
    private String gbifKey;
    @Getter
    private String title;
    @Getter
    private ResourceFormatType format;
    @Getter
    private BigDecimal version;
    private Date lastPublished;
    @Getter
    private long records;
    @Getter
    private List<InventoryArchiveInfo> archive = new ArrayList<>();
    @Getter
    private List<InventoryMetadataInfo> metadata = new ArrayList<>();
    @Getter
    private Map<String, Object> additionalProperties = new HashMap<>();

    /**
     * @return the date the dataset was last published
     */
    @JSON(format = "yyyy-MM-dd")
    public Date getLastPublished() {
      return lastPublished;
    }
  }

  public enum ResourceFormatType {
    DWCA, METADATA, CAMTRAP_DP, COLDP, DWC_DP
  }

  public enum ArchiveFormatType {
    DWCA, CAMTRAP_DP, COLDP, DWC_DP
  }

  public enum MetadataFormatType {
    EML, FRICTIONLESS
  }

  @Setter
  @Getter
  @NoArgsConstructor
  @AllArgsConstructor
  public static class InventoryArchiveInfo {
    private ArchiveFormatType type;
    private String url;
  }

  @Setter
  @Getter
  @NoArgsConstructor
  @AllArgsConstructor
  public static class InventoryMetadataInfo {
    private MetadataFormatType type;
    private String url;
  }

  /**
   * Populate and set the list/inventory of DatasetItem from a list of registered resources.
   * Note a DatasetItem represents the last published version of a resource.
   *
   * @param resources list of registered resources
   */
  public void populateInventory(List<Resource> resources) {
    List<DatasetItemV2> items = new ArrayList<>();
    for (Resource r : resources) {
      // reconstruct the last published version of the resource
      BigDecimal version = r.getLastPublishedVersionsVersion();

      // skip resources that has never been published
      if (version == null) {
        continue;
      }

      try {
        DatasetItemV2 item = r.isDataPackage() ? convertToFrictionlessDatasetItem(r) : convertToDwcaDatasetItem(r);
        items.add(item);
      } catch (Exception e) {
        LOG.error("Failed to populate inventory. Resource {}, type {}", r.getShortname(), r.getCoreType());
      }
    }
    setInventory(items);
  }

  private DatasetItemV2 convertToDwcaDatasetItem(Resource r) {
    DatasetItemV2 item = new DatasetItemV2();

    BigDecimal version = r.getLastPublishedVersionsVersion();
    String shortname = r.getShortname();
    VersionHistory versionHistory = r.getLastPublishedVersion();
    DOI doi = Optional.ofNullable(versionHistory).map(VersionHistory::getDoi).orElse(null);
    File versionEmlFile = cfg.getDataDir().resourceEmlFile(shortname, version);
    UUID gbifKey = r.getKey();

    Resource lastPublished = ResourceUtils.reconstructVersion(
        version, shortname, r.getCoreType(), r.getDataPackageIdentifier(), doi, r.getOrganisation(),
        versionHistory, versionEmlFile, gbifKey
    );

    // populate DatasetItem representing last published version of the registered dataset
    item.setId(shortname);
    item.setTitle(StringUtils.trimToNull(lastPublished.getTitle()));
    item.setRecords(lastPublished.getRecordsPublished());
    item.setLastPublished(lastPublished.getLastPublished());
    Optional.of(lastPublished)
        .map(Resource::getKey)
        .map(UUID::toString)
        .ifPresent(item::setGbifKey);

    List<InventoryArchiveInfo> archives = new ArrayList<>();
    InventoryArchiveInfo archiveInfo = new InventoryArchiveInfo();
    if (!ResourceFormatType.METADATA.toString().equalsIgnoreCase(r.getCoreType())) {
      archiveInfo.setType(ArchiveFormatType.DWCA);
      archiveInfo.setUrl(cfg.getResourceArchiveUrl(shortname));
      archives.add(archiveInfo);
      item.setArchive(archives);
    }

    List<InventoryMetadataInfo> metadataList = new ArrayList<>();
    InventoryMetadataInfo metadata = new InventoryMetadataInfo();
    metadata.setType(MetadataFormatType.EML);
    metadata.setUrl(cfg.getResourceEmlUrl(shortname));
    metadataList.add(metadata);
    item.setMetadata(metadataList);

    item.setVersion(version);

    if (ResourceFormatType.METADATA.toString().equalsIgnoreCase(r.getCoreType())) {
      item.setFormat(ResourceFormatType.METADATA);
    } else if (!lastPublished.isDataPackage()) {
      item.setFormat(ResourceFormatType.DWCA);

      Map<String, Object> metrics = new HashMap<>();
      metrics.put("recordsByExtension", lastPublished.getRecordsByExtension());
      metrics.put("core", r.getCoreType());
      item.setAdditionalProperties(metrics);
    }

    return item;
  }

  private DatasetItemV2 convertToFrictionlessDatasetItem(Resource r) {
    DatasetItemV2 item = new DatasetItemV2();

    BigDecimal version = r.getLastPublishedVersionsVersion();
    String shortname = r.getShortname();
    VersionHistory versionHistory = r.getLastPublishedVersion();
    DOI doi = Optional.ofNullable(versionHistory).map(VersionHistory::getDoi).orElse(null);
    // DwC-DP versions are reconstructed from their EML, other data packages from their datapackage.json
    MetadataFiles metadataFiles = MetadataFiles.builder()
        .eml(cfg.getDataDir().resourceEmlFile(shortname, version))
        .datapackage(cfg.getDataDir().resourceDatapackageMetadataFile(shortname, r.getCoreType(), version))
        .build();
    UUID gbifKey = r.getKey();

    Resource lastPublished = ResourceUtils.reconstructVersion(
        version, shortname, r.getCoreType(), r.getDataPackageIdentifier(), doi, r.getOrganisation(),
        versionHistory, metadataFiles, gbifKey
    );

    // populate DatasetItem representing last published version of the registered dataset
    item.setId(shortname);
    item.setTitle(StringUtils.trimToNull(lastPublished.getTitle()));
    item.setRecords(lastPublished.getRecordsPublished());
    item.setLastPublished(lastPublished.getLastPublished());
    Optional.of(lastPublished)
        .map(Resource::getKey)
        .map(UUID::toString)
        .ifPresent(item::setGbifKey);

    List<InventoryArchiveInfo> archives = new ArrayList<>();
    InventoryArchiveInfo archiveInfo = new InventoryArchiveInfo();
    if (Constants.CAMTRAP_DP.equalsIgnoreCase(r.getCoreType())) {
      archiveInfo.setType(ArchiveFormatType.CAMTRAP_DP);
      archiveInfo.setUrl(cfg.getResourceArchiveUrl(shortname));
      archives.add(archiveInfo);
      item.setArchive(archives);
      item.setFormat(ResourceFormatType.CAMTRAP_DP);
    } else if (Constants.COL_DP.equalsIgnoreCase(r.getCoreType())) {
      archiveInfo.setType(ArchiveFormatType.COLDP);
      archiveInfo.setUrl(cfg.getResourceArchiveUrl(shortname));
      archives.add(archiveInfo);
      item.setArchive(archives);
      item.setFormat(ResourceFormatType.COLDP);
    } else if (Constants.DWC_DP.equalsIgnoreCase(r.getCoreType())) {
      archiveInfo.setType(ArchiveFormatType.DWC_DP);
      archiveInfo.setUrl(cfg.getResourceArchiveUrl(shortname));
      archives.add(archiveInfo);
      item.setArchive(archives);
      item.setFormat(ResourceFormatType.DWC_DP);
    } else {
      LOG.warn("Unsupported archive type {}", r.getCoreType());
    }

    // EML is the metadata of a DwC-DP resource, datapackage.json that of the other data packages
    List<InventoryMetadataInfo> metadataList = new ArrayList<>();
    InventoryMetadataInfo metadata = new InventoryMetadataInfo();
    if (Constants.DWC_DP.equalsIgnoreCase(r.getCoreType())) {
      metadata.setType(MetadataFormatType.EML);
      metadata.setUrl(cfg.getResourceEmlUrl(shortname));
    } else {
      metadata.setType(MetadataFormatType.FRICTIONLESS);
      metadata.setUrl(cfg.getResourceDataPackageMetadataUrl(shortname));
    }
    metadataList.add(metadata);
    item.setMetadata(metadataList);

    item.setVersion(version);

    Map<String, Object> metrics = new HashMap<>();
    metrics.put("recordsByTable", lastPublished.getRecordsByExtension());
    item.setAdditionalProperties(metrics);

    return item;
  }
}
