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
package org.gbif.ipt.service.admin.impl;

import org.gbif.dwc.terms.DwcTerm;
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
import org.gbif.ipt.model.BulkPublication;
import org.gbif.ipt.model.Extension;
import org.gbif.ipt.model.ExtensionMapping;
import org.gbif.ipt.model.Organisation;
import org.gbif.ipt.model.PropertyMapping;
import org.gbif.ipt.model.Resource;
import org.gbif.ipt.model.Source;
import org.gbif.ipt.model.TextFileSource;
import org.gbif.ipt.model.User;
import org.gbif.ipt.model.datapackage.metadata.col.ColMetadata;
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
import org.gbif.ipt.service.PublicationException;
import org.gbif.ipt.service.admin.DataPackageSchemaManager;
import org.gbif.ipt.service.admin.ExtensionManager;
import org.gbif.ipt.service.admin.RegistrationManager;
import org.gbif.ipt.service.admin.UserAccountManager;
import org.gbif.ipt.service.admin.VocabulariesManager;
import org.gbif.ipt.service.manage.InferredMetadataManager;
import org.gbif.ipt.service.manage.MetadataReader;
import org.gbif.ipt.service.manage.PhylogeneticTreeManager;
import org.gbif.ipt.service.manage.PublishingCheckService;
import org.gbif.ipt.service.manage.ResourceImportService;
import org.gbif.ipt.service.manage.ResourceLoader;
import org.gbif.ipt.service.manage.ResourceManager;
import org.gbif.ipt.service.manage.ResourceMetadataLoader;
import org.gbif.ipt.service.manage.ResourcePersister;
import org.gbif.ipt.service.manage.ResourcePublicationManager;
import org.gbif.ipt.service.manage.ResourceTypeService;
import org.gbif.ipt.service.manage.ResourceVersioningService;
import org.gbif.ipt.service.manage.SourceManager;
import org.gbif.ipt.service.manage.impl.ResourceConvertersManager;
import org.gbif.ipt.service.manage.impl.ResourceDoiServiceImpl;
import org.gbif.ipt.service.manage.impl.ResourceImportServiceImpl;
import org.gbif.ipt.service.manage.impl.ResourceLoaderImpl;
import org.gbif.ipt.service.manage.impl.ResourceManagerImpl;
import org.gbif.ipt.service.manage.impl.ResourceManagerImplTest;
import org.gbif.ipt.service.manage.impl.ResourceMetadataLoaderImpl;
import org.gbif.ipt.service.manage.impl.ResourcePublicationManagerImpl;
import org.gbif.ipt.service.manage.impl.ResourceTypeServiceImpl;
import org.gbif.ipt.service.manage.impl.ResourceVersioningServiceImpl;
import org.gbif.ipt.service.manage.impl.XStreamResourcePersister;
import org.gbif.ipt.service.registry.RegistryManager;
import org.gbif.ipt.struts2.SimpleTextProvider;
import org.gbif.ipt.task.Eml2Rtf;
import org.gbif.ipt.task.GenerateDarwinCoreDataPackageFactory;
import org.gbif.ipt.task.GenerateDataPackageFactory;
import org.gbif.ipt.task.GenerateDwcaFactory;
import org.gbif.ipt.task.ReportHandler;
import org.gbif.ipt.validation.DataPackageMetadataValidator;
import org.gbif.ipt.validation.EmlValidator;
import org.gbif.metadata.eml.ipt.EmlFactory;
import org.gbif.metadata.eml.ipt.model.Eml;
import org.gbif.utils.HttpClient;
import org.gbif.utils.file.FileUtils;

import jakarta.inject.Provider;
import java.io.File;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import javax.xml.parsers.SAXParserFactory;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class BulkPublicationManagerImplTest extends IptBaseTest {

  private static final String DATASET_SUBTYPE_SPECIMEN_IDENTIFIER = "specimen";
  private static final String RESOURCE_SHORTNAME = "res2";

  private BulkPublicationManagerImpl manager;
  private ResourceManager resourceManager;
  private ResourcePublicationManagerImpl publicationManager;
  private final DataPackageMetadataValidator mockDataPackageMetadataValidator = mock(DataPackageMetadataValidator.class);

  private final AppConfig mockAppConfig = MockAppConfig.buildMock();
  private final VocabulariesManager mockVocabulariesManager = mock(VocabulariesManager.class);
  private final UserAccountManager mockUserAccountManager = mock(UserAccountManager.class);
  private final UserEmailConverter mockEmailConverter = new UserEmailConverter(mockUserAccountManager);
  private final RegistrationManager mockRegistrationManager = mock(RegistrationManager.class);
  private final OrganisationKeyConverter mockOrganisationKeyConverter = new OrganisationKeyConverter(mockRegistrationManager);
  private final SourceManager mockSourceManager = mock(SourceManager.class);
  private final RegistryManager mockRegistryManager = MockRegistryManager.buildMock();
  private final GenerateDwcaFactory mockDwcaFactory = mock(GenerateDwcaFactory.class);
  private final Eml2Rtf mockEml2Rtf = mock(Eml2Rtf.class);
  private final SimpleTextProvider mockSimpleTextProvider = mock(SimpleTextProvider.class);
  private final DataDir mockedDataDir = MockDataDir.buildMock();
  private final BaseAction baseAction = new BaseAction(mockSimpleTextProvider, mockAppConfig, mockRegistrationManager);

  private User creator;

  @TempDir
  File resourceDir;

  @BeforeEach
  public void setup() throws Exception {
    resourceManager = getResourceManagerImpl();
    publicationManager = getResourcePublicationManagerImpl(resourceManager);
    // prepare and add resource
    Resource resource = getNonRegisteredMetadataOnlyResource();
    // ensure resource has mandatory metadata filled in, meaning its EML validates and it has a valid publishing org
    Eml eml = EmlFactory.build(FileUtils.classpathStream("data/eml.xml"));
    eml.setEmlVersion(BigDecimal.valueOf(3.0));
    eml.setPreviousEmlVersion(BigDecimal.valueOf(1.0));
    resource.setEml(eml);
    // assign publishing organisation to resource
    Organisation o = new Organisation();
    o.setName("TestOrg");
    o.setKey(UUID.randomUUID().toString());
    resource.setOrganisation(o);

    // mock successful lookup for organization by key (done by RegistrationManager in EmlValidator)
    RegistrationManager mockRegistrationManager = mock(RegistrationManager.class);
    when(mockRegistrationManager.get(any(UUID.class))).thenReturn(o);

    resourceManager.save(resource);
    // mock generateDwca() throwing PublicationException, not actually possible, but used to test failed publications
    GenerateDwcaFactory mockDwcaFactory = publicationManager.getDwcaFactory();
    when(mockDwcaFactory.create(any(Resource.class), any(ReportHandler.class)))
        .thenThrow(new PublicationException(PublicationException.TYPE.DWCA, "Mock exception"));

    // mock finding versioned EML file - not important which one
    File emlXML = File.createTempFile("eml-1.1", ".xml");
    when(mockedDataDir.resourceEmlFile(anyString(), any(BigDecimal.class))).thenReturn(emlXML);

    // mock finding versioned RTF file - not important which one
    File rtf = File.createTempFile("short-1.1", ".rtf");
    when(mockedDataDir.resourceRtfFile(anyString(), any(BigDecimal.class))).thenReturn(rtf);

    manager = new BulkPublicationManagerImpl(
        mock(AppConfig.class),
        mock(SimpleTextProvider.class),
        mockRegistrationManager,
        resourceManager,
        publicationManager,
        new PublishingCheckService(
            new EmlValidator(mock(AppConfig.class), mockRegistrationManager, mock(SimpleTextProvider.class)),
            mockDataPackageMetadataValidator, mockRegistrationManager));
  }

  /**
   * Starts a run with all resources and waits until it has finished.
   */
  private BulkPublication runAll() throws InterruptedException {
    BulkPublication run = manager.start(BulkPublication.Scope.ALL, null, null, "Admin");
    long until = System.currentTimeMillis() + 10_000;
    while (!run.isFinished() && System.currentTimeMillis() < until) {
      Thread.sleep(20);
    }
    assertTrue(run.isFinished(), "the run should have finished");
    return run;
  }

  private BulkPublication.Item item(BulkPublication run) {
    return run.getItems().stream().filter(i -> RESOURCE_SHORTNAME.equals(i.getShortname())).findFirst().orElseThrow();
  }

  @Test
  public void testRunFailsOnPublish() throws Exception {
    Resource resource = resourceManager.get(RESOURCE_SHORTNAME);

    // make a few pre-publication assertions
    assertEquals(BigDecimal.valueOf(1.0), resource.getReplacedMetadataVersion());
    assertEquals(BigDecimal.valueOf(3.0), resource.getEmlVersion());
    assertEquals(BigDecimal.valueOf(3.0), resource.getEml().getEmlVersion());

    // populate a source mapping and assign it to resource
    ExtensionMapping em = new ExtensionMapping();
    Source src = new TextFileSource();
    src.setProcessing(false);
    em.setSource(src);
    PropertyMapping pm = new PropertyMapping();
    pm.setTerm(DwcTerm.occurrenceID);
    pm.setIndex(1);
    Set<PropertyMapping> fields = new HashSet<>();
    fields.add(pm);
    em.setFields(fields);
    // the record ID column, which a saved mapping also writes to occurrenceID
    em.setIdColumn(1);
    Extension extension = new Extension();
    extension.setRowType(Constants.DWC_ROWTYPE_OCCURRENCE);
    em.setExtension(extension);
    resource.addMapping(em);

    // trigger bulk publication
    BulkPublication run = runAll();

    // the failure is the resource's result, with the reason
    assertEquals(BulkPublication.State.FAILED, item(run).getState());
    assertEquals("Mock exception", item(run).getError());
    assertFalse(manager.isRunning());
    // a single failure captured for the resource
    assertEquals(1, publicationManager.getProcessFailures().size());
    assertEquals(1, publicationManager.getProcessFailures().get(RESOURCE_SHORTNAME).size());
    assertFalse(publicationManager.hasMaxProcessFailures(resource));
    assertEquals(BigDecimal.valueOf(3.0), resource.getEml().getEmlVersion());
    assertNull(resource.getNextPublished());
    assertNull(resource.getLastPublished());

    // run again - a manual bulk publish gives the resource a fresh start (#3191),
    // so the previous failure is cleared and only the new one is recorded
    runAll();
    assertFalse(publicationManager.hasMaxProcessFailures(resource));
    assertEquals(1, publicationManager.getProcessFailures().get(RESOURCE_SHORTNAME).size());

    // repeated bulk publications never disable the resource, regardless of how often publishing fails
    runAll();
    assertFalse(publicationManager.hasMaxProcessFailures(resource));
    assertEquals(1, publicationManager.getProcessFailures().size());

    // once more - still a fresh start, still not disabled
    runAll();
    assertFalse(publicationManager.hasMaxProcessFailures(resource));
    assertEquals(1, publicationManager.getProcessFailures().get(RESOURCE_SHORTNAME).size());
  }

  /**
   * Like on the resource overview, a resource without its mandatory metadata isn't published.
   */
  @Test
  public void testRunSkipsResourceWithInvalidMetadata() throws Exception {
    Resource resource = resourceManager.get(RESOURCE_SHORTNAME);
    resource.setEml(new Eml());

    assertEquals(List.of("manage.overview.attention.basicMetadata"), manager.notReady(resource).getTextKeys());
    BulkPublication run = runAll();

    assertEquals(BulkPublication.State.SKIPPED, item(run).getState());
    assertEquals(BulkPublication.NotReady.Kind.BLOCKED, item(run).getNotReady().getKind());
    assertNull(resource.getLastPublished());
    assertTrue(publicationManager.getProcessFailures().isEmpty());
  }

  /**
   * Like on the resource overview, a resource without a publishing organization isn't published (#3366).
   */
  @Test
  public void testRunSkipsResourceWithoutOrganisation() throws Exception {
    Resource resource = resourceManager.get(RESOURCE_SHORTNAME);
    resource.setOrganisation(null);

    BulkPublication run = runAll();

    assertEquals(BulkPublication.State.SKIPPED, item(run).getState());
    assertTrue(item(run).getNotReady().getTextKeys().contains("manage.overview.attention.noOrganisation"),
        item(run).getNotReady().toString());
    assertNull(resource.getLastPublished());
  }

  /**
   * Like on the resource overview, a data package without mappings isn't published, even with valid metadata.
   */
  @Test
  public void testRunSkipsDataPackageWithoutMappings() throws Exception {
    Resource resource = resourceManager.get(RESOURCE_SHORTNAME);
    resource.setCoreType(Constants.COL_DP);
    resource.setDataPackageIdentifier("http://rs.gbif.org/data-packages/coldp");
    resource.setDataPackageMetadata(new ColMetadata());
    when(mockDataPackageMetadataValidator.isValid(resource)).thenReturn(true);

    BulkPublication run = runAll();

    // no sources either: the overview says there is no data yet
    assertEquals(List.of("manage.overview.attention.noSources"), item(run).getNotReady().getTextKeys());
    assertNull(resource.getLastPublished());
    assertTrue(publicationManager.getProcessFailures().isEmpty());
  }

  /**
   * Like on the resource overview, a DwC-DP's metadata is its EML.
   */
  @Test
  public void testRunValidatesDwcDpMetadataAsEml() throws Exception {
    Resource resource = resourceManager.get(RESOURCE_SHORTNAME);
    resource.setCoreType(Constants.DWC_DP);
    resource.setDataPackageIdentifier("http://rs.gbif.org/data-packages/dwc-dp");

    runAll();

    verify(mockDataPackageMetadataValidator, never()).isValid(any(Resource.class));
  }

  /**
   * "Selected" or "excluding" with nothing picked: nothing or everything, not a NullPointerException.
   */
  @Test
  public void testScopeWithoutPickedResources() {
    assertTrue(manager.resourcesInScope(BulkPublication.Scope.SELECTED, null, null).isEmpty());
    assertEquals(1, manager.resourcesInScope(BulkPublication.Scope.EXCLUDED, null, null).size());
    assertEquals(1, manager.resourcesInScope(BulkPublication.Scope.SELECTED, Collections.singletonList(RESOURCE_SHORTNAME), null).size());
    assertTrue(manager.resourcesInScope(BulkPublication.Scope.EXCLUDED, null, Collections.singletonList(RESOURCE_SHORTNAME)).isEmpty());
    // never published, so it's changed
    assertEquals(1, manager.resourcesInScope(BulkPublication.Scope.CHANGED, null, null).size());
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
    JdbcSupport support = TestBeanProvider.provideJdbcSupport();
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

    // mock finding dwca.zip file that does not exist
    when(mockedDataDir.resourceDwcaFile(anyString())).thenReturn(new File("dwca.zip"));

    ResourceVersioningService resourceVersioningService = new ResourceVersioningServiceImpl(mockedDataDir);
    ResourceTypeService resourceTypeService = new ResourceTypeServiceImpl(mockVocabulariesManager);

    // a reference to the resource manager, the manager is created in the end
    AtomicReference<ResourceManager> resourceManagerRef = new AtomicReference<>();

    jakarta.inject.Provider<ResourceManager> resourceManagerProvider = mock(Provider.class);
    when(resourceManagerProvider.get()).thenAnswer(invocation -> resourceManagerRef.get());

    MetadataReader mockMetadataReader = mock(MetadataReader.class);
    ResourceImportService mockResourceImportService = new ResourceImportServiceImpl(
        mockedDataDir,
        mockSourceManager,
        extensionManager,
        mockSchemaManager,
        mockMetadataReader,
        resourceManagerProvider,
        mock(PhylogeneticTreeManager.class));

    ResourceMetadataLoader resourceMetadataLoader = new ResourceMetadataLoaderImpl(mockedDataDir, mockMetadataReader);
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

  public ResourcePublicationManagerImpl getResourcePublicationManagerImpl(ResourceManager resourceManager) throws Exception {
    // mock the cfg
    when(mockAppConfig.getBaseUrl()).thenReturn("http://localhost:7001/ipt");
    // mock resource link used as EML GUID
    when(mockAppConfig.getResourceGuid("bees")).thenReturn("http://localhost:7001/ipt/resource?id=bees");
    when(mockAppConfig.getResourceGuid("res2")).thenReturn("http://localhost:7001/ipt/resource?id=res2");

    // mock finding dwca.zip file that does not exist
    when(mockedDataDir.resourceDwcaFile(anyString())).thenReturn(new File("dwca.zip"));

    return new ResourcePublicationManagerImpl(
        mockAppConfig,
        mockedDataDir,
        resourceManager,
        mockRegistryManager,
        mockRegistrationManager,
        mockEml2Rtf,
        mockDwcaFactory,
        mock(GenerateDataPackageFactory.class),
        mock(GenerateDarwinCoreDataPackageFactory.class),
        mockSimpleTextProvider,
        mock(InferredMetadataManager.class),
        new ResourceDoiServiceImpl(mockAppConfig, mockedDataDir, mockRegistrationManager));
  }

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
}
