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
package org.gbif.ipt.service.manage.impl;

import org.gbif.ipt.action.BaseAction;
import org.gbif.ipt.action.manage.MetadataAction;
import org.gbif.ipt.config.AppConfig;
import org.gbif.ipt.config.DataDir;
import org.gbif.ipt.model.DataPackageFieldMapping;
import org.gbif.ipt.model.DataPackageMapping;
import org.gbif.ipt.model.DataPackageSchema;
import org.gbif.ipt.model.Extension;
import org.gbif.ipt.model.ExtensionMapping;
import org.gbif.ipt.model.FileSource;
import org.gbif.ipt.model.InferredCamtrapMetadata;
import org.gbif.ipt.model.InferredEmlMetadata;
import org.gbif.ipt.model.Resource;
import org.gbif.ipt.model.ResourceLoadNotice;
import org.gbif.ipt.model.Source;
import org.gbif.ipt.model.User;
import org.gbif.ipt.model.VersionHistory;
import org.gbif.ipt.model.voc.IdentifierStatus;
import org.gbif.ipt.service.InvalidConfigException;
import org.gbif.ipt.service.InvalidConfigException.TYPE;
import org.gbif.ipt.service.admin.DataPackageSchemaManager;
import org.gbif.ipt.service.admin.ExtensionManager;
import org.gbif.ipt.service.admin.RegistrationManager;
import org.gbif.ipt.service.manage.ResourceLoadCallbacks;
import org.gbif.ipt.service.manage.ResourceLoader;
import org.gbif.ipt.service.manage.ResourceMetadataLoader;
import org.gbif.ipt.service.manage.ResourcePersister;
import org.gbif.ipt.service.manage.ResourceTypeService;
import org.gbif.ipt.service.manage.ResourceVersioningService;
import org.gbif.ipt.struts2.SimpleTextProvider;
import org.gbif.ipt.utils.ActionLogger;
import org.gbif.ipt.utils.EmlUtils;
import org.gbif.metadata.eml.ipt.model.Eml;

import jakarta.inject.Inject;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import javax.annotation.Nullable;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jsoup.Jsoup;

import static org.gbif.ipt.config.Constants.CAMTRAP_DP;

/**
 * Reads a complete {@link Resource} (config, EML/inferred metadata, sources, migrations) from its
 * resource directory on disk, applying the same fix-ups and pre-v2.2/v2.2.1 migration logic that
 * used to live directly in {@code ResourceManagerImpl}.
 * <p>
 * This class owns no in-memory index and does not decide when a resource is persisted; where the
 * original logic needed to sync EML fields or save the resource back to disk as a side effect of
 * loading (see {@link #backfillDataPackageMappingVersions}), those are delegated back to the owning manager
 * via the callbacks passed as arguments, to avoid this class depending on {@code ResourceManagerImpl}
 * directly.
 */
public class ResourceLoaderImpl implements ResourceLoader {

  private static final Logger LOG = LogManager.getLogger(ResourceLoaderImpl.class);

  private final AppConfig cfg;
  private final DataDir dataDir;
  private final ExtensionManager extensionManager;
  private final DataPackageSchemaManager schemaManager;
  private final ResourceTypeService resourceTypeService;
  private final ResourceVersioningService resourceVersioningService;
  private final ResourceMetadataLoader resourceMetadataLoader;
  private final SimpleTextProvider textProvider;
  private final RegistrationManager registrationManager;
  private final ResourcePersister resourcePersister;

  @Inject
  public ResourceLoaderImpl(
      AppConfig cfg,
      DataDir dataDir,
      ExtensionManager extensionManager,
      DataPackageSchemaManager schemaManager,
      ResourceTypeService resourceTypeService,
      ResourceVersioningService resourceVersioningService,
      ResourceMetadataLoader resourceMetadataLoader,
      SimpleTextProvider textProvider,
      RegistrationManager registrationManager,
      ResourcePersister resourcePersister) {
    this.dataDir = dataDir;
    this.cfg = cfg;
    this.extensionManager = extensionManager;
    this.schemaManager = schemaManager;
    this.resourceTypeService = resourceTypeService;
    this.resourceVersioningService = resourceVersioningService;
    this.resourceMetadataLoader = resourceMetadataLoader;
    this.textProvider = textProvider;
    this.registrationManager = registrationManager;
    this.resourcePersister = resourcePersister;
  }

  /**
   * Calls {@link #load(File, User, ActionLogger, ResourceLoadCallbacks)}, inserting a new instance of ActionLogger.
   *
   * @param resourceDir resource directory
   * @param creator     User that created resource (only used to populate creator when missing)
   * @param callbacks   additional callbacks
   * @return loaded Resource
   */
  @Override
  public Resource load(File resourceDir, @Nullable User creator, ResourceLoadCallbacks callbacks) {
    return load(resourceDir, creator,
        new ActionLogger(LOG, new BaseAction(textProvider, cfg, registrationManager)), callbacks);
  }

  /**
   * Reads a complete resource configuration (resource config & eml) from the resource config folder
   * and returns the Resource instance for the internal in memory cache.
   */
  @Override
  public Resource load(
      File resourceDir,
      @Nullable User creator,
      ActionLogger alog,
      ResourceLoadCallbacks callbacks) throws InvalidConfigException {
    if (resourceDir.exists()) {
      // load full configuration from resource.xml and eml.xml files
      String shortname = resourceDir.getName();
      try {
        File cfgFile = dataDir.resourceFile(shortname);
        Resource resource = readResourceConfig(cfgFile);

        // a resource can't be used without the extensions it maps to: install missing ones from the registry, then
        // read the configuration again so the mappings get them
        List<String> installedRowTypes = installMissingExtensions(resource, shortname, alog);
        if (!installedRowTypes.isEmpty()) {
          resource = readResourceConfig(cfgFile);
          for (String rowType : installedRowTypes) {
            resource.addLoadNotice(new ResourceLoadNotice(ResourceLoadNotice.Type.EXTENSION_INSTALLED, rowType));
          }
        }

        // same for the data package type: without it, the mappings lose their type, show nowhere, and the next save
        // removes it from resource.xml for good
        if (installMissingDataPackageType(resource, shortname, alog)) {
          List<ResourceLoadNotice> notices = resource.getLoadNotices();
          resource = readResourceConfig(cfgFile);
          notices.forEach(resource::addLoadNotice);
          resource.addLoadNotice(new ResourceLoadNotice(
              ResourceLoadNotice.Type.DATA_PACKAGE_TYPE_INSTALLED, resource.getDataPackageIdentifier()));
        }

        // populate a missing creator - it cannot be null! (this fixes issue #1309)
        if (creator != null && resource.getCreator() == null) {
          resource.setCreator(creator);
          LOG.warn("On load, populated missing creator for resource: {}", shortname);
        }

        // non-existing users end up being a NULL in the set, so remove them
        // shouldn't really happen - but people can even manually cause a mess
        resource.getManagers().remove(null);

        // 1. Non-existent Extension ends up being NULL
        // E.g., a user is trying to import a resource from one IPT to another without all required extensions installed.
        // 2. Auto-generating IDs are only available for Taxon core extension since IPT v2.1,
        // therefore, if a non-Taxon core extension is using auto-generated IDs, the coreID is set to No ID (-99)
        for (ExtensionMapping ext : resource.getMappings()) {
          Extension x = ext.getExtension();
          if (x == null) {
            alog.warn("manage.resource.create.extension.null", new String[]{ext.getExtensionVerbatim()});
            throw new InvalidConfigException(TYPE.INVALID_EXTENSION,
                "Resource references non-existent extension " + ext.getExtensionVerbatim());
          } else if (extensionManager.get(x.getRowType()) == null) {
            alog.warn("manage.resource.create.rowType.null", new String[]{x.getRowType()});
            throw new InvalidConfigException(TYPE.INVALID_EXTENSION,
                "Resource references non-installed extension " + x.getRowType());
          }
          // is the ExtensionMapping of core type, not taxon core type, and uses a coreIdColumn mapping?
          if (ext.isCore() && !ext.isTaxonCore() && ext.getIdColumn() != null) {
            if (ext.getIdColumn().equals(ExtensionMapping.IDGEN_LINE_NUMBER) || ext.getIdColumn()
                .equals(ExtensionMapping.IDGEN_UUID)) {
              ext.setIdColumn(ExtensionMapping.NO_ID);
            }
          }
        }

        // shortname persists as folder name, so xstream doesn't handle this:
        resource.setShortname(shortname);

        // infer coreType if null
        if (resource.getCoreType() == null) {
          resourceTypeService.inferCoreType(resource);
        }

        // standardize subtype if not null
        if (resource.getSubtype() != null) {
          resourceTypeService.standardizeSubtype(resource);
        }

        // add proper source file pointer
        for (Source src : resource.getSources()) {
          checkSourceName(src);
          src.setResource(resource);
          src.setProcessing(false);
          if (src instanceof FileSource frSrc) {
            frSrc.setFile(dataDir.sourceFile(resource, frSrc));
          }
        }
        // mappings saved with their own copy of a replaced source, which has no file, use the resource's source again
        resource.linkMappingSources();
        // a mapping can also have a source that isn't in the resource's sources: its file is there too, whatever
        // resource.xml says
        List<Source> mappingSources = new ArrayList<>();
        resource.getMappings().forEach(m -> mappingSources.add(m.getSource()));
        resource.getDataPackageMappings().forEach(m -> mappingSources.add(m.getSource()));
        for (Source src : mappingSources) {
          if (src != null) {
            checkSourceName(src);
          }
          if (src instanceof FileSource frSrc) {
            frSrc.setFile(dataDir.sourceFile(resource, frSrc));
          }
        }

        // pre v2.2 resources: set IdentifierStatus if null
        if (resource.getIdentifierStatus() == null) {
          resource.setIdentifierStatus(IdentifierStatus.UNRESERVED);
        }

        // load metadata (this must be done before trying to convert version below)
        resourceMetadataLoader.loadMetadata(resource);

        // load inferred metadata
        loadInferredMetadata(resource);

        // pre v2.2 resources: convert resource version from integer to major_version.minor_version style
        // also convert/rename eml, rtf, and dwca versioned files also
        if (!resource.isDataPackage()) {
          BigDecimal converted = resourceVersioningService.convertVersion(resource);
          if (converted != null) {
            resourceVersioningService.updateResourceVersion(resource, resource.getMetadataVersion(), converted);
          }
        }

        // pre v2.2 resources: construct a VersionHistory for last published version (if appropriate)
        VersionHistory history = resourceVersioningService.constructVersionHistoryForLastPublishedVersion(resource);
        if (history != null) {
          resource.addVersionHistory(history);
        }

        if (!resource.isDataPackage()) {
          // pre v2.2.1 resources: rename dwca.zip to dwca-18.0.zip (where 18.0 is the last published version for example)
          if (resource.getLastPublishedVersionsVersion() != null) {
            resourceVersioningService.renameDwcaToIncludeVersion(resource, resource.getLastPublishedVersionsVersion());
          }

          // update EML with the latest resource basics (version and GUID)
          callbacks.syncEml(resource);

          // IPT 3.3.5 resources: restore license link stripped by the HTML sanitizer (#3175)
          if (restoreStrippedLicenseLink(resource.getEml())) {
            EmlUtils.writeWithLocale(dataDir.resourceEmlFile(shortname), resource, Locale.US);
            LOG.info("Restored license link in intellectual rights of resource {}", shortname);
          }
        }

        // resources created from a DwC-A: drop the core ID term the import added to extensions without it (#3379)
        if (!resource.isDataPackage() && removeUndefinedCoreIdTerms(resource)) {
          try {
            callbacks.save(resource);
          } catch (Exception e) {
            // the resource still loads, the cleanup is repeated on the next start
            LOG.warn("Could not save resource {} after removing core ID terms from its mappings", shortname, e);
          }
        }

        // terms the installed extensions don't define, e.g. removed in a newer version: the publisher's to fix (#3382)
        if (!resource.isDataPackage()) {
          logUndefinedTerms(resource);
        }

        // clean up data package mappings (remove dangling field mappings)
        // backfill data package version if not set
        if (resource.isDataPackage()) {
          if (normalizeDataPackageIdentifier(resource, schemaManager)) {
            callbacks.save(resource);
          }
          cleanUpDataPackageMappings(resource);
          // tables and fields the installed schema doesn't define, e.g. renamed in a newer version (#3384)
          logUnresolvedDataPackageFields(resource);
          if (backfillDataPackageMappingVersions(resource, schemaManager)) {
            callbacks.save(resource);
          }
        }

        // DwC-DP resources: rename versioned EML files wrongly converted by older IPT versions, e.g. eml-9.0.xml -> eml-9.xml
        if (resource.isDwcDp()) {
          resourceVersioningService.restoreDwcDpVersionedEmlFiles(resource);
        }

        LOG.debug("Read resource configuration for {}", shortname);
        return resource;
      } catch (Exception e) {
        LOG.error("Cannot read resource configuration for {}", shortname, e);
        // keep the type and the cause, ResourceManagerImpl lists the reason of a failed load for admins
        TYPE type = e instanceof InvalidConfigException ice ? ice.getType() : TYPE.RESOURCE_CONFIG;
        throw new InvalidConfigException(type,
            "Cannot read resource configuration for " + shortname + ": " + e.getMessage(), e);
      }
    }
    return null;
  }

  /**
   * The name is part of the names of the source's files. {@link Source#setName} cleans it up, but it's read from
   * resource.xml as it is there, and the file can come from an uploaded archive.
   */
  private static void checkSourceName(Source source) {
    if (StringUtils.containsAny(source.getName(), '/', '\\')) {
      throw new InvalidConfigException(TYPE.RESOURCE_CONFIG,
          "The name of a source can't contain a path: " + source.getName());
    }
  }

  private Resource readResourceConfig(File cfgFile) throws IOException {
    try (InputStream input = new FileInputStream(cfgFile)) {
      return resourcePersister.load(input);
    }
  }

  /**
   * Removes the core ID term from extension mappings whose extension doesn't define it. Creating a resource from a
   * DwC-A added it to every extension mapping, reading the extension's coreId column (#1229, #3379), e.g. occurrenceID
   * to Multimedia. Only that mapping is removed: the term on the coreId column; any other term the extension doesn't
   * have (e.g. one removed in a newer extension version) is the publisher's and stays.
   *
   * @return true if a mapping was removed
   */
  static boolean removeUndefinedCoreIdTerms(Resource resource) {
    String coreRowType = resource.getCoreRowType();
    if (coreRowType == null || !AppConfig.isCore(coreRowType)) {
      return false;
    }
    String coreIdTerm = AppConfig.coreIdTerm(coreRowType);
    boolean removed = false;
    for (ExtensionMapping mapping : resource.getMappings()) {
      // the core mapping defines the term, so it's skipped here too
      if (mapping.getExtension() == null || mapping.getIdColumn() == null
          || mapping.getExtension().getProperty(coreIdTerm) != null) {
        continue;
      }
      if (mapping.getFields().removeIf(f -> f.getTerm() != null
          && coreIdTerm.equals(f.getTerm().qualifiedName())
          && mapping.getIdColumn().equals(f.getIndex()))) {
        LOG.info("Removed {} from the {} mapping of resource {}, the extension doesn't define it", coreIdTerm,
            mapping.getExtension().getRowType(), resource.getShortname());
        removed = true;
      }
    }
    return removed;
  }

  /**
   * Logs one warning per extension mapping that maps terms its installed extension doesn't define, naming the
   * resource, the extension and the terms (#3382). The mappings are kept as they are.
   *
   * @return the number of mappings with undefined terms
   */
  static int logUndefinedTerms(Resource resource) {
    int count = 0;
    for (ExtensionMapping mapping : resource.getMappings()) {
      Extension extension = mapping.getExtension();
      if (extension == null) {
        continue;
      }
      List<String> undefined = mapping.getUndefinedFields().stream()
          .map(f -> f.getTerm().qualifiedName())
          .distinct()
          .toList();
      if (!undefined.isEmpty()) {
        LOG.warn("Resource {}: the {} mapping uses terms the installed extension doesn't define: {}",
            resource.getShortname(), extension.getRowType(), String.join(", ", undefined));
        count++;
      }
    }
    return count;
  }

  /**
   * Logs one warning per data package mapping whose table, or some of whose mapped fields, the installed schema doesn't
   * define, naming the resource, the mapping and the fields (#3384). The mappings are kept: the mapping page lets the
   * publisher review them.
   *
   * @return the number of mappings with an undefined table or undefined fields
   */
  static int logUnresolvedDataPackageFields(Resource resource) {
    int count = 0;
    for (DataPackageMapping mapping : resource.getDataPackageMappings()) {
      if (mapping.isTableSchemaMissing()) {
        LOG.warn("Resource {}: the {} mapping uses a table the installed schema doesn't define",
            resource.getShortname(), mapping.getLabel());
        count++;
        continue;
      }
      List<String> unresolved = mapping.getUnresolvedFieldNames();
      if (!unresolved.isEmpty()) {
        LOG.warn("Resource {}: the {} mapping uses fields the installed schema doesn't define: {}",
            resource.getShortname(), mapping.getLabel(), String.join(", ", unresolved));
        count++;
      }
    }
    return count;
  }

  /**
   * Installs the latest version of each extension the resource maps to that isn't installed, e.g. when the resource
   * was copied from another IPT.
   *
   * @return row types of the installed extensions
   * @throws InvalidConfigException if an extension isn't in the registry or can't be installed
   */
  private List<String> installMissingExtensions(Resource resource, String shortname, ActionLogger alog)
      throws InvalidConfigException {
    List<String> installed = new ArrayList<>();
    for (ExtensionMapping mapping : resource.getMappings()) {
      if (mapping.getExtension() != null) {
        continue;
      }
      String rowType = mapping.getExtensionVerbatim();
      if (rowType == null) {
        // no row type at all, nothing to install
        alog.warn("manage.resource.create.extension.null", new String[]{null});
        throw new InvalidConfigException(TYPE.INVALID_EXTENSION, "Resource has a mapping without an extension");
      }
      if (installed.contains(rowType)) {
        continue;
      }

      Extension extension;
      try {
        extension = extensionManager.installLatest(rowType);
      } catch (RuntimeException e) {
        // logged, not chained: the reason listed for admins is the root cause's message, which must name the extension
        LOG.error("Can't install extension {}", rowType, e);
        alog.warn("manage.resource.create.extension.null", new String[]{rowType});
        throw new InvalidConfigException(TYPE.INVALID_EXTENSION, "Resource references extension " + rowType
            + ", which isn't installed and couldn't be installed from the GBIF registry: " + e.getMessage());
      }
      if (extension == null) {
        alog.warn("manage.resource.create.extension.null", new String[]{rowType});
        throw new InvalidConfigException(TYPE.INVALID_EXTENSION, "Resource references extension " + rowType
            + ", which isn't installed and isn't in the GBIF registry");
      }
      LOG.info("Installed extension {}, resource {} maps to it", rowType, shortname);
      installed.add(rowType);
    }
    return installed;
  }

  /**
   * Installs the data package type of the resource from the registry if it isn't installed, e.g. because the registry
   * couldn't be reached on startup.
   *
   * @return true if the type was installed, false if it was already installed or the resource isn't a data package
   * @throws InvalidConfigException if the type isn't supported by the registry or can't be installed
   */
  private boolean installMissingDataPackageType(Resource resource, String shortname, ActionLogger alog)
      throws InvalidConfigException {
    String identifier = resource.getDataPackageIdentifier();
    if (identifier == null || schemaManager.get(identifier) != null) {
      return false;
    }

    DataPackageSchema schema;
    try {
      schema = schemaManager.installSupported(identifier);
    } catch (RuntimeException e) {
      // logged, not chained: the reason listed for admins is the root cause's message, which must name the type
      LOG.error("Can't install data package type {}", identifier, e);
      alog.warn("manage.resource.create.dataPackageType.null", new String[]{identifier});
      throw new InvalidConfigException(TYPE.INVALID_DATA_SCHEMA, "Resource uses data package type " + identifier
          + ", which isn't installed and couldn't be installed from the GBIF registry: " + e.getMessage());
    }
    if (schema == null) {
      alog.warn("manage.resource.create.dataPackageType.null", new String[]{identifier});
      throw new InvalidConfigException(TYPE.INVALID_DATA_SCHEMA, "Resource uses data package type " + identifier
          + ", which isn't installed and isn't supported by the GBIF registry");
    }
    LOG.info("Installed data package type {}, resource {} uses it", identifier, shortname);
    return true;
  }

  @Override
  public void checkDataPackageTypeInstalled(Resource resource, ActionLogger alog) throws InvalidConfigException {
    if (!resource.isDataPackage()) {
      return;
    }

    // the identifier of a type that isn't installed is kept, but the mappings lose their schema on load
    boolean typeInstalled = schemaManager.get(resource.getDataPackageIdentifier()) != null;
    if (!typeInstalled || resource.hasDataPackageMappingWithoutSchema()) {
      alog.warn("manage.resource.create.dataPackageType.null", new String[]{resource.getDataPackageIdentifier()});
      throw new InvalidConfigException(TYPE.INVALID_DATA_SCHEMA, "Resource references non-installed data package type");
    }
  }

  /**
   * Loads a resource's inferred metadata from the XML file located inside its resource directory.
   * If no inferredMetadata.xml file was found, the resource is loaded with an empty InferredMetadata instance.
   *
   * @param resource resource
   */
  public void loadInferredMetadata(Resource resource) {
    File inferredMetadataFile = dataDir.resourceInferredMetadataFile(resource.getShortname());

    // DwC-DP metadata is EML, so its inferred metadata is too
    if (resource.isDataPackage() && !resource.isDwcDp()) {
      // skip other data packages: metadata is inferred only for Camtrap DP
      if (!CAMTRAP_DP.equals(resource.getCoreType())) {
        return;
      }

      // no metadata file found - initialize with an empty object
      if (!inferredMetadataFile.exists()) {
        resource.setInferredMetadata(new InferredCamtrapMetadata());
        return;
      }

      // otherwise read the metadata file
      try (InputStream input = Files.newInputStream(inferredMetadataFile.toPath())) {
        resource.setInferredMetadata(resourcePersister.loadInferredCamtrapMetadata(input));
      } catch (Exception e) {
        LOG.error("Cannot read inferred metadata file (Camtrap) for resource {}", resource.getShortname(), e);
        resource.setInferredMetadata(new InferredCamtrapMetadata());
      }
    } else {
      if (inferredMetadataFile == null || !inferredMetadataFile.exists()) {
        resource.setInferredMetadata(new InferredEmlMetadata());
        return;
      }

      try (InputStream input = Files.newInputStream(inferredMetadataFile.toPath())) {
        resource.setInferredMetadata(resourcePersister.loadInferredEmlMetadata(input));
      } catch (Exception e) {
        LOG.error("Cannot read inferred metadata file (EML) for resource {}", resource.getShortname(), e);
        resource.setInferredMetadata(new InferredEmlMetadata());
      }
    }
  }

  /**
   * Remove field mappings from mappings that do not reference any actual fields.
   * <ol>
   *   <li>Only an index is present, but references no field</li>
   *   <li>Both index and field are absent</li>
   * </ol>
   *
   * @param resource resource
   */
  private void cleanUpDataPackageMappings(Resource resource) {
    for (DataPackageMapping dpm : resource.getDataPackageMappings()) {
      dpm.getFields().removeIf(f -> onlyFieldIndexPresent(f) || emptyMapping(f));
    }
  }

  /**
   * In IPT 3.3.5 the HTML sanitizer treated the intellectual rights as plain text, stripping the license anchor
   * (e.g. "This work is licensed under a Creative Commons Attribution (CC-BY) 4.0 License:
   * http://creativecommons.org/licenses/by/4.0") so the license could no longer be recognized. If the intellectual
   * rights have no license anchor, but mention the URL or the name of one of the supported licenses, they are
   * replaced with that license's full text (including the anchor).
   *
   * @param eml EML
   * @return true if the intellectual rights were restored, false otherwise
   */
  static boolean restoreStrippedLicenseLink(Eml eml) {
    if (eml == null || StringUtils.isBlank(eml.getIntellectualRights()) || eml.parseLicenseUrl() != null) {
      return false;
    }

    // can be old-fashioned license, with version outside parenthesis
    String rightsText = StringUtils.normalizeSpace(Jsoup.parse(eml.getIntellectualRights()).text())
        .replace(") 4.0", " 4.0)");
    Properties licenseProperties = MetadataAction.licenseProperties();

    // URL first, as it is the most specific
    for (String prefix : new String[] {"license.url.", "license.name."}) {
      for (String key : licenseProperties.stringPropertyNames()) {
        String value = licenseProperties.getProperty(key);
        if (key.startsWith(prefix) && StringUtils.isNotBlank(value) && rightsText.contains(value)) {
          String licenseText = licenseProperties.getProperty("license.text." + key.substring(prefix.length()));
          if (StringUtils.isNotBlank(licenseText)) {
            eml.setIntellectualRights(licenseText);
            return true;
          }
        }
      }
    }
    return false;
  }

  /**
   * Sets the installed schema version on mappings stored before mappings had a version.
   *
   * @param resource data package resource
   * @param schemaManager data package schema manager
   * @return true if a mapping version was set
   */
  static boolean backfillDataPackageMappingVersions(Resource resource, DataPackageSchemaManager schemaManager) {
    List<DataPackageMapping> withoutVersion = resource.getDataPackageMappings().stream()
        .filter(mapping -> mapping.getVersion() == null)
        .toList();
    if (withoutVersion.isEmpty()) {
      return false;
    }

    String installedVersion = schemaManager.getVersion(resource.getDataPackageIdentifier());
    if (installedVersion == null) {
      LOG.error("No version for {} mappings of resource {}: schema {} not installed", withoutVersion.size(),
          resource.getShortname(), resource.getDataPackageIdentifier());
      return false;
    }

    withoutVersion.forEach(mapping -> mapping.setVersion(installedVersion));
    return true;
  }

  /**
   * Sets the identifier of the installed schema as the resource's data package identifier, if it has another form of
   * it, e.g. https instead of http, or an alternative identifier. Its mappings refer to the installed schema, and
   * only mappings with the resource's data package identifier are used.
   *
   * @param resource data package resource
   * @param schemaManager data package schema manager
   * @return true if the identifier was changed
   */
  static boolean normalizeDataPackageIdentifier(Resource resource, DataPackageSchemaManager schemaManager) {
    String identifier = resource.getDataPackageIdentifier();
    DataPackageSchema installed = schemaManager.get(identifier);
    if (installed == null || installed.getIdentifier().equals(identifier)) {
      return false;
    }

    resource.setDataPackageIdentifier(installed.getIdentifier());
    LOG.warn("Changed data package identifier of resource {} from {} to {}", resource.getShortname(), identifier,
        installed.getIdentifier());
    return true;
  }

  private boolean onlyFieldIndexPresent(DataPackageFieldMapping dpfm) {
    return dpfm.getIndex() != null && dpfm.getField() == null && StringUtils.isEmpty(dpfm.getDefaultValue());
  }

  private boolean emptyMapping(DataPackageFieldMapping dpfm) {
    return dpfm.getIndex() == null && dpfm.getField() == null && StringUtils.isEmpty(dpfm.getDefaultValue());
  }
}
