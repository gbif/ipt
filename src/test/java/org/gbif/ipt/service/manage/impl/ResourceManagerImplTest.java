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

import org.gbif.api.model.common.DOI;
import org.gbif.dwc.Archive;
import org.gbif.dwc.DwcFiles;
import org.gbif.dwc.UnsupportedArchiveException;
import org.gbif.ipt.IptBaseTest;
import org.gbif.ipt.action.BaseAction;
import org.gbif.ipt.config.AppConfig;
import org.gbif.ipt.config.Constants;
import org.gbif.ipt.config.DataDir;
import org.gbif.ipt.config.JdbcSupport;
import org.gbif.ipt.config.TestBeanProvider;
import org.gbif.ipt.mock.MockAppConfig;
import org.gbif.ipt.mock.MockDataDir;
import org.gbif.ipt.mock.MockRegistryManager;
import org.gbif.ipt.model.Extension;
import org.gbif.ipt.model.ExtensionMapping;
import org.gbif.ipt.model.Ipt;
import org.gbif.ipt.model.Organisation;
import org.gbif.ipt.model.PhylogeneticTreeFile;
import org.gbif.ipt.model.PropertyMapping;
import org.gbif.ipt.model.RecordFilter;
import org.gbif.ipt.model.Resource;
import org.gbif.ipt.model.ResourceLoadFailure;
import org.gbif.ipt.model.ResourceSummaryView;
import org.gbif.ipt.model.Source;
import org.gbif.ipt.model.SqlSource;
import org.gbif.ipt.model.TextFileSource;
import org.gbif.ipt.model.User;
import org.gbif.ipt.model.User.Role;
import org.gbif.ipt.model.VersionHistory;
import org.gbif.ipt.model.converter.ConceptTermConverter;
import org.gbif.ipt.model.converter.DataPackageFieldConverter;
import org.gbif.ipt.model.converter.DataPackageIdentifierConverter;
import org.gbif.ipt.model.converter.ExtensionRowTypeConverter;
import org.gbif.ipt.model.converter.JdbcInfoConverter;
import org.gbif.ipt.model.converter.OrganisationKeyConverter;
import org.gbif.ipt.model.converter.PasswordEncrypter;
import org.gbif.ipt.model.converter.TableSchemaNameConverter;
import org.gbif.ipt.model.converter.UserEmailConverter;
import org.gbif.ipt.model.factory.ExtensionFactory;
import org.gbif.ipt.model.factory.ThesaurusHandlingRule;
import org.gbif.ipt.model.voc.IdentifierStatus;
import org.gbif.ipt.model.voc.PublicationMode;
import org.gbif.ipt.model.voc.PublicationStatus;
import org.gbif.ipt.service.ImportException;
import org.gbif.ipt.service.InvalidConfigException;
import org.gbif.ipt.service.InvalidFilenameException;
import org.gbif.ipt.service.admin.DataPackageSchemaManager;
import org.gbif.ipt.service.admin.ExtensionManager;
import org.gbif.ipt.service.admin.RegistrationManager;
import org.gbif.ipt.service.admin.UserAccountManager;
import org.gbif.ipt.service.admin.VocabulariesManager;
import org.gbif.ipt.service.admin.impl.ExtensionsHolder;
import org.gbif.ipt.service.admin.impl.RegistrationManagerImpl;
import org.gbif.ipt.service.admin.impl.UserAccountManagerImpl;
import org.gbif.ipt.service.admin.impl.VocabulariesManagerImpl;
import org.gbif.ipt.service.manage.MetadataReader;
import org.gbif.ipt.service.manage.PhylogeneticTreeManager;
import org.gbif.ipt.service.manage.ResourceImportService;
import org.gbif.ipt.service.manage.ResourceLoader;
import org.gbif.ipt.service.manage.ResourceManager;
import org.gbif.ipt.service.manage.ResourceMetadataLoader;
import org.gbif.ipt.service.manage.ResourcePersister;
import org.gbif.ipt.service.manage.ResourceTypeService;
import org.gbif.ipt.service.manage.ResourceVersioningService;
import org.gbif.ipt.service.manage.SourceManager;
import org.gbif.ipt.service.registry.RegistryManager;
import org.gbif.ipt.struts2.SimpleTextProvider;
import org.gbif.ipt.utils.ResourceUtils;
import org.gbif.metadata.eml.ipt.model.KeywordSet;
import org.gbif.utils.HttpClient;
import org.gbif.utils.file.CompressionUtil;
import org.gbif.utils.file.FileUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.nio.file.Files;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.xml.parsers.SAXParserFactory;
import jakarta.inject.Provider;

import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.AssertionFailureBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class ResourceManagerImplTest extends IptBaseTest {

  // Mock classes
  private final AppConfig mockAppConfig = MockAppConfig.buildMock();
  private final UserAccountManager mockUserAccountManager = mock(UserAccountManager.class);
  private final UserEmailConverter mockEmailConverter = new UserEmailConverter(mockUserAccountManager);
  private final RegistrationManager mockRegistrationManager = mock(RegistrationManager.class);
  private final OrganisationKeyConverter mockOrganisationKeyConverter = new OrganisationKeyConverter(mockRegistrationManager);
  private final SourceManager mockSourceManager = mock(SourceManager.class);
  private final RegistryManager mockRegistryManager = MockRegistryManager.buildMock();
  private final VocabulariesManager mockVocabulariesManager = mock(VocabulariesManager.class);
  private final SimpleTextProvider mockSimpleTextProvider = mock(SimpleTextProvider.class);

  private final DataDir mockedDataDir = MockDataDir.buildMock();
  private final PhylogeneticTreeManager phylogeneticTreeManager = new PhylogeneticTreeManagerImpl(mockedDataDir);
  private final BaseAction baseAction = new BaseAction(mockSimpleTextProvider, mockAppConfig, mockRegistrationManager);

  private User creator;
  private JdbcSupport support;

  @TempDir
  File resourceDir;
  @TempDir
  File tmpDataDir;

  private static final String DATASET_TYPE_OCCURRENCE_IDENTIFIER = "occurrence";
  private static final String DATASET_SUBTYPE_SPECIMEN_IDENTIFIER = "specimen";
  private static final String RESOURCE_SHORTNAME = "res2";

  @BeforeEach
  public void setup() throws Exception {
    // create user.
    creator = new User();
    creator.setFirstname("Leonardo");
    creator.setLastname("Pisano");
    creator.setEmail("fi@liberabaci.com");
    creator.setLastLoginToNow();
    creator.setRole(Role.Manager);
    creator.setPassword("011235813");

    Resource resource = new Resource();
    resource.setShortname(RESOURCE_SHORTNAME);

    // tmp directory
    when(mockedDataDir.tmpDir()).thenReturn(tmpDataDir);

    Organisation organisation = new Organisation();
    organisation.setKey("f9b67ad0-9c9b-11d9-b9db-b8a03c50a862");
    organisation.setName("Academy of Natural Sciences");

    Ipt ipt = new Ipt();
    ipt.setKey("27c24cba-13c5-47d1-96a1-16abd8f11437");
    ipt.setName("Test IPT");
  }

  public ResourceManagerImpl getResourceManagerImpl() throws Exception {
    // mock creation of datasetSubtypes Map, with 2 occurrence subtypes, and 6 checklist subtypes
    Map<String, String> datasetSubtypes = new LinkedHashMap<>();
    datasetSubtypes.put("", "Select a subtype");
    datasetSubtypes.put("taxonomicAuthority", "Taxonomic Authority");
    datasetSubtypes.put("nomenclatorAuthority", "Nomenclator Authority");
    datasetSubtypes.put("inventoryThematic", "Inventory Thematic");
    datasetSubtypes.put("inventoryRegional", "Inventory Regional");
    datasetSubtypes.put("globalSpeciesDataset", "Global Species Dataset");
    datasetSubtypes.put("derivedFromOccurrence", "Derived from Occurrence");
    datasetSubtypes.put(DATASET_SUBTYPE_SPECIMEN_IDENTIFIER, "Specimen");
    datasetSubtypes.put("observation", "Observation");
    // mock getting the vocabulary
    when(mockVocabulariesManager.getI18nVocab(anyString(), anyString(), anyBoolean())).thenReturn(datasetSubtypes);

    // mock the cfg
    when(mockAppConfig.getBaseUrl()).thenReturn("http://localhost:7001/ipt");
    // mock resource link used as EML GUID
    when(mockAppConfig.getResourceGuid("bees")).thenReturn("http://localhost:7001/ipt/resource?id=bees");
    when(mockAppConfig.getResourceGuid("res2")).thenReturn("http://localhost:7001/ipt/resource?id=res2");

    // construct ExtensionFactory using injected parameters
    HttpClient httpClient = TestBeanProvider.provideHttpClient();
    ThesaurusHandlingRule thesaurusRule = new ThesaurusHandlingRule(mock(VocabulariesManagerImpl.class));
    SAXParserFactory saxf = TestBeanProvider.provideNsAwareSaxParserFactory();
    ExtensionFactory extensionFactory = new ExtensionFactory(thesaurusRule, saxf, httpClient);
    support = TestBeanProvider.provideJdbcSupport();
    PasswordEncrypter passwordEncrypter = new PasswordEncrypter(TestBeanProvider.providePasswordEncryption());
    JdbcInfoConverter jdbcConverter = new JdbcInfoConverter(support);

    // construct occurrence core Extension
    InputStream occurrenceCoreIs = ResourceManagerImplTest.class.getResourceAsStream("/extensions/dwc_occurrence.xml");
    Extension occurrenceCore = extensionFactory.build(occurrenceCoreIs);

    // construct occurrence core Extension
    InputStream eventCoreIs = ResourceManagerImplTest.class.getResourceAsStream("/extensions/dwc_event_2015-04-24.xml");
    Extension eventCore = extensionFactory.build(eventCoreIs);

    // construct simple images extension
    InputStream simpleImageIs = ResourceManagerImplTest.class.getResourceAsStream("/extensions/simple_image.xml");
    Extension simpleImage = extensionFactory.build(simpleImageIs);

    ExtensionManager extensionManager = mock(ExtensionManager.class);
    ExtensionsHolder extensionsHolder = mock(ExtensionsHolder.class);
    DataPackageSchemaManager mockSchemaManager = mock(DataPackageSchemaManager.class);

    // mock ExtensionManager returning different Extensions
    when(extensionManager.get("http://rs.tdwg.org/dwc/terms/Occurrence"))
        .thenReturn(occurrenceCore);
    when(extensionManager.get("http://rs.tdwg.org/dwc/terms/Event"))
        .thenReturn(eventCore);
    when(extensionManager.get("http://rs.tdwg.org/dwc/xsd/simpledarwincore/SimpleDarwinRecord"))
        .thenReturn(occurrenceCore);
    when(extensionManager.get("http://rs.gbif.org/terms/1.0/Image"))
        .thenReturn(simpleImage);
    when(extensionManager.list())
        .thenReturn(List.of(occurrenceCore, eventCore, simpleImage));

    when(extensionsHolder.getExtensionsByRowtype()).thenReturn(
        Map.ofEntries(
            Map.entry("http://rs.tdwg.org/dwc/terms/Occurrence", occurrenceCore),
            Map.entry("http://rs.tdwg.org/dwc/terms/Event", eventCore),
            Map.entry("http://rs.tdwg.org/dwc/xsd/simpledarwincore/SimpleDarwinRecord", occurrenceCore),
            Map.entry("http://rs.gbif.org/terms/1.0/Image", simpleImage)));

    ExtensionRowTypeConverter extensionRowTypeConverter = new ExtensionRowTypeConverter(extensionsHolder);
    ConceptTermConverter conceptTermConverter = new ConceptTermConverter(extensionRowTypeConverter);

    ResourceConvertersManager mockResourceConvertersManager = new ResourceConvertersManager(
        mockEmailConverter,
        mockOrganisationKeyConverter,
        extensionRowTypeConverter,
        conceptTermConverter,
        mock(DataPackageIdentifierConverter.class),
        mock(TableSchemaNameConverter.class),
        mock(DataPackageFieldConverter.class),
        jdbcConverter);

    ResourceVersioningService resourceVersioningService = new ResourceVersioningServiceImpl(mockedDataDir);
    ResourceTypeService resourceTypeService = new ResourceTypeServiceImpl(mockVocabulariesManager);
    MetadataReader mockMetadataReader = mock(MetadataReader.class);
    ResourceMetadataLoader resourceMetadataLoader = new ResourceMetadataLoaderImpl(mockedDataDir, mockMetadataReader);

    // a reference to the resource manager, the manager is created in the end
    AtomicReference<ResourceManager> resourceManagerRef = new AtomicReference<>();

    Provider<ResourceManager> resourceManagerProvider = mock(Provider.class);
    when(resourceManagerProvider.get()).thenAnswer(invocation -> resourceManagerRef.get());

    ResourceImportService mockResourceImportService = new ResourceImportServiceImpl(
        mockedDataDir,
        mockSourceManager,
        extensionManager,
        mockSchemaManager,
        mockMetadataReader,
        resourceManagerProvider,
        phylogeneticTreeManager);

    // mock finding dwca.zip file that does not exist
    when(mockedDataDir.resourceDwcaFile(anyString())).thenReturn(new File("dwca.zip"));

    ResourcePersister resourcePersister = new XStreamResourcePersister(mockResourceConvertersManager, passwordEncrypter);

    ResourceLoader resourceLoader = new ResourceLoaderImpl(
        mockAppConfig,
        mockedDataDir,
        extensionManager,
        mockSchemaManager,
        resourceTypeService,
        resourceVersioningService,
        resourceMetadataLoader,
        mockSimpleTextProvider,
        mockRegistrationManager,
        resourcePersister);

    ResourceManagerImpl resourceManager = new ResourceManagerImpl(
        mockAppConfig,
        mockedDataDir,
        mockRegistryManager,
        mockMetadataReader,
        mockResourceImportService,
        resourceLoader,
        resourcePersister);

    resourceManagerRef.set(resourceManager);

    return resourceManager;
  }

  /**
   * test resource creation from a zipped resource folder.
   */
  @Test
  public void testCreateFromZippedFile() throws Exception {
    // retrieve sample zipped resource folder
    File resourceXML = FileUtils.getClasspathFile("resources/res1/resource.xml");
    // mock finding resource.xml file
    when(mockedDataDir.resourceFile(anyString())).thenReturn(resourceXML);

    // retrieve sample zipped resource folder
    File emlXML = FileUtils.getClasspathFile("resources/res1/eml.xml");
    // mock finding eml.xml file
    when(mockedDataDir.resourceEmlFile(anyString())).thenReturn(emlXML);

    // mock finding inferredMetadata.xml file
    when(mockedDataDir.resourceInferredMetadataFile(anyString())).thenReturn(new File(DataDir.INFERRED_METADATA_FILENAME));

    when(mockedDataDir.dataFile(DataDir.RESOURCES_DIR)).thenReturn(resourceDir);

    // create instance of manager
    ResourceManager resourceManager = getResourceManagerImpl();

    // retrieve sample zipped resource folder
    File zippedResourceFolder = FileUtils.getClasspathFile("resources/res1.zip");

    // create a new resource.
    resourceManager.create("res1", null, zippedResourceFolder, creator, baseAction);

    // test if new resource was added to the resources list.
    assertEquals(1, resourceManager.list().size());

    // get added resource.
    Resource res = resourceManager.get("res1");

    // test if resource was added correctly.
    assertEquals("res1", res.getShortname());
    assertEquals(creator, res.getCreator());
    assertEquals(creator, res.getModifier());

    // test if resource.xml was created.
    assertTrue(mockedDataDir.resourceFile("res1").exists());

    // properties that get preserved
    // there is 1 source file
    assertEquals(1, res.getSources().size());
    assertEquals("occurrence", res.getSources().get(0).getName());
    assertEquals(18, res.getSource("occurrence").getColumns());
    assertEquals(1, ((TextFileSource) res.getSource("occurrence")).getIgnoreHeaderLines());
    assertEquals(15, ((TextFileSource) res.getSource("occurrence")).getRows());

    // there is 1 mapping
    assertEquals(1, res.getMappings().size());
    assertEquals("occurrence", res.getMappings().get(0).getSource().getName());
    assertEquals(Constants.DWC_ROWTYPE_OCCURRENCE, res.getMappings().get(0).getExtension().getRowType());
    assertEquals(4, res.getMappings().get(0).getFields().size());
    assertEquals(0, res.getMappings().get(0).getIdColumn().intValue());

    // properties that get reset
    assertEquals(Constants.INITIAL_RESOURCE_VERSION, res.getEmlVersion());
    // the resource shouldn't be registered
    assertFalse(res.isRegistered());
    // the resource shouldn't have any managers
    assertEquals(0, res.getManagers().size());
    // the resource shouldn't have a last published date
    assertNull(res.getLastPublished());
    // the resource shouldn't be registered (no org, no key)
    assertNull(res.getKey());
    assertNull(res.getOrganisation());
    // the status should be private
    assertEquals(PublicationStatus.PRIVATE, res.getStatus());
    // the resource should have a created date
    assertNotNull(res.getCreated());
    // the record count is 0
    assertEquals(0, res.getRecordsPublished());
    // the DOI was reset
    assertNull(res.getDoi());
    assertEquals(IdentifierStatus.UNRESERVED, res.getIdentifierStatus());
    assertNull(res.getDoiOrganisationKey());
    // the change summary was reset
    assertNull(res.getChangeSummary());
    // the VersionHistory was cleared
    assertEquals(0, res.getVersionHistory().size());
    // the auto-publication was reset
    assertEquals(PublicationMode.AUTO_PUBLISH_OFF, res.getPublicationMode());
    assertNull(res.getUpdateFrequency());
    assertNull(res.getNextPublished());
    // the other last modified dates were also reset
    assertNotNull(res.getMetadataModified());
    assertNotNull(res.getMappingsModified());
    assertNotNull(res.getSourcesModified());

    // eml properties loaded from eml.xml
    assertEquals("TEST RESOURCE", res.getEml().getTitle());
    assertEquals("<para>Test description</para>", res.getEml().getDescription());
    assertEquals(Constants.INITIAL_RESOURCE_VERSION, res.getEml().getEmlVersion());
  }

  /**
   * test resource creation from a single DwC-A zipped file.
   */
  @Test
  public void testCreateFromSingleZippedFile() throws Exception {

    // create instance of manager
    ResourceManager resourceManager = getResourceManagerImpl();

    // retrieve sample DwC-A file
    File dwca = FileUtils.getClasspathFile("resources/occurrence2.txt.zip");

    // create copy of DwC-A file in tmp dir, used to mock saving source resource filesource
    File tmpDir = FileUtils.createTempDir();
    List<File> files = CompressionUtil.decompressFile(tmpDir, dwca);
    File uncompressed = files.get(0);
    TextFileSource fileSource = new TextFileSource();
    fileSource.setFile(uncompressed);
    // it has 16 rows, plus 1 header line
    fileSource.setRows(16);
    fileSource.setIgnoreHeaderLines(1);
    fileSource.setEncoding("UTF-8");
    fileSource.setFieldsTerminatedByEscaped("/t");
    fileSource.setName("singleTxt");

    when(mockSourceManager.add(any(Resource.class), any(File.class), anyString())).thenReturn(fileSource);

    // create a new resource.
    resourceManager.create(RESOURCE_SHORTNAME, null, dwca, creator, baseAction);

    // test if new resource was added to the resources list.
    assertEquals(1, resourceManager.list().size());

    // get added resource.
    Resource res = resourceManager.get(RESOURCE_SHORTNAME);

    // test if resource was added correctly.
    assertEquals(RESOURCE_SHORTNAME, res.getShortname());
    assertEquals(creator, res.getCreator());
    assertEquals(creator, res.getModifier());

    // test if resource.xml was created.
    assertTrue(mockedDataDir.resourceFile(RESOURCE_SHORTNAME).exists());

    assertEquals(BigDecimal.valueOf(1.0), res.getEml().getEmlVersion());
    assertEquals(BigDecimal.valueOf(1.0), res.getEmlVersion());

    // note: source gets added to resource in sourceManager.add, and since we're mocking this call, we can't set source

    // there is 1 mapping
    assertEquals(1, res.getMappings().size());
    assertEquals("singletxt", res.getMappings().get(0).getSource().getName());
    assertEquals(Constants.DWC_ROWTYPE_OCCURRENCE, res.getMappings().get(0).getExtension().getRowType());
    assertEquals(23, res.getMappings().get(0).getFields().size());
    assertEquals(0, res.getMappings().get(0).getIdColumn().intValue());

    // there are no eml properties
    assertNull(res.getEml().getTitle());
    assertNull(res.getEml().getDescription());

    // properties that never get set on new resource creation

    // the resource shouldn't be registered
    assertFalse(res.isRegistered());
    // the resource shouldn't have any managers
    assertEquals(0, res.getManagers().size());
    // the resource shouldn't have a last published date
    assertNull(res.getLastPublished());
    // the resource shouldn't be registered (no org, no key)
    assertNull(res.getKey());
    assertNull(res.getOrganisation());
    // the status should be private
    assertEquals(PublicationStatus.PRIVATE, res.getStatus());
    // the resource should have a created date
    assertNotNull(res.getCreated());
    // the num rowIterator published is 0
    assertEquals(0, res.getRecordsPublished());
  }

  /**
   * test resource creation from a DwC-A zipped file, with a phylogenetic tree file at the root of the archive.
   */
  @Test
  public void testCreateFromZippedFileWithPhylogeneticTree() throws Exception {
    ResourceManager resourceManager = getResourceManagerImpl();

    // DwC-A with a single occurrence data file, plus a tree file
    File tmpDir = FileUtils.createTempDir();
    File uncompressed = CompressionUtil.decompressFile(tmpDir, FileUtils.getClasspathFile("resources/occurrence2.txt.zip")).get(0);
    File dwca = new File(FileUtils.createTempDir(), "dwca-with-tree.zip");
    try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(dwca))) {
      zos.putNextEntry(new ZipEntry(uncompressed.getName()));
      Files.copy(uncompressed.toPath(), zos);
      zos.closeEntry();
      zos.putNextEntry(new ZipEntry("tree.nwk"));
      zos.write("((A,B),C);".getBytes(StandardCharsets.UTF_8));
      zos.closeEntry();
      // invalid trees are skipped
      zos.putNextEntry(new ZipEntry("broken.nwk"));
      zos.write("(A:0.1,B:1.884795486e_05);".getBytes(StandardCharsets.UTF_8));
      zos.closeEntry();
    }

    TextFileSource fileSource = new TextFileSource();
    fileSource.setFile(uncompressed);
    fileSource.setName("singleTxt");
    when(mockSourceManager.add(any(Resource.class), any(File.class), anyString())).thenReturn(fileSource);

    resourceManager.create(RESOURCE_SHORTNAME, null, dwca, creator, baseAction);

    Resource res = resourceManager.get(RESOURCE_SHORTNAME);
    List<PhylogeneticTreeFile> trees = phylogeneticTreeManager.list(res);
    assertEquals(1, trees.size());
    assertEquals("tree.nwk", trees.get(0).getName());
    assertEquals("((A,B),C);",
        Files.readString(phylogeneticTreeManager.get(res, "tree.nwk").toPath(), StandardCharsets.UTF_8));
  }

  /**
   * test resource creation from a single DwC-A zipped file, having no rowType. The rowType is determined by the
   * identifier term (e.g. rowType dwc:Occurrence corresponds to the existence of term occurrenceID).
   */
  @Test
  public void testCreateFromSingleZippedFileWithNoRowType() throws Exception {
    // create instance of manager
    ResourceManager resourceManager = getResourceManagerImpl();
    // retrieve sample DwC-A file
    File dwca = FileUtils.getClasspathFile("resources/occurrence.txt.zip");
    // create a new resource.
    assertThrows(ImportException.class,
        () -> resourceManager.create(RESOURCE_SHORTNAME, null, dwca, creator, baseAction));
  }

  /**
   * A plain data file is imported like a gzipped one, as an archive of just that file.
   */
  @Test
  public void testCreateFromSinglePlainDataFile() throws Exception {
    ResourceManager resourceManager = getResourceManagerImpl();

    // the uploaded file, named like a temporary upload file: shortname + random number + uploaded name
    File tmpDir = FileUtils.createTempDir();
    File plain = CompressionUtil.ungzipFile(tmpDir, FileUtils.getClasspathFile("resources/occurrence2.txt.gz"), false).get(0);
    File uploaded = new File(tmpDir, "res-single-txt-1234occurrence2.txt");
    assertTrue(plain.renameTo(uploaded));

    TextFileSource fileSource = new TextFileSource();
    fileSource.setFile(uploaded);
    fileSource.setRows(16);
    fileSource.setIgnoreHeaderLines(1);
    fileSource.setEncoding("UTF-8");
    fileSource.setFieldsTerminatedByEscaped("/t");
    fileSource.setName("occurrence2");
    when(mockSourceManager.add(any(Resource.class), any(File.class), anyString())).thenReturn(fileSource);

    resourceManager.create("res-single-txt", null, uploaded, creator, baseAction);

    Resource res = resourceManager.get("res-single-txt");
    assertEquals("res-single-txt", res.getShortname());
    assertEquals(1, res.getMappings().size());
    // the source is named as the file was uploaded, not after the temporary file
    verify(mockSourceManager).add(any(Resource.class), argThat((File f) -> f.getName().equals("occurrence2.txt")), anyString());
  }

  @Test
  public void testUploadedName() {
    assertEquals("occurrence.txt", ResourceManagerImpl.uploadedName("res1", new File("res1-123456occurrence.txt")));
    assertEquals("occurrence.txt", ResourceManagerImpl.uploadedName("res1", new File("res1987occurrence.txt")));
    // not a temporary upload file
    assertEquals("occurrence.txt", ResourceManagerImpl.uploadedName("res1", new File("occurrence.txt")));
  }

  /**
   * test resource creation from a single DwC-A gzipped file.
   */
  @Test
  public void testCreateFromSingleGzipFile() throws Exception {

    // create instance of manager
    ResourceManager resourceManager = getResourceManagerImpl();

    // retrieve sample gzip DwC-A file
    File dwca = FileUtils.getClasspathFile("resources/occurrence2.txt.gz");

    // create copy of DwC-A file in tmp dir, used to mock saving source resource filesource
    File tmpDir = FileUtils.createTempDir();
    List<File> files = CompressionUtil.ungzipFile(tmpDir, dwca, false);
    File uncompressed = files.get(0);
    TextFileSource fileSource = new TextFileSource();
    fileSource.setFile(uncompressed);
    // it has 16 rows, plus 1 header line
    fileSource.setRows(16);
    fileSource.setIgnoreHeaderLines(1);
    fileSource.setEncoding("UTF-8");
    fileSource.setFieldsTerminatedByEscaped("/t");
    fileSource.setName("singleTxt");

    when(mockSourceManager.add(any(Resource.class), any(File.class), anyString()))
        .thenReturn(fileSource);

    // create a new resource.
    resourceManager.create("res-single-gz", null, dwca, creator, baseAction);

    // test if new resource was added to the resource list.
    assertEquals(1, resourceManager.list().size());

    // get added resource.
    Resource res = resourceManager.get("res-single-gz");

    // test if resource was added correctly.
    assertEquals("res-single-gz", res.getShortname());
    assertEquals(creator, res.getCreator());
    assertEquals(creator, res.getModifier());

    // test if resource.xml was created.
    assertTrue(mockedDataDir.resourceFile("res-single-gz").exists());

    // note: source gets added to resource in sourceManager.add, and since we're mocking this call, we can't set source

    // there is 1 mapping
    assertEquals(1, res.getMappings().size());
    assertEquals("singletxt", res.getMappings().get(0).getSource().getName());
    assertEquals(Constants.DWC_ROWTYPE_OCCURRENCE, res.getMappings().get(0).getExtension().getRowType());
    assertEquals(23, res.getMappings().get(0).getFields().size());
    assertEquals(0, res.getMappings().get(0).getIdColumn().intValue());

    // there are no eml properties
    assertNull(res.getEml().getTitle());
    assertNull(res.getEml().getDescription());
  }

  /**
   * test resource (with extension) creation from a zipped resource folder.
   */
  @Test
  public void testCreateWithExtensionFromZippedFile() throws Exception {
    // retrieve sample zipped resource folder
    File resourceXML = FileUtils.getClasspathFile("resources/amphibians/resource.xml");
    // mock finding resource.xml file
    when(mockedDataDir.resourceFile(anyString())).thenReturn(resourceXML);

    // retrieve sample zipped resource folder
    File emlXML = FileUtils.getClasspathFile("resources/amphibians/eml.xml");
    // mock finding eml.xml file
    when(mockedDataDir.resourceEmlFile(anyString(), any(BigDecimal.class))).thenReturn(emlXML);

    // mock inferredMetadata.xml file
    when(mockedDataDir.resourceInferredMetadataFile(anyString())).thenReturn(new File(DataDir.INFERRED_METADATA_FILENAME));

    when(mockedDataDir.dataFile(DataDir.RESOURCES_DIR)).thenReturn(resourceDir);

    // create instance of manager
    ResourceManager resourceManager = getResourceManagerImpl();

    // retrieve sample zipped resource folder
    File zippedResourceFolder = FileUtils.getClasspathFile("resources/amphibians.zip");

    // create a new resource.
    resourceManager.create("amphibians", null, zippedResourceFolder, creator, baseAction);

    // test if new resource was added to the resource list.
    assertEquals(1, resourceManager.list().size());

    // get added resource.
    Resource res = resourceManager.get("amphibians");

    // test if resource was added correctly.
    assertEquals("amphibians", res.getShortname());
    assertEquals(creator, res.getCreator());
    assertEquals(creator, res.getModifier());

    // test if resource.xml was created.
    assertTrue(mockedDataDir.resourceFile("amphibians").exists());

    // properties that get preserved
    // there are 2 source files
    assertEquals(2, res.getSources().size());
    assertEquals("danbifdb", res.getSources().get(0).getName());
    assertEquals(65, res.getSource("danbifdb").getColumns());

    // there is 1 mapping
    assertEquals(2, res.getMappings().size());
    assertEquals("danbifdb", res.getMappings().get(0).getSource().getName());
    assertEquals(Constants.DWC_ROWTYPE_OCCURRENCE, res.getMappings().get(0).getExtension().getRowType());
    assertEquals("http://rs.gbif.org/terms/1.0/Image", res.getMappings().get(1).getExtension().getRowType());

    // properties that get reset
    assertEquals(Constants.INITIAL_RESOURCE_VERSION, res.getEmlVersion());
    // the resource shouldn't be registered
    assertFalse(res.isRegistered());
    // the resource shouldn't have any managers
    assertEquals(0, res.getManagers().size());
    // the resource shouldn't have a last published date
    assertNull(res.getLastPublished());
    // the resource shouldn't be registered (no org, no key)
    assertNull(res.getKey());
    assertNull(res.getOrganisation());
    // the status should be private
    assertEquals(PublicationStatus.PRIVATE, res.getStatus());
    // the resource should have a created date
    assertNotNull(res.getCreated());
    // the record count is 0
    assertEquals(0, res.getRecordsPublished());
    // the DOI was reset
    assertNull(res.getDoi());
    assertEquals(IdentifierStatus.UNRESERVED, res.getIdentifierStatus());
    assertNull(res.getDoiOrganisationKey());
    // the change summary was reset
    assertNull(res.getChangeSummary());
    // the VersionHistory was cleared
    assertEquals(0, res.getVersionHistory().size());
    // the auto-publication was reset
    assertEquals(PublicationMode.AUTO_PUBLISH_OFF, res.getPublicationMode());
    assertNull(res.getUpdateFrequency());
    assertNull(res.getNextPublished());
    // the other last modified dates were also reset
    assertNotNull(res.getMetadataModified());
    assertNotNull(res.getMappingsModified());
    assertNotNull(res.getSourcesModified());
  }

  /**
   * test resource creation from a zipped file, but resource.xml references non-existent extension.
   */
  @Test
  public void testCreateFromZippedFileNonexistentExtension() throws Exception {
    // retrieve sample zipped resource folder
    File resourceXML = FileUtils.getClasspathFile("resources/res1/resource_nonexistent_ext.xml");
    // mock finding resource.xml file
    when(mockedDataDir.resourceFile(anyString())).thenReturn(resourceXML);

    when(mockedDataDir.dataFile(DataDir.RESOURCES_DIR)).thenReturn(resourceDir);

    // create instance of manager
    ResourceManager resourceManager = getResourceManagerImpl();

    // retrieve sample zipped resource folder
    File zippedResourceFolder = FileUtils.getClasspathFile("resources/res1.zip");

    // create a new resource.
    assertThrows(ImportException.class,
        () -> resourceManager.create("res1", null, zippedResourceFolder, creator, baseAction));
    // the copy of the rejected folder is removed, else it would be loaded as a resource on the next start
    assertFalse(new File(resourceDir, "res1").exists());
  }

  /**
   * test resource creation from a zipped resource folder whose data package type isn't installed.
   */
  @Test
  public void testCreateFromZippedFileNonInstalledDataPackageType() throws Exception {
    File resourceXML = FileUtils.getClasspathFile("resources/res1/resource_nonexistent_dp.xml");
    when(mockedDataDir.resourceFile(anyString())).thenReturn(resourceXML);
    when(mockedDataDir.dataFile(DataDir.RESOURCES_DIR)).thenReturn(resourceDir);
    ResourceManager resourceManager = getResourceManagerImpl();
    File zippedResourceFolder = FileUtils.getClasspathFile("resources/res1.zip");

    assertThrows(ImportException.class,
        () -> resourceManager.create("res1", null, zippedResourceFolder, creator, baseAction));
    assertFalse(new File(resourceDir, "res1").exists());
    assertNull(resourceManager.get("res1"));
  }

  /**
   * Test resource creation from zipped sampling-event DwC-A where occurrence extension uses a RowType/Extension
   * that hasn't been installed yet.
   */
  @Test
  public void testExtensionRowTypeNotInstalled() throws Exception {

    // create instance of manager
    ResourceManager resourceManager = getResourceManagerImpl();

    // retrieve zipped DwC-A file
    File dwca = FileUtils.getClasspathFile("resources/dwca-extensionnotinstalled.zip");

    // create copy of DwC-A file in tmp dir, used to mock saving source resource filesource
    File tmpDir = FileUtils.createTempDir();
    List<File> files = CompressionUtil.unzipFile(tmpDir, dwca, false);

    // core event.txt file
    File uncompressedEvent = files.get(0);
    TextFileSource fileSourceEvent = new TextFileSource();
    fileSourceEvent.setFile(uncompressedEvent);
    fileSourceEvent.setName("event.txt");

    // extension occurrence.txt file
    File uncompressedOccurrence = files.get(2);
    TextFileSource fileSourceOccurrence = new TextFileSource();
    fileSourceOccurrence.setFile(uncompressedOccurrence);
    fileSourceOccurrence.setName("occurrence.txt");

    when(mockSourceManager.add(any(Resource.class), any(File.class), anyString())).thenReturn(fileSourceEvent)
      .thenReturn(fileSourceOccurrence);

    // create a new resource.
    assertThrows(ImportException.class,
        () -> resourceManager.create("res-extension", null, dwca, creator, baseAction));
  }

  /**
   * Test resource creation from zipped sampling-event DwC-A where event core is missing the id element.
   * The test ensures that an ImportException gets thrown, as the id element is mandatory with extensions.
   */
  @Test
  public void testMissingIdElementInCoreMapping() throws Exception {
    // create instance of manager
    ResourceManager resourceManager = getResourceManagerImpl();

    // retrieve zipped DwC-A file
    File dwca = FileUtils.getClasspathFile("resources/dwca-noidelementincoremapping.zip");

    // create copy of DwC-A file in tmp dir, used to mock saving source resource filesource
    File tmpDir = FileUtils.createTempDir();
    List<File> files = CompressionUtil.unzipFile(tmpDir, dwca, false);

    // core event.txt file
    File uncompressedEvent = files.get(0);
    TextFileSource fileSourceEvent = new TextFileSource();
    fileSourceEvent.setFile(uncompressedEvent);
    fileSourceEvent.setName("event.txt");

    // extension occurrence.txt file
    File uncompressedOccurrence = files.get(2);
    TextFileSource fileSourceOccurrence = new TextFileSource();
    fileSourceOccurrence.setFile(uncompressedOccurrence);
    fileSourceOccurrence.setName("occurrence.txt");

    when(mockSourceManager.add(any(Resource.class), any(File.class), anyString())).thenReturn(fileSourceEvent)
      .thenReturn(fileSourceOccurrence);

    // create a new resource.
    assertThrows(ImportException.class,
        () -> resourceManager.create("res-extension", null, dwca, creator, baseAction));
  }

  /**
   * Test resource creation from zipped sampling-event DwC-A where occurrence extension is missing coreId term
   * mapping. The test ensures that the coreId term mapping is added.
   */
  @Test
  public void testMissingCoreIdTermMappingInExtension() throws Exception {

    // create instance of manager
    ResourceManager resourceManager = getResourceManagerImpl();

    // retrieve zipped DwC-A file
    File dwca = FileUtils.getClasspathFile("resources/dwca-nocoreidtermmapping.zip");

    // create copy of DwC-A file in tmp dir, used to mock saving source resource filesource
    File tmpDir = FileUtils.createTempDir();
    List<File> files = CompressionUtil.unzipFile(tmpDir, dwca, false);

    // core event.txt file
    File uncompressedEvent = files.get(0);
    TextFileSource fileSourceEvent = new TextFileSource();
    fileSourceEvent.setFile(uncompressedEvent);
    fileSourceEvent.setName("event.txt");

    // extension occurrence.txt file
    File uncompressedOccurrence = files.get(2);
    TextFileSource fileSourceOccurrence = new TextFileSource();
    fileSourceOccurrence.setFile(uncompressedOccurrence);
    fileSourceOccurrence.setName("occurrence.txt");

    when(mockSourceManager.add(any(Resource.class), any(File.class), anyString())).thenReturn(fileSourceEvent)
      .thenReturn(fileSourceOccurrence);

    // create a new resource.
    Resource resource = resourceManager.create("res-nocoreidtermmapping", null, dwca, creator, baseAction);

    ExtensionMapping extensionMapping = resource.getMapping(Constants.DWC_ROWTYPE_OCCURRENCE, 0);
    assertEquals(29, extensionMapping.getFields().size());
    PropertyMapping coreIdTermPropertyMapping = extensionMapping.getField(Constants.DWC_EVENT_ID);
    assertNotNull(coreIdTermPropertyMapping);
    assertNotNull(coreIdTermPropertyMapping.getIndex());
    assertEquals(Integer.valueOf(0), coreIdTermPropertyMapping.getIndex());
  }

  /**
   * Test resource creation from zipped sampling-event DwC-A where occurrence extension coreId element index and coreId
   * term mapping index are different. The test ensures that the coreId element index is set to that of the core term mapping index.
   */
  @Test
  public void testDifferentCoreIdTermIndexInExtension() throws Exception {

    // create instance of manager
    ResourceManager resourceManager = getResourceManagerImpl();

    // retrieve zipped DwC-A file
    File dwca = FileUtils.getClasspathFile("resources/dwca-differentcoreidtermindex.zip");

    // create copy of DwC-A file in tmp dir, used to mock saving source resource filesource
    File tmpDir = FileUtils.createTempDir();
    List<File> files = CompressionUtil.unzipFile(tmpDir, dwca, false);

    // core event.txt file
    File uncompressedEvent = files.get(0);
    TextFileSource fileSourceEvent = new TextFileSource();
    fileSourceEvent.setFile(uncompressedEvent);
    fileSourceEvent.setName("event.txt");

    // extension occurrence.txt file
    File uncompressedOccurrence = files.get(2);
    TextFileSource fileSourceOccurrence = new TextFileSource();
    fileSourceOccurrence.setFile(uncompressedOccurrence);
    fileSourceOccurrence.setName("occurrence.txt");

    when(mockSourceManager.add(any(Resource.class), any(File.class), anyString()))
        .thenReturn(fileSourceEvent)
        .thenReturn(fileSourceOccurrence);

    // create a new resource.
    Resource resource = resourceManager.create("res-differentcoreidtermindex", null, dwca, creator, baseAction);

    ExtensionMapping extensionMapping = resource.getMapping(Constants.DWC_ROWTYPE_OCCURRENCE, 0);
    assertEquals(28, extensionMapping.getFields().size());
    PropertyMapping coreIdTermPropertyMapping = extensionMapping.getField(Constants.DWC_EVENT_ID);
    assertNotNull(coreIdTermPropertyMapping);
    assertNotNull(coreIdTermPropertyMapping.getIndex());
    assertEquals(Integer.valueOf(16), coreIdTermPropertyMapping.getIndex());
  }

  /**
   * Test resource creation from a zipped occurrence DwC-A with an Image extension, which doesn't define occurrenceID.
   * The core ID term must not be added to the extension mapping: it couldn't be read back on load (#3379).
   */
  @Test
  public void testCoreIdTermNotAddedToExtensionWithoutIt() throws Exception {
    ResourceManager resourceManager = getResourceManagerImpl();

    File tmpDir = FileUtils.createTempDir();
    File occurrenceFile = new File(tmpDir, "occurrence.txt");
    Files.writeString(occurrenceFile.toPath(),
        "id\toccurrenceID\tbasisOfRecord\no1\to1\tHumanObservation\n");
    File imageFile = new File(tmpDir, "image.txt");
    Files.writeString(imageFile.toPath(),
        "coreid\tidentifier\no1\thttps://example.org/1.jpg\n");
    String meta = """
        <archive xmlns="http://rs.tdwg.org/dwc/text/">
          <core encoding="UTF-8" linesTerminatedBy="\\n" fieldsTerminatedBy="\\t" fieldsEnclosedBy="" \
        ignoreHeaderLines="1" rowType="http://rs.tdwg.org/dwc/terms/Occurrence">
            <files><location>occurrence.txt</location></files>
            <id index="0"/>
            <field index="1" term="http://rs.tdwg.org/dwc/terms/occurrenceID"/>
            <field index="2" term="http://rs.tdwg.org/dwc/terms/basisOfRecord"/>
          </core>
          <extension encoding="UTF-8" linesTerminatedBy="\\n" fieldsTerminatedBy="\\t" fieldsEnclosedBy="" \
        ignoreHeaderLines="1" rowType="http://rs.gbif.org/terms/1.0/Image">
            <files><location>image.txt</location></files>
            <coreid index="0"/>
            <field index="1" term="http://purl.org/dc/terms/identifier"/>
          </extension>
        </archive>
        """;
    File dwca = new File(FileUtils.createTempDir(), "dwca-image.zip");
    try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(dwca))) {
      for (File f : new File[] {occurrenceFile, imageFile}) {
        zip.putNextEntry(new ZipEntry(f.getName()));
        zip.write(Files.readAllBytes(f.toPath()));
        zip.closeEntry();
      }
      zip.putNextEntry(new ZipEntry("meta.xml"));
      zip.write(meta.getBytes(StandardCharsets.UTF_8));
      zip.closeEntry();
    }

    TextFileSource occurrenceSource = new TextFileSource();
    occurrenceSource.setFile(occurrenceFile);
    occurrenceSource.setName("occurrence.txt");
    TextFileSource imageSource = new TextFileSource();
    imageSource.setFile(imageFile);
    imageSource.setName("image.txt");
    when(mockSourceManager.add(any(Resource.class), any(File.class), anyString()))
        .thenReturn(occurrenceSource)
        .thenReturn(imageSource);

    Resource resource = resourceManager.create("res-image", null, dwca, creator, baseAction);

    ExtensionMapping imageMapping = resource.getMapping("http://rs.gbif.org/terms/1.0/Image", 0);
    assertNotNull(imageMapping);
    assertNull(imageMapping.getField(Constants.DWC_OCCURRENCE_ID));
    assertEquals(1, imageMapping.getFields().size());
    assertEquals(Integer.valueOf(0), imageMapping.getIdColumn());
  }

  /**
   * test resource creation from a file, but filename presumed to contain an illegal non-alphanumeric character
   */
  @Test
  public void testCreateFromZippedFileWithInvalidFilename() throws Exception {
    // create instance of manager
    ResourceManager resourceManager = getResourceManagerImpl();
    // mock SourceManager trying to add file with illegal character in filename
    when(mockSourceManager.add(any(Resource.class), any(File.class), anyString()))
      .thenThrow(new InvalidFilenameException("Bad filename!"));
    // retrieve sample gzip DwC-A file
    File dwca = FileUtils.getClasspathFile("resources/occurrence2.txt.zip");
    // create a new resource, triggering exception
    assertThrows(InvalidFilenameException.class,
        () -> resourceManager.create("res-single-gz", null, dwca, creator, baseAction));
  }

  /**
   * Create a resource from a zipped file, but using a resource.xml whose occurrence core coreIdColumn mapping uses
   * auto-generated IDs. Since the auto-generating IDs feature is only available for taxon core extension since IPT 2.1
   * test that the occurrence core coreIdColumn mapping is reset to NO ID instead.
   */
  @Test
  public void testLoadFromDirResetAutoGeneratedIds() throws Exception {
    // retrieve resource.xml configuration file with occurrence core coreIdColumn mapping using auto-generated IDs
    File resourceXML = FileUtils.getClasspathFile("resources/res1/resource_auto_ids.xml");
    // mock finding resource.xml file
    when(mockedDataDir.resourceFile(anyString())).thenReturn(resourceXML);
    when(mockedDataDir.dataFile(DataDir.RESOURCES_DIR)).thenReturn(resourceDir);

    // create a new resource from zipped resource folder, but using the mocked resource.xml above
    ResourceManagerImpl resourceManager = getResourceManagerImpl();
    File zippedResourceFolder = FileUtils.getClasspathFile("resources/res1.zip");
    resourceManager.create("res1", null, zippedResourceFolder, creator, baseAction);

    // assert occurrence core ExtensionMapping coreID has been reset to NO ID inside loadFromDir()
    Resource created = resourceManager.get("res1");
    assertEquals(ExtensionMapping.NO_ID, created.getMappings().get(0).getIdColumn());
  }

  /**
   * Test simple resource creation.
   */
  @Test
  public void testSimpleCreate() throws Exception {
    ResourceManager resourceManager = getResourceManagerImpl();

    // create a new resource.
    resourceManager.create("math", Constants.DATASET_TYPE_METADATA_IDENTIFIER, creator);

    // test if new resource was added to the resource list.
    assertEquals(1, resourceManager.list().size());

    // get added resource.
    Resource addedResource = resourceManager.get("math");

    // test if resource was added correctly.
    assertEquals("math", addedResource.getShortname());
    assertEquals(creator, addedResource.getCreator());
    assertEquals(Constants.DATASET_TYPE_METADATA_IDENTIFIER, addedResource.getCoreType());

    // test if resource.xml was created.
    assertTrue(mockedDataDir.resourceFile("math").exists());
  }

  /**
   * Checks that an existing data directory still loads with XStream's type allowlist ({@code XStreamSecurity}).
   * Skipped unless a data directory is given, e.g.:
   * <pre>
   * mvn test -Dtest='ResourceManagerImplTest#scanDataDirForForbiddenTypes' -Dipt.scanDataDir=/path/to/datadir
   * </pre>
   * Reads resources/{@literal *}/resource.xml, resources/{@literal *}/inferredMetadata*.xml, config/users.xml and
   * config/registration*.xml with the IPT's own XStream instances. Read only: nothing is saved or migrated.
   * Fails listing each file whose XML names a class outside the allowlist. Other read errors, e.g. a resource
   * mapped to an extension that isn't installed here, are only reported.
   */
  @Test
  @EnabledIfSystemProperty(named = "ipt.scanDataDir", matches = ".+")
  public void scanDataDirForForbiddenTypes() throws Exception {
    File dataDirRoot = new File(System.getProperty("ipt.scanDataDir"));
    assertTrue(new File(dataDirRoot, "resources").isDirectory(), "Not an IPT data directory: " + dataDirRoot);

    com.thoughtworks.xstream.XStream resourceXStream = resourceXStream();
    com.thoughtworks.xstream.XStream usersXStream = xstreamField(
        new UserAccountManagerImpl(mockAppConfig, mockedDataDir, mock(org.gbif.ipt.utils.PBEEncrypt.class)), "xstream");
    RegistrationManagerImpl registrationManager = new RegistrationManagerImpl(mockAppConfig, mockedDataDir,
        mock(org.gbif.ipt.service.registry.RegistryManager.class), mock(PasswordEncrypter.class));
    com.thoughtworks.xstream.XStream registrationV1XStream = xstreamField(registrationManager, "xstreamV1");
    com.thoughtworks.xstream.XStream registrationV2XStream = xstreamField(registrationManager, "xstreamV2");

    List<String> forbidden = new java.util.ArrayList<>();
    List<String> otherErrors = new java.util.ArrayList<>();
    int read = 0;

    File[] resourceDirs = new File(dataDirRoot, "resources").listFiles(File::isDirectory);
    for (File resourceDir : resourceDirs == null ? new File[0] : resourceDirs) {
      File[] files = resourceDir.listFiles((d, n) -> n.equals(DataDir.PERSISTENCE_FILENAME)
          || (n.startsWith("inferredMetadata") && n.endsWith(".xml")));
      for (File file : files == null ? new File[0] : files) {
        read++;
        scanFile(file, forbidden, otherErrors, () -> {
          try (InputStream in = new java.io.FileInputStream(file)) {
            resourceXStream.fromXML(in);
          }
        });
      }
    }

    Map<String, com.thoughtworks.xstream.XStream> configFiles = new LinkedHashMap<>();
    configFiles.put(UserAccountManagerImpl.PERSISTENCE_FILE, usersXStream);
    configFiles.put(RegistrationManagerImpl.PERSISTENCE_FILE_V1, registrationV1XStream);
    configFiles.put(RegistrationManagerImpl.PERSISTENCE_FILE_V2, registrationV2XStream);
    for (Map.Entry<String, com.thoughtworks.xstream.XStream> entry : configFiles.entrySet()) {
      File file = new File(new File(dataDirRoot, "config"), entry.getKey());
      if (!file.exists()) {
        continue;
      }
      read++;
      scanFile(file, forbidden, otherErrors, () -> {
        // these files hold a stream of objects, read the same way as UserAccountManagerImpl/RegistrationManagerImpl
        try (java.io.ObjectInputStream in = entry.getValue().createObjectInputStream(
            org.gbif.ipt.utils.IptFileUtils.getUtf8Reader(file))) {
          while (true) {
            try {
              in.readObject();
            } catch (java.io.EOFException e) {
              break;
            }
          }
        }
      });
    }

    System.out.println("Scanned " + read + " files in " + dataDirRoot);
    otherErrors.forEach(e -> System.out.println("NOT CHECKED (other read error): " + e));
    forbidden.forEach(e -> System.out.println("FORBIDDEN: " + e));
    assertTrue(read > 0, "No files found to scan in " + dataDirRoot);
    assertTrue(forbidden.isEmpty(),
        forbidden.size() + " file(s) name classes outside XStreamSecurity's allowlist:\n" + String.join("\n", forbidden));
  }

  private interface XmlRead {
    void read() throws Exception;
  }

  private static void scanFile(File file, List<String> forbidden, List<String> otherErrors, XmlRead xmlRead) {
    try {
      xmlRead.read();
    } catch (Throwable e) {
      Throwable cause = e;
      while (cause != null && !(cause instanceof com.thoughtworks.xstream.security.ForbiddenClassException)) {
        cause = cause.getCause();
      }
      if (cause != null) {
        forbidden.add(file + " -> " + cause.getMessage());
      } else {
        otherErrors.add(file + " -> " + e.getClass().getSimpleName() + ": "
            + StringUtils.substringBefore(String.valueOf(e.getMessage()), "\n"));
      }
    }
  }

  /**
   * resource.xml is written to a temporary file and moved into place: a save that fails while writing, e.g. on a value
   * XStream can't convert, leaves the saved file as it was, and no temporary file behind.
   */
  @Test
  public void testFailedSaveKeepsResourceXml(@TempDir java.nio.file.Path dir) throws Exception {
    ResourceManagerImpl manager = getResourceManagerImpl();
    File cfgFile = dir.resolve("res/resource.xml").toFile();
    assertTrue(cfgFile.getParentFile().mkdirs());
    Files.writeString(cfgFile.toPath(), "<resource/>");
    Resource resource = new Resource();
    resource.setShortname("res");
    when(mockedDataDir.resourceFile(resource)).thenReturn(cfgFile);

    // writes part of the file, then fails
    ResourcePersister failing = mock(ResourcePersister.class);
    org.mockito.Mockito.doAnswer(invocation -> {
      ((java.io.Writer) invocation.getArgument(1)).write("<resource><half");
      throw new com.thoughtworks.xstream.converters.ConversionException("No converter available");
    }).when(failing).save(any(Resource.class), any(java.io.Writer.class));
    java.lang.reflect.Field field = ResourceManagerImpl.class.getDeclaredField("resourcePersister");
    field.setAccessible(true);
    Object original = field.get(manager);
    field.set(manager, failing);

    assertThrows(InvalidConfigException.class, () -> manager.save(resource));
    assertEquals("<resource/>", Files.readString(cfgFile.toPath()));
    assertArrayEquals(new String[] {"resource.xml"}, cfgFile.getParentFile().list());

    // and a save that works replaces it, again without a temporary file left
    field.set(manager, original);
    manager.save(resource);
    assertTrue(Files.readString(cfgFile.toPath()).contains("<resource>"));
    assertArrayEquals(new String[] {"resource.xml"}, cfgFile.getParentFile().list());
  }

  /**
   * @return the XStream instance ResourceManagerImpl reads and writes resource.xml with (in its XStreamResourcePersister)
   */
  private com.thoughtworks.xstream.XStream resourceXStream() throws Exception {
    java.lang.reflect.Field field = ResourceManagerImpl.class.getDeclaredField("resourcePersister");
    field.setAccessible(true);
    return xstreamField(field.get(getResourceManagerImpl()), "xstream");
  }

  private static com.thoughtworks.xstream.XStream xstreamField(Object manager, String fieldName) throws Exception {
    java.lang.reflect.Field field = manager.getClass().getDeclaredField(fieldName);
    field.setAccessible(true);
    return (com.thoughtworks.xstream.XStream) field.get(manager);
  }

  /**
   * A resource.xml naming a class outside XStream's allowlist must be refused, not instantiated. resource.xml can come
   * from an uploaded "IPT Resource Folder".
   */
  @Test
  public void testLoadFromDirRejectsForbiddenClass() throws Exception {
    ResourceManagerImpl resourceManager = getResourceManagerImpl();

    File resourceDir = new File(FileUtils.createTempDir(), "forbidden");
    org.apache.commons.io.FileUtils.forceMkdir(resourceDir);
    File resourceFile = new File(resourceDir, DataDir.PERSISTENCE_FILENAME);
    when(mockedDataDir.resourceFile("forbidden")).thenReturn(resourceFile);
    java.nio.file.Files.writeString(resourceFile.toPath(),
        "<resource><managers class=\"java.util.HashSet\"><java.util.Random/></managers></resource>");

    InvalidConfigException e = assertThrows(InvalidConfigException.class,
        () -> resourceManager.loadFromDir(resourceFile.getParentFile(), creator));
    // refused by XStream's allowlist (ForbiddenClassException's message is the class name); without the allowlist
    // Random would be instantiated and loading would fail later with a ClassCastException instead
    assertEquals("Cannot read resource configuration for forbidden: java.util.Random", e.getMessage());
  }

  /**
   * Mappings are read by ExtensionMappingConverter, which must apply the same allowlist as the rest of resource.xml.
   */
  @Test
  public void testLoadFromDirRejectsForbiddenClassInMapping() throws Exception {
    ResourceManagerImpl resourceManager = getResourceManagerImpl();

    File resourceDir = new File(FileUtils.createTempDir(), "forbiddenmapping");
    org.apache.commons.io.FileUtils.forceMkdir(resourceDir);
    File resourceFile = new File(resourceDir, DataDir.PERSISTENCE_FILENAME);
    when(mockedDataDir.resourceFile("forbiddenmapping")).thenReturn(resourceFile);
    java.nio.file.Files.writeString(resourceFile.toPath(),
        "<resource><mappings><mapping><filter class=\"java.util.Random\"/></mapping></mappings></resource>");

    InvalidConfigException e = assertThrows(InvalidConfigException.class,
        () -> resourceManager.loadFromDir(resourceFile.getParentFile(), creator));
    assertEquals("Cannot read resource configuration for forbiddenmapping: java.util.Random", e.getMessage());
  }

  /**
   * Mappings are written with fully qualified class names, as by IPT 3.2.0 to 3.3.7, so IPT 3.3.7 can still read them
   * after a downgrade, and are read back.
   */
  @Test
  public void testMappingXml() throws Exception {
    com.thoughtworks.xstream.XStream xstream = resourceXStream();
    String xml = xstream.toXML(resourceWithMapping());

    assertTrue(xml.contains("<source class=\"org.gbif.ipt.model.SqlSource\""), xml);
    assertTrue(xml.contains("<fields class=\"java.util.LinkedHashSet\""), xml);

    Resource copy = (Resource) xstream.fromXML(xml);
    ExtensionMapping mapping = copy.getMappings().get(0);
    assertSame(copy.getSources().get(0), mapping.getSource());
    assertInstanceOf(LinkedHashSet.class, mapping.getFields());
    assertEquals(2, mapping.getIdColumn());
    assertEquals("x", mapping.getFilter().getParam());
  }

  /**
   * Mappings written with aliases, by IPT 3.1 and earlier, are still read.
   */
  @Test
  public void testMappingXmlWithAliases() throws Exception {
    com.thoughtworks.xstream.XStream xstream = resourceXStream();
    String xml = xstream.toXML(resourceWithMapping())
        .replace("<source class=\"org.gbif.ipt.model.SqlSource\"", "<source class=\"sqlsource\"")
        .replace("<fields class=\"java.util.LinkedHashSet\"", "<fields class=\"sorted-set\"");

    Resource copy = (Resource) xstream.fromXML(xml);
    ExtensionMapping mapping = copy.getMappings().get(0);
    assertSame(copy.getSources().get(0), mapping.getSource());
    // sorted-set is TreeSet, which SafeTreeSetConverter reads into a LinkedHashSet
    assertInstanceOf(LinkedHashSet.class, mapping.getFields());
  }

  /**
   * A resource.xml saved by an older IPT version lacks the collections added since, e.g. dataPackageMappings (IPT 3.0)
   * and publicationFailureEmails (IPT 3.3.3). They are read as empty, not null, so e.g. a source can be deleted.
   */
  @Test
  public void testReadResourceWithoutNewerCollections() throws Exception {
    com.thoughtworks.xstream.XStream xstream = resourceXStream();
    String xml = java.nio.file.Files.readString(FileUtils.getClasspathFile("resources/res1/resource.xml").toPath());
    assertFalse(xml.contains("dataPackageMappings"));
    assertFalse(xml.contains("publicationFailureEmails"));

    Resource resource = (Resource) xstream.fromXML(xml);
    assertNotNull(resource.getPublicationFailureEmails());
    assertTrue(resource.getPublicationFailureEmails().isEmpty());

    Source source = resource.getSources().get(0);
    assertTrue(resource.deleteSource(source));
    assertTrue(resource.getSources().isEmpty());
  }

  private static Resource resourceWithMapping() throws Exception {
    Resource resource = new Resource();
    resource.setShortname("mappings");
    SqlSource source = new SqlSource();
    source.setName("db");
    source.setResource(resource);
    resource.addSource(source, true);

    ExtensionMapping mapping = new ExtensionMapping();
    mapping.setSource(source);
    mapping.setFields(new LinkedHashSet<>());
    mapping.setIdColumn(2);
    RecordFilter filter = new RecordFilter();
    filter.setColumn(3);
    filter.setParam("x");
    mapping.setFilter(filter);
    resource.setMappings(new ArrayList<>(List.of(mapping)));
    return resource;
  }

  /**
   * Test resource retrieval from resource.xml file. The loadFromDir method is responsible for this retrieval.
   */
  @Test
  public void testLoadFromDir() throws Exception {
    ResourceManagerImpl resourceManager = getResourceManagerImpl();

    String shortName = "ants";

    // create a new resource.
    resourceManager.create(shortName, DATASET_TYPE_OCCURRENCE_IDENTIFIER, creator);
    // get added resource.
    Resource addedResource = resourceManager.get(shortName);
    addedResource.setMetadataVersion(Constants.INITIAL_RESOURCE_VERSION);
    // indicate it is a dataset subtype Specimen
    addedResource.setSubtype(DATASET_SUBTYPE_SPECIMEN_IDENTIFIER);

    // add SQL source, and save resource
    SqlSource source = new SqlSource();
    // connection/db params
    source.setName("danbif_db_source");
    source.setDatabase("DanBIF");
    source.setHost("50.19.64.6");
    source.setPassword("Dan=bif=17=5321");
    source.setUsername("DanBIFUser");
    source.setColumns(44);

    // query
    source.setSql("SELECT * FROM occurrence_record where datasetID=1");

    // other params
    source.setEncoding("UTF-8");
    source.setReadable(true);

    // rdbms param
    JdbcSupport.JdbcInfo info = support.get("mysql");
    source.setRdbms(info);

    // set resource on source
    source.setResource(addedResource);

    // add source to resource
    addedResource.addSource(source, true);

    // save
    resourceManager.save(addedResource);

    // retrieve resource file
    File resourceFile = mockedDataDir.resourceFile(shortName);
    assertTrue(resourceFile.exists());

    // retrieve resource directory
    File resourceDir = resourceFile.getParentFile();
    assertTrue(resourceDir.exists());

    // load resource
    Resource persistedResource = resourceManager.loadFromDir(resourceDir, creator);

    // make some assertions about resource
    assertEquals(shortName, persistedResource.getShortname());
    assertEquals(DATASET_TYPE_OCCURRENCE_IDENTIFIER, persistedResource.getCoreType());
    assertEquals(PublicationStatus.PRIVATE, persistedResource.getStatus());
    assertEquals(1, persistedResource.getSources().size());
    assertEquals(BigDecimal.valueOf(1.0), persistedResource.getEmlVersion());
    assertEquals(BigDecimal.valueOf(1.0), persistedResource.getEml().getEmlVersion());
    assertEquals(0, persistedResource.getRecordsPublished());

    assertKeywordsContain(
        "GBIF Dataset Type Vocabulary: http://rs.gbif.org/vocabulary/gbif/dataset_type_2015-07-10.xml",
        StringUtils.capitalize(DATASET_TYPE_OCCURRENCE_IDENTIFIER),
        persistedResource.getEml().getKeywords()
    );
    assertKeywordsContain(
        "GBIF Dataset Subtype Vocabulary: http://rs.gbif.org/vocabulary/gbif/dataset_subtype.xml",
        StringUtils.capitalize(DATASET_SUBTYPE_SPECIMEN_IDENTIFIER),
        persistedResource.getEml().getKeywords()
    );
    int expectedAmountOfKeywords = 2;

    String actualKeywords = persistedResource.getEml().getKeywords()
        .stream()
        .map(k -> k.getKeywordsString() + ": " + k.getKeywords() + ", " + k.getKeywordThesaurus())
        .collect(Collectors.joining("\n"));

    // sometimes contains Samplingevent: [Samplingevent], GBIF Dataset Type Vocabulary: http://rs.gbif.org/vocabulary/gbif/dataset_type.xml
    // check contains two required ones
    assertTrue(persistedResource.getEml().getKeywords().size() >= expectedAmountOfKeywords,
        () -> "Amount of keywords do not match expected.\n"
            + "Values: \n"
            + actualKeywords);

    // make some assertions about SQL source
    SqlSource persistedSource = (SqlSource) persistedResource.getSources().get(0);
    assertEquals("Dan=bif=17=5321", persistedSource.getPassword());
    assertEquals("danbif_db_source", persistedSource.getName());
    assertEquals("DanBIF", persistedSource.getDatabase());
    assertEquals("50.19.64.6", persistedSource.getHost());
    assertEquals("DanBIFUser", persistedSource.getUsername());
    assertEquals(44, persistedSource.getColumns());
    assertEquals("SELECT * FROM occurrence_record where datasetID=1", persistedSource.getSql());
    assertEquals("com.mysql.cj.jdbc.Driver", persistedSource.getJdbcDriver());
    assertEquals("UTF-8", persistedSource.getEncoding());
    assertTrue(persistedSource.isReadable());

  }

  public static void assertKeywordsContain(String expectedKeywordThesaurus, String expectedKeyword, List<KeywordSet> actual) {
    boolean contain = false;

    for (KeywordSet item : actual) {
      if (expectedKeywordThesaurus.equals(item.getKeywordThesaurus()) && List.of(expectedKeyword).equals(item.getKeywords())) {
        contain = true;
        break;
      }
    }

    if (!contain) {
      AssertionFailureBuilder.assertionFailure()
          .message("Keywords do not contain provided values")
          .expected("thesaurus \"" +  expectedKeywordThesaurus + "\", keywords [\"" + expectedKeyword + "\"].")
          .actual(
              actual.stream()
                  .map(k -> "thesaurus \"" +  k.getKeywordThesaurus() + "\", keywords " + k.getKeywords())
                  .collect(Collectors.joining("; "))
          )
          .buildAndThrow();
    }
  }

  /**
   * test open archive of a zipped file, with DwC-A located inside the parent folder.
   */
  @Test
  public void testOpenArchiveInsideParentFolder() throws Exception {
    // decompress archive
    File dwcaDir = FileUtils.createTempDir();
    // DwC-A located inside parent folder
    File dwca = FileUtils.getClasspathFile("resources/dwca-inside-parent.zip");
    // decompress the incoming file
    CompressionUtil.decompressFile(dwcaDir, dwca, true);
    // open DwC-A located inside parent folder
    Archive archive = DwcFiles.fromLocation(dwcaDir.toPath());
    assertNotNull(archive);
    assertEquals(Constants.DWC_ROWTYPE_OCCURRENCE, archive.getCore().getRowType().qualifiedName());
  }

  /**
   * test failure, opening archive of a zipped file, with invalid DwC-A located inside the parent folder.
   */
  @Test
  public void testOpenArchiveInsideParentFolderFails() throws Exception {
    // decompress archive
    File dwcaDir = FileUtils.createTempDir();
    // DwC-A located inside parent folder, with invalid meta.xml
    File dwca = FileUtils.getClasspathFile("resources/dwca-inside-parent-invalid.zip");
    // decompress the incoming file
    CompressionUtil.decompressFile(dwcaDir, dwca, true);
    // open DwC-A located inside parent folder, which throws UnsupportedArchiveException wrapping SaxParseException
    assertThrows(UnsupportedArchiveException.class, () -> DwcFiles.fromLocation(dwcaDir.toPath()));
  }

  /**
   * Ensure resource whose last published version is public gets returned in list of published public versions.
   */
  @Test
  public void testListPublishedPublicVersions() throws Exception {
    // create a new resource using configuration file (resource.xml) that has version history
    File resourceXML = FileUtils.getClasspathFile("resources/res1/resource_version_history.xml");
    when(mockedDataDir.resourceFile(anyString())).thenReturn(resourceXML);
    File emlXML = FileUtils.getClasspathFile("resources/res1/eml.xml");
    when(mockedDataDir.resourceEmlFile(anyString(), any(BigDecimal.class))).thenReturn(emlXML);
    when(mockedDataDir.resourceInferredMetadataFile(anyString())).thenReturn(new File(DataDir.INFERRED_METADATA_FILENAME));
    when(mockedDataDir.dataFile(DataDir.RESOURCES_DIR)).thenReturn(resourceDir);
    ResourceManager resourceManager = getResourceManagerImpl();
    File zippedResourceFolder = FileUtils.getClasspathFile("resources/res1.zip");
    resourceManager.create("res1", null, zippedResourceFolder, creator, baseAction);

    assertEquals(1, resourceManager.list().size());
    Resource r = resourceManager.list().get(0);
    assertEquals(PublicationStatus.PRIVATE, r.getStatus());
    assertTrue(resourceManager.listPublishedPublicVersions().isEmpty());

    // mock last published version being public
    VersionHistory history = new VersionHistory(Constants.INITIAL_RESOURCE_VERSION, new Date(), PublicationStatus.PUBLIC);
    r.addVersionHistory(history);

    // test if last published version of resource was public (shown in list of public resources)
    assertEquals(1, resourceManager.listPublishedPublicVersions().size());
  }

  /**
   * Ensure resource whose last published version is registered gets returned in list of published public versions
   * despite not having a VersionHistory. Simulates pre IPT v2.2 resource, since VersionHistory was added from v2.2 on.
   */
  @Test
  public void testListPublishedRegisteredVersions() throws Exception {
    // create new resource from configuration file (resource.xml) that does not have version history
    File resourceXML = FileUtils.getClasspathFile("resources/res1/resource.xml");
    when(mockedDataDir.resourceFile(anyString())).thenReturn(resourceXML);
    File emlXML = FileUtils.getClasspathFile("resources/res1/eml.xml");
    when(mockedDataDir.resourceEmlFile(anyString(), any(BigDecimal.class))).thenReturn(emlXML);
    when(mockedDataDir.resourceInferredMetadataFile(anyString())).thenReturn(new File(DataDir.INFERRED_METADATA_FILENAME));
    when(mockedDataDir.dataFile(DataDir.RESOURCES_DIR)).thenReturn(resourceDir);
    ResourceManager resourceManager = getResourceManagerImpl();
    File zippedResourceFolder = FileUtils.getClasspathFile("resources/res1.zip");
    resourceManager.create("res1", null, zippedResourceFolder, creator, baseAction);

    // ensure resource is registered, and it has no VersionHistory - simulating pre IPT v2.2 resource
    assertEquals(1, resourceManager.list().size());
    Resource created = resourceManager.list().get(0);
    created.setKey(UUID.randomUUID());
    created.setStatus(PublicationStatus.REGISTERED);
    assertTrue(created.isRegistered());
    assertTrue(created.getVersionHistory().isEmpty());

    // test if last published version of resource was public (shown in list of public resources)
    assertEquals(1, resourceManager.listPublishedPublicVersions().size());
  }

  /**
   * Return a Non-Registered Metadata Only Resource used for testing.
   *
   * @return a Non Registered Metadata Only Resource used for testing
   */
  public Resource getNonRegisteredMetadataOnlyResource() throws Exception {
    // retrieve resource configuration file
    File resourceXML = FileUtils.getClasspathFile("resources/res1/resource.xml");
    // copy to resource folder
    File copiedResourceXML = new File(resourceDir, DataDir.PERSISTENCE_FILENAME);
    org.apache.commons.io.FileUtils.copyFile(resourceXML, copiedResourceXML);
    // mock finding resource.xml file from resource directory
    when(mockedDataDir.resourceFile(anyString())).thenReturn(copiedResourceXML);

    // retrieve sample eml.xml
    File emlXML = FileUtils.getClasspathFile("resources/res1/eml.xml");
    // copy to resource folder
    File copiedEmlXML = new File(resourceDir, DataDir.EML_XML_FILENAME);
    org.apache.commons.io.FileUtils.copyFile(emlXML, copiedEmlXML);

    // mock new saved eml-3.1.xml file being versioned (represents new minor version)
    File versionThreeEmlXML = new File(resourceDir, "eml-3.1.xml");
    org.apache.commons.io.FileUtils.copyFile(emlXML, versionThreeEmlXML);
    // mock finding versioned eml-3.1.xml file
    when(mockedDataDir.resourceEmlFile(anyString(), eq(BigDecimal.valueOf(3.1)))).thenReturn(versionThreeEmlXML);

    // mock new saved eml-4.0.xml file being versioned (represents new major version)
    File versionFourEmlXML = new File(resourceDir, "eml-4.0.xml");
    org.apache.commons.io.FileUtils.copyFile(emlXML, versionFourEmlXML);
    // mock finding versioned eml-4.0.xml file
    when(mockedDataDir.resourceEmlFile(anyString(), eq(BigDecimal.valueOf(4.0)))).thenReturn(versionFourEmlXML);

    // mock finding eml.xml file
    when(mockedDataDir.resourceEmlFile(anyString())).thenReturn(copiedEmlXML);
    // mock finding versioned dwca file
    when(mockedDataDir.resourceDwcaFile(anyString(), eq(BigDecimal.valueOf(3.1))))
      .thenReturn(File.createTempFile("dwca-4.0", "zip"));
    // mock finding previous versioned dwca file
    when(mockedDataDir.resourceDwcaFile(anyString(), eq(BigDecimal.valueOf(3.0))))
      .thenReturn(File.createTempFile("dwca-3.0", "zip"));

    // retrieve sample rtf.xml
    File rtfXML = FileUtils.getClasspathFile("resources/res1/rtf-res1.rtf");
    // copy to resource folder
    File copiedRtfXML = new File(resourceDir, "rtf-res2.rtf");
    org.apache.commons.io.FileUtils.copyFile(rtfXML, copiedRtfXML);

    // mock new saved rtf-res2-3.1.xml file being versioned (new minor version)
    File versionThreeRtfXML = new File(resourceDir, "rtf-res2-3.1.rtf");
    org.apache.commons.io.FileUtils.copyFile(rtfXML, versionThreeRtfXML);
    // mock finding versioned rtf-res2-3.1.xml file
    when(mockedDataDir.resourceRtfFile(anyString(), eq(BigDecimal.valueOf(3.1)))).thenReturn(versionThreeRtfXML);

    // mock new saved rtf-res2-4.0.xml file being versioned (new major version)
    File versionFourRtfXML = new File(resourceDir, "rtf-res2-4.0.rtf");
    org.apache.commons.io.FileUtils.copyFile(rtfXML, versionFourRtfXML);
    // mock finding versioned rtf-res2-4.0.xml file
    when(mockedDataDir.resourceRtfFile(anyString(), eq(BigDecimal.valueOf(4.0)))).thenReturn(versionFourRtfXML);

    // create ResourceManagerImpl
    ResourceManagerImpl resourceManager = getResourceManagerImpl();

    // create a new resource.
    Resource resource = resourceManager.create(RESOURCE_SHORTNAME, null, emlXML, creator, baseAction);
    resource.setMetadataVersion(BigDecimal.valueOf(3.0));
    return resource;
  }

  /**
   * Ensure the previous published version can be reconstructed properly.
   */
  @Test
  public void testReconstructVersion() throws Exception {
    // create a new resource using configuration file (resource.xml) that has version history
    // and manually set organisation and a few Eml properties to mock new metadata entered for pending version
    File cfgFile = org.gbif.utils.file.FileUtils.getClasspathFile("resources/res1/resource_version_history.xml");
    when(mockedDataDir.resourceFile(anyString())).thenReturn(cfgFile);
    File resourceDirectory = cfgFile.getParentFile();
    assertTrue(resourceDirectory.isDirectory());
    Resource resource = getResourceManagerImpl().loadFromDir(resourceDirectory, creator);
    String shortname = "res1";
    assertEquals(shortname, resource.getShortname());
    BigDecimal version = new BigDecimal("1.1");
    assertEquals(version.toPlainString(), resource.getEmlVersion().toPlainString());
    DOI doi = new DOI("doi:10.5072/gc8abc");
    assertNotNull(resource.getDoi());
    assertEquals(doi.toString(), resource.getDoi().toString());
    assertNotNull(resource.getVersionHistory());
    assertEquals(2, resource.getVersionHistory().size());
    VersionHistory historyForVersionOnePointOne = resource.findVersionHistory(version);
    assertNotNull(historyForVersionOnePointOne.getDoi());
    assertEquals(doi.toString(), historyForVersionOnePointOne.getDoi().toString());
    assertEquals(IdentifierStatus.PUBLIC, historyForVersionOnePointOne.getStatus());
    assertEquals(PublicationStatus.PUBLIC, historyForVersionOnePointOne.getPublicationStatus());
    assertEquals(2, historyForVersionOnePointOne.getRecordsByExtension().size());
    assertEquals(2, historyForVersionOnePointOne.getRecordsByExtension().get(Constants.DWC_ROWTYPE_OCCURRENCE).intValue());
    assertEquals(500, historyForVersionOnePointOne.getRecordsByExtension().get("http://rs.tdwg.org/dwc/terms/MeasurementOrFact").intValue());
    assertEquals(2, resource.getRecordsPublished());
    assertEquals(2, resource.getRecordsByExtension().size());
    assertEquals(2, resource.getRecordsByExtension().get(Constants.DWC_ROWTYPE_OCCURRENCE).intValue());
    assertEquals(500, resource.getRecordsByExtension().get("http://rs.tdwg.org/dwc/terms/MeasurementOrFact").intValue());
    Organisation organisation = new Organisation();
    organisation.setKey("f9b67ad0-9c9b-11d9-b9db-b8a03c50a862");
    assertNull(resource.getOrganisation());
    resource.setOrganisation(organisation);
    assertEquals(organisation.getKey(), resource.getOrganisation().getKey());
    resource.getEml().setTitle("Title for pending version 1.2");
    String description = "Title description for pending version 1.2";
    resource.getEml().setDescription(description);

    // retrieve previous persisted Eml file for version 1.1
    File emlXMLVersionOnePointOne = org.gbif.utils.file.FileUtils.getClasspathFile("resources/res1/eml-1.1.xml");
    // reconstruct resource version 1.1
    Resource reconstructed = ResourceUtils
      .reconstructVersion(version, shortname, resource.getCoreType(), resource.getDataPackageIdentifier(), doi, organisation, historyForVersionOnePointOne,
        emlXMLVersionOnePointOne, null);

    assertEquals(shortname, reconstructed.getShortname());
    assertEquals(version, reconstructed.getEmlVersion());
    assertEquals(doi, reconstructed.getDoi());
    assertEquals(IdentifierStatus.PUBLIC, reconstructed.getIdentifierStatus());
    assertEquals(PublicationStatus.PUBLIC, reconstructed.getStatus());
    assertEquals(historyForVersionOnePointOne.getReleased(), reconstructed.getLastPublished());
    assertEquals(organisation, reconstructed.getOrganisation());
    assertEquals(1, reconstructed.getRecordsPublished()); // changed
    // ensure reconstructed resource uses eml-1.1.xml
    assertEquals("Title for version 1.1", reconstructed.getEml().getTitle()); // changed
    assertEquals("<para>Test description for version 1.1</para>", reconstructed.getEml().getDescription()); // changed
  }

  /**
   * Ensure the previous registered version can be reconstructed properly.
   */
  @Test
  public void testReconstructRegisteredVersion() throws Exception {
    // create a new resource using configuration file (resource.xml) that has version history
    // and manually set organisation and a few Eml properties to mock new metadata entered for pending version
    File cfgFile = org.gbif.utils.file.FileUtils.getClasspathFile("resources/res1/resource_reg_version_history.xml");
    when(mockedDataDir.resourceFile(anyString())).thenReturn(cfgFile);
    File resourceDirectory = cfgFile.getParentFile();
    assertTrue(resourceDirectory.isDirectory());
    Resource resource = getResourceManagerImpl().loadFromDir(resourceDirectory, creator);
    String shortname = "res1";
    assertEquals(shortname, resource.getShortname());
    BigDecimal version = new BigDecimal("5.0");
    assertEquals(version.toPlainString(), resource.getEmlVersion().toPlainString());
    DOI doi = new DOI("doi:10.5072/fk22zu2ds");
    assertNotNull(resource.getDoi());
    assertEquals(doi.toString(), resource.getDoi().toString());
    assertNotNull(resource.getVersionHistory());
    assertEquals(6, resource.getVersionHistory().size());
    VersionHistory historyForVersionFivePointZero = resource.findVersionHistory(version);
    assertNotNull(historyForVersionFivePointZero.getDoi());
    assertEquals(doi.toString(), historyForVersionFivePointZero.getDoi().toString());
    assertEquals(IdentifierStatus.PUBLIC, historyForVersionFivePointZero.getStatus());
    assertEquals(PublicationStatus.REGISTERED, historyForVersionFivePointZero.getPublicationStatus());
    assertEquals(0, resource.getRecordsPublished());
    Organisation organisation = new Organisation();
    organisation.setKey("299958e0-4c06-11d8-b290-b8a03c50a862");
    assertNull(resource.getOrganisation());
    resource.setOrganisation(organisation);
    assertEquals(organisation.getKey(), resource.getOrganisation().getKey());

    UUID key = UUID.fromString("da2049f3-bcc3-4730-ad33-c057ed5ac20b");
    resource.setKey(key);

    resource.getEml().setTitle("Title for pending version 5.1");
    String description = "Description for pending version 5.1";
    resource.getEml().setDescription(description);

    // retrieve previous persisted Eml file for version 5.0
    File emlXMLVersionOnePointOne = org.gbif.utils.file.FileUtils.getClasspathFile("resources/res1/eml-5.0.xml");
    // reconstruct resource version 5.0
    Resource reconstructed = ResourceUtils
      .reconstructVersion(version, shortname, resource.getCoreType(), resource.getDataPackageIdentifier(), doi, organisation, historyForVersionFivePointZero,
        emlXMLVersionOnePointOne, key);

    assertEquals(shortname, reconstructed.getShortname());
    assertEquals(version, reconstructed.getEmlVersion());
    assertEquals(doi, reconstructed.getDoi());
    assertEquals(IdentifierStatus.PUBLIC, reconstructed.getIdentifierStatus());
    assertEquals(PublicationStatus.REGISTERED, reconstructed.getStatus());
    assertEquals(key, reconstructed.getKey());
    assertEquals(historyForVersionFivePointZero.getReleased(), reconstructed.getLastPublished());
    assertEquals(organisation, reconstructed.getOrganisation());
    assertEquals(0, reconstructed.getRecordsPublished()); // unchanged
    // ensure reconstructed resource uses eml-5.0.xml
    assertEquals("Test Dataset Please Ignore", reconstructed.getEml().getTitle()); // changed
    assertEquals("<para>This dataset covers mosses and lichens from Russia.</para>", reconstructed.getEml().getDescription()); // changed
    // creator populated
    assertNotNull(resource.getCreator());
    assertEquals(creator, resource.getCreator());
  }

  /**
   * Simulates what happens to a resource when upgrading an IPT to IPT v2.2:
   * Ensure the resource created using IPT v2.1 loads successfully.
   * Specifically, it's important the version number gets converted from integer to major_version.minor_version format,
   * the eml, rtf, and dwca versioned files get renamed using the major_version.minor_version format, and that the
   * VersionHistory gets populated with the last published version.
   */
  @Test
  public void testLoadPre2Point2Resource() throws Exception {
    // create new resource from configuration file (resource.xml) that does not have version history
    File resourceXML = FileUtils.getClasspathFile("resources/res1/resource_v1_1.xml");
    when(mockedDataDir.resourceFile(anyString())).thenReturn(resourceXML);

    // mock returning eml-19.xml in temp directory
    File eml = File.createTempFile("eml-19", ".xml", mockedDataDir.tmpDir());
    when(mockedDataDir.resourceEmlFile(resourceDir.getName(), new BigDecimal("19"))).thenReturn(eml);

    // mock returning eml-19.0.xml in temp directory, that doesn't exist!
    File emlNew = new File(eml.getParentFile(), "eml-19.0.xml");
    assertFalse(emlNew.exists());
    when(mockedDataDir.resourceEmlFile(resourceDir.getName(), new BigDecimal("19.0"))).thenReturn(emlNew);

    // mock returning res1-19.rtf in temp directory
    File rtf = File.createTempFile("res1-19", ".rtf", mockedDataDir.tmpDir());
    when(mockedDataDir.resourceRtfFile(resourceDir.getName(), new BigDecimal("19"))).thenReturn(rtf);

    // mock returning res1-19.0.rtf in temp directory that doesn't exist!
    File rtfNew = new File(eml.getParentFile(), "res1-19.0.rtf");
    assertFalse(rtfNew.exists());
    when(mockedDataDir.resourceRtfFile(resourceDir.getName(), new BigDecimal("19.0"))).thenReturn(rtfNew);

    // mock returning dwca-19.zip in temp directory
    File dwca = File.createTempFile("dwca-19", ".zip", mockedDataDir.tmpDir());
    when(mockedDataDir.resourceDwcaFile(resourceDir.getName(), new BigDecimal("19"))).thenReturn(dwca);

    // mock returning dwca-19.0.zip in temp directory
    File dwcaNew = new File(dwca.getParentFile(), "dwca-19.0.zip");
    assertFalse(dwcaNew.exists());
    when(mockedDataDir.resourceDwcaFile(resourceDir.getName(), new BigDecimal("19.0"))).thenReturn(dwcaNew);

    ResourceManagerImpl resourceManager = getResourceManagerImpl();

    Resource loaded = resourceManager.loadFromDir(resourceDir, creator);
    assertEquals("19.0", loaded.getEmlVersion().toPlainString());
    assertEquals(1, loaded.getVersionHistory().size());
    assertEquals(IdentifierStatus.UNRESERVED, loaded.getIdentifierStatus());

    // assert files exist now
    assertTrue(emlNew.exists());
    assertTrue(rtfNew.exists());
    assertTrue(dwcaNew.exists());

    // next version?
    assertEquals("19.1", loaded.getNextVersion().toPlainString());
    // creator populated
    assertNotNull(loaded.getCreator());
    assertEquals(creator, loaded.getCreator());
  }

  /**
   * Ensure that the RSS feed does not return public but unpublished resources.
   */
  @Test
  public void testLatest() throws Exception {

    ResourceManagerImpl manager = getResourceManagerImpl();

    // public but not yet published
    Resource resource = manager.create("test", null, creator);
    VersionHistory version1 = new VersionHistory(new BigDecimal("1.0"), PublicationStatus.PUBLIC);
    version1.setReleased(null);
    resource.addVersionHistory(version1);
    assertEquals(0, manager.latest(1, 25).size());

    // public and published
    version1.setReleased(new Date());
    assertEquals(1, manager.latest(1, 25).size());

    // private but not yet published
    VersionHistory version2 = new VersionHistory(new BigDecimal("2.0"), PublicationStatus.PRIVATE);
    version2.setReleased(null);
    resource.addVersionHistory(version2);
    assertEquals(1, manager.latest(1, 25).size());

    // private and published
    version2.setReleased(new Date());
    assertEquals(0, manager.latest(1, 25).size());
  }

  @SuppressWarnings("ResultOfMethodCallIgnored")
  @Test
  public void testLoad() throws Exception {
    ResourceManagerImpl manager = spy(getResourceManagerImpl());
    // mock finding resource.xml file
    File resourceXML = FileUtils.getClasspathFile("resources/res1/resource.xml");
    when(mockedDataDir.resourceFile(anyString())).thenReturn(resourceXML);

    doReturn(new ResourceSummaryView()).when(manager).toResourceSummaryViewReconstructed(any());

    // construct resource directory with a few resources
    File resourceDirectory = FileUtils.createTempDir();
    assertTrue(resourceDirectory.exists());

    // valid resource
    File res1 = new File (resourceDirectory, "res1");
    res1.mkdir();
    File eml = new File (res1, "eml.xml");
    eml.createNewFile();
    File cfg = new File (res1, "resource.xml");
    cfg.createNewFile();
    assertTrue(res1.exists());
    assertTrue(eml.exists());
    assertTrue(cfg.exists());
    File[] files = res1.listFiles();
    assertNotNull(files);
    assertEquals(2, files.length);

    // possibly invalid resource, but we no longer delete such
    File res2 = new File (resourceDirectory, "res2");
    res2.mkdir();
    File eml2 = new File (res2, "eml.xml");
    eml2.createNewFile();
    assertTrue(res2.exists());
    assertTrue(eml2.exists());
    files = res2.listFiles();
    assertNotNull(files);
    assertEquals(1, files.length);

    // possibly invalid resource, but we no longer delete such
    File res3 = new File (resourceDirectory, "res3");
    res3.mkdir();
    File cfg3 = new File (res3, "resource.xml");
    cfg3.createNewFile();
    assertTrue(res3.exists());
    assertTrue(cfg3.exists());
    files = res3.listFiles();
    assertNotNull(files);
    assertEquals(1, files.length);

    // empty resource directory
    File res4 = new File (resourceDirectory, "res4");
    res4.mkdir();
    files = res4.listFiles();
    assertNotNull(files);
    assertEquals(0, files.length);

    // valid resource
    File res5 = new File (resourceDirectory, "res5");
    res5.mkdir();
    File cfg5 = new File (res5, "resource.xml");
    cfg5.createNewFile();
    File eml5 = new File (res5, "eml.xml");
    eml5.createNewFile();
    assertTrue(res5.exists());
    assertTrue(cfg5.exists());
    assertTrue(eml5.exists());
    files = res5.listFiles();
    assertNotNull(files);
    assertEquals(2, files.length);

    files = resourceDirectory.listFiles();
    assertNotNull(files);
    assertEquals(5, files.length);

    // load resource, ensure empty directories are cleaned up
    manager.load(resourceDirectory, creator);
    files = resourceDirectory.listFiles();
    assertNotNull(files);
    assertEquals(4, files.length);
    String[] fileNames = resourceDirectory.list();
    assertNotNull(fileNames);
    Set<String> mySet = new HashSet<>(Arrays.asList(fileNames));
    assertTrue(mySet.contains("res1"), "res1");
    assertTrue(mySet.contains("res5"), "res5");
  }

  /**
   * A resource that fails to load is listed with the reason, and doesn't stop the others from loading.
   */
  @SuppressWarnings("ResultOfMethodCallIgnored")
  @Test
  public void testLoadRecordsFailures() throws Exception {
    ResourceManagerImpl manager = spy(getResourceManagerImpl());
    File resourceDirectory = FileUtils.createTempDir();

    // valid resource
    File resourceXML = FileUtils.getClasspathFile("resources/res1/resource.xml");
    when(mockedDataDir.resourceFile(anyString())).thenReturn(resourceXML);
    doReturn(new ResourceSummaryView()).when(manager).toResourceSummaryViewReconstructed(any());
    File res1 = new File(resourceDirectory, "res1");
    res1.mkdir();
    new File(res1, "resource.xml").createNewFile();

    // broken resource: its resource.xml can't be read
    File broken = new File(resourceDirectory, "broken");
    broken.mkdir();
    new File(broken, "eml.xml").createNewFile();
    File missingXML = new File(broken, "resource.xml");
    when(mockedDataDir.resourceFile("broken")).thenReturn(missingXML);

    assertEquals(1, manager.load(resourceDirectory, creator));
    assertNotNull(manager.get("res1"));
    assertNull(manager.get("broken"));

    List<ResourceLoadFailure> failures = manager.listLoadFailures();
    assertEquals(1, failures.size());
    assertEquals("broken", failures.get(0).getShortname());
    assertTrue(failures.get(0).getReason().contains("resource.xml"), failures.get(0).getReason());
    assertNotNull(failures.get(0).getFailedAt());

    // the next load starts over
    org.apache.commons.io.FileUtils.deleteDirectory(broken);
    manager.load(resourceDirectory, creator);
    assertTrue(manager.listLoadFailures().isEmpty());
  }

  /**
   * A resource that failed to load can be loaded again once it's fixed, other shortnames are refused.
   */
  @SuppressWarnings("ResultOfMethodCallIgnored")
  @Test
  public void testRetryLoad() throws Exception {
    ResourceManagerImpl manager = spy(getResourceManagerImpl());
    File resourceDirectory = FileUtils.createTempDir();
    when(mockedDataDir.dataFile(DataDir.RESOURCES_DIR)).thenReturn(resourceDirectory);
    doReturn(new ResourceSummaryView()).when(manager).toResourceSummaryViewReconstructed(any());
    File validXML = FileUtils.getClasspathFile("resources/res1/resource.xml");
    when(mockedDataDir.resourceFile(anyString())).thenReturn(validXML);

    File res1 = new File(resourceDirectory, "res1");
    res1.mkdir();
    new File(res1, "resource.xml").createNewFile();
    File broken = new File(resourceDirectory, "broken");
    broken.mkdir();
    File brokenXML = new File(broken, "resource.xml");
    Files.writeString(brokenXML.toPath(), "<resource><broken");
    when(mockedDataDir.resourceFile("broken")).thenReturn(brokenXML);

    manager.load(resourceDirectory, creator);
    assertEquals(1, manager.listLoadFailures().size());

    // only resources that failed to load
    assertThrows(IllegalArgumentException.class, () -> manager.retryLoad("res1", creator));
    assertThrows(IllegalArgumentException.class, () -> manager.retryLoad("../res1", creator));
    assertThrows(IllegalArgumentException.class, () -> manager.retryLoad(null, creator));

    // still broken: stays in the list
    assertThrows(InvalidConfigException.class, () -> manager.retryLoad("broken", creator));
    assertEquals(1, manager.listLoadFailures().size());
    assertNull(manager.get("broken"));

    // fixed
    when(mockedDataDir.resourceFile("broken")).thenReturn(validXML);
    Resource loaded = manager.retryLoad("broken", creator);
    assertEquals("broken", loaded.getShortname());
    assertSame(loaded, manager.get("broken"));
    assertTrue(manager.listLoadFailures().isEmpty());

    org.apache.commons.io.FileUtils.deleteDirectory(resourceDirectory);
  }

  @Test
  public void testFailureReason() {
    Exception root = new IllegalStateException("first line\n---- Debugging information ----\nmore");
    Exception wrapped = new InvalidConfigException(InvalidConfigException.TYPE.RESOURCE_CONFIG,
        "Cannot read resource configuration for x: " + root.getMessage(), root);
    assertEquals("first line", ResourceManagerImpl.failureReason(wrapped));
    assertEquals("NullPointerException", ResourceManagerImpl.failureReason(new NullPointerException()));
    assertEquals(500, ResourceManagerImpl.failureReason(new RuntimeException("a".repeat(600))).length());
  }
}
