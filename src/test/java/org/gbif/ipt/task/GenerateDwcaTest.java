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
package org.gbif.ipt.task;

import org.gbif.api.model.common.DOI;
import org.gbif.dwc.Archive;
import org.gbif.dwc.ArchiveFile;
import org.gbif.dwc.DwcFiles;
import org.gbif.dwc.record.Record;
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
import org.gbif.ipt.model.Extension;
import org.gbif.ipt.model.FileSource;
import org.gbif.ipt.model.PropertyMapping;
import org.gbif.ipt.model.Resource;
import org.gbif.ipt.model.User;
import org.gbif.ipt.model.converter.ConceptTermConverter;
import org.gbif.ipt.model.converter.DataPackageFieldConverter;
import org.gbif.ipt.model.converter.DataPackageIdentifierConverter;
import org.gbif.ipt.model.converter.TableSchemaNameConverter;
import org.gbif.ipt.model.converter.ExtensionRowTypeConverter;
import org.gbif.ipt.model.converter.JdbcInfoConverter;
import org.gbif.ipt.model.converter.OrganisationKeyConverter;
import org.gbif.ipt.model.converter.PasswordEncrypter;
import org.gbif.ipt.model.converter.UserEmailConverter;
import org.gbif.ipt.model.factory.ExtensionFactory;
import org.gbif.ipt.model.factory.ThesaurusHandlingRule;
import org.gbif.ipt.model.voc.IdentifierStatus;
import org.gbif.ipt.service.admin.DataPackageSchemaManager;
import org.gbif.ipt.service.admin.ExtensionManager;
import org.gbif.ipt.service.admin.RegistrationManager;
import org.gbif.ipt.service.admin.UserAccountManager;
import org.gbif.ipt.service.admin.VocabulariesManager;
import org.gbif.ipt.service.admin.impl.ExtensionsHolder;
import org.gbif.ipt.service.admin.impl.VocabulariesManagerImpl;
import org.gbif.ipt.service.file.FileStoreManager;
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
import org.gbif.ipt.service.manage.impl.ResourceConvertersManager;
import org.gbif.ipt.service.manage.impl.ResourceImportServiceImpl;
import org.gbif.ipt.service.manage.impl.ResourceLoaderImpl;
import org.gbif.ipt.service.manage.impl.ResourceManagerImpl;
import org.gbif.ipt.service.manage.impl.ResourceMetadataLoaderImpl;
import org.gbif.ipt.service.manage.impl.ResourcePublicationManagerImpl;
import org.gbif.ipt.service.manage.impl.ResourceTypeServiceImpl;
import org.gbif.ipt.service.manage.impl.ResourceVersioningServiceImpl;
import org.gbif.ipt.service.manage.impl.SourceManagerImpl;
import org.gbif.ipt.service.manage.impl.XStreamResourcePersister;
import org.gbif.ipt.service.registry.RegistryManager;
import org.gbif.ipt.struts2.SimpleTextProvider;
import org.gbif.utils.HttpClient;
import org.gbif.utils.file.ClosableIterator;
import org.gbif.utils.file.CompressionUtil;
import org.gbif.utils.file.FileUtils;

import jakarta.validation.constraints.NotNull;
import jakarta.inject.Provider;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicReference;
import javax.xml.parsers.SAXParserFactory;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class GenerateDwcaTest extends IptBaseTest {

  private static final String RESOURCE_SHORTNAME = "res1";
  private static final String VERSIONED_ARCHIVE_FILENAME = "dwca-3.0.zip";

  private GenerateDwca generateDwca;
  private Resource resource;
  private User creator;
  private ReportHandler mockHandler;
  private final DataDir mockDataDir = MockDataDir.buildMock();
  private final AppConfig mockAppConfig = MockAppConfig.buildMock();
  private SourceManager mockSourceManager;
  private final VocabulariesManager mockVocabulariesManager = mock(VocabulariesManager.class);
  @TempDir
  private File tmpDataDir;
  @TempDir
  private File resourceDir;

  @BeforeEach
  public void init() {
    when(mockDataDir.dataFile(DataDir.RESOURCES_DIR)).thenReturn(resourceDir);

    // populate HashMap from basisOfRecord vocabulary, with lowercase keys (used in basisOfRecord validation)
    Map<String, String> basisOfRecords = new HashMap<>();
    basisOfRecords.put("preservedspecimen", "Preserved Specimen");
    basisOfRecords.put("fossilspecimen", "Fossil Specimen");
    basisOfRecords.put("livingspecimen", "Living Specimen");
    basisOfRecords.put("humanobservation", "Human Observation");
    basisOfRecords.put("machineobservation", "Machine Observation");
    basisOfRecords.put("materialsample", "Material Sample");
    basisOfRecords.put("occurrence", "Occurrence");

    when(
        mockVocabulariesManager.getI18nVocab(Constants.VOCAB_URI_BASIS_OF_RECORDS, Locale.ENGLISH.getLanguage(), false))
        .thenReturn(basisOfRecords);

    // create resource, version 3.0
    resource = new Resource();
    resource.setShortname(RESOURCE_SHORTNAME);
    resource.setMetadataVersion(new BigDecimal("3.0"));

    // create user
    creator = new User();
    creator.setFirstname("Leonardo");
    creator.setLastname("Pisano");
    creator.setEmail("fi@liberabaci.com");
    creator.setLastLoginToNow();
    creator.setRole(User.Role.Manager);
    creator.setPassword("011235813");

    mockHandler = mock(ResourcePublicationManagerImpl.class);

    File publicationLogFile = new File(resourceDir, DataDir.PUBLICATION_LOG_FILENAME);

    // publication log file
    when(mockDataDir.resourcePublicationLogFile(RESOURCE_SHORTNAME)).thenReturn(publicationLogFile);

    // tmp directory
    when(mockDataDir.tmpDir()).thenReturn(tmpDataDir);

    // archival mode on
    when(mockAppConfig.isArchivalMode()).thenReturn(true);
  }

  /**
   * A resource with no core is expected to throw a GeneratorException.
   */
  @Test
  public void testResourceWithNoCore() throws Exception {
    generateDwca = new GenerateDwca(resource, mockHandler, mockDataDir, mock(SourceManager.class), mockAppConfig,
        mock(VocabulariesManager.class));
    assertThrows(GeneratorException.class, () -> generateDwca.call());
  }

  /**
   * A cancelled generator stops at its next check, even though its thread was never interrupted.
   */
  @Test
  public void testCancelledWithoutInterrupt() throws Exception {
    File resourceXML = FileUtils.getClasspathFile("resources/res1/resource.xml");
    File occurrence = FileUtils.getClasspathFile("resources/res1/occurrence.txt");
    Resource resource = getResource(resourceXML, occurrence);

    generateDwca = new GenerateDwca(resource, mockHandler, mockDataDir, mockSourceManager, mockAppConfig,
        mockVocabulariesManager);
    generateDwca.cancel();

    assertThrows(InterruptedException.class, () -> generateDwca.call());
  }

  @Test
  public void testGenerateWithPhylogeneticTreeFile() throws Exception {
    File resourceXML = FileUtils.getClasspathFile("resources/res1/resource.xml");
    File occurrence = FileUtils.getClasspathFile("resources/res1/occurrence.txt");
    Resource resource = getResource(resourceXML, occurrence);

    File treesDir = FileUtils.createTempDir();
    org.apache.commons.io.FileUtils.writeStringToFile(new File(treesDir, "global_tree.nwk"), "(A,B);",
        StandardCharsets.UTF_8);
    // not a tree file: neither validated nor added to the archive
    org.apache.commons.io.FileUtils.writeStringToFile(new File(treesDir, ".DS_Store"), "Bud1",
        StandardCharsets.UTF_8);
    // the DataDir mock is shared, don't leave tree files in other tests' archives
    when(mockDataDir.resourcePhylogeneticTreesDir(RESOURCE_SHORTNAME)).thenReturn(treesDir);
    try {
      generateDwca = new GenerateDwca(resource, mockHandler, mockDataDir, mockSourceManager, mockAppConfig,
          mockVocabulariesManager);
      generateDwca.call();
    } finally {
      when(mockDataDir.resourcePhylogeneticTreesDir(RESOURCE_SHORTNAME)).thenReturn(null);
    }

    // the tree file is at the root of the archive, next to the data files
    File dir = FileUtils.createTempDir();
    CompressionUtil.decompressFile(dir, new File(resourceDir, VERSIONED_ARCHIVE_FILENAME), true);
    assertEquals("(A,B);", org.apache.commons.io.FileUtils.readFileToString(new File(dir, "global_tree.nwk"),
        StandardCharsets.UTF_8));
    assertFalse(new File(dir, ".DS_Store").exists());
    assertEquals(DwcTerm.Occurrence, DwcFiles.fromLocation(dir.toPath()).getCore().getRowType());
  }

  @Test
  public void testGenerateWithInvalidPhylogeneticTreeFile() throws Exception {
    File resourceXML = FileUtils.getClasspathFile("resources/res1/resource.xml");
    File occurrence = FileUtils.getClasspathFile("resources/res1/occurrence.txt");
    Resource resource = getResource(resourceXML, occurrence);

    File treesDir = FileUtils.createTempDir();
    org.apache.commons.io.FileUtils.writeStringToFile(new File(treesDir, "global_tree.nwk"),
        "(A:0.1,B:1.884795486e_05);", StandardCharsets.UTF_8);
    // the DataDir mock is shared, don't leave tree files in other tests' archives
    when(mockDataDir.resourcePhylogeneticTreesDir(RESOURCE_SHORTNAME)).thenReturn(treesDir);
    try {
      generateDwca = new GenerateDwca(resource, mockHandler, mockDataDir, mockSourceManager, mockAppConfig,
          mockVocabulariesManager);
      GeneratorException e = assertThrows(GeneratorException.class, () -> generateDwca.call());
      assertTrue(e.getMessage().contains("global_tree.nwk"), e.getMessage());
      assertTrue(e.getMessage().contains("1.884795486e_05"), e.getMessage());
    } finally {
      when(mockDataDir.resourcePhylogeneticTreesDir(RESOURCE_SHORTNAME)).thenReturn(null);
    }
  }

  @Test
  public void testGenerateCoreFromSingleSourceFile() throws Exception {
    // retrieve sample zipped resource XML configuration file
    File resourceXML = FileUtils.getClasspathFile("resources/res1/resource.xml");
    // create resource from single source file (with empty line as last line)
    File occurrence = FileUtils.getClasspathFile("resources/res1/occurrence.txt");
    Resource resource = getResource(resourceXML, occurrence);

    generateDwca = new GenerateDwca(resource, mockHandler, mockDataDir, mockSourceManager, mockAppConfig,
        mockVocabulariesManager);
    Map<String, Long> recordsByExtension = generateDwca.call();
    // count for occurrence core only
    assertEquals(1, recordsByExtension.size());

    // 2 rows in core file
    String coreRowType = resource.getCoreRowType();
    assertEquals(Constants.DWC_ROWTYPE_OCCURRENCE, coreRowType);
    long recordCount = recordsByExtension.get(resource.getCoreRowType());
    assertEquals(2, recordCount);

    // confirm existence of versioned (archived) DwC-A "dwca-3.0.zip"
    File versionedDwca = new File(resourceDir, VERSIONED_ARCHIVE_FILENAME);
    assertTrue(versionedDwca.exists());

    // investigate the DwC-A
    File dir = FileUtils.createTempDir();
    CompressionUtil.decompressFile(dir, versionedDwca, true);

    Archive archive = DwcFiles.fromLocation(dir.toPath());
    assertEquals(DwcTerm.Occurrence, archive.getCore().getRowType());
    assertEquals(0, archive.getCore().getId().getIndex().intValue());
    assertEquals(4, archive.getCore().getFieldsSorted().size());

    // confirm order of fields appear honors order of Occurrence Core Extension
    assertEquals("basisOfRecord", archive.getCore().getFieldsSorted().get(0).getTerm().simpleName());
    assertEquals("occurrenceID", archive.getCore().getFieldsSorted().get(1).getTerm().simpleName());
    assertEquals("scientificName", archive.getCore().getFieldsSorted().get(2).getTerm().simpleName());
    assertEquals("kingdom", archive.getCore().getFieldsSorted().get(3).getTerm().simpleName());

    // confirm data written to file
    ArchiveFile coreFile = archive.getCore();
    ClosableIterator<Record> iterator = coreFile.iterator();
    // 1st record
    Record record = iterator.next();
    assertEquals("1", record.column(0));
    assertEquals("occurrence", record.column(1));
    assertEquals("1", record.column(2));
    assertEquals("puma concolor", record.column(3));
    assertEquals("occurrence", record.column(4));
    // 2nd record
    record = iterator.next();
    assertEquals("2", record.column(0));
    assertEquals("occurrence", record.column(1));
    assertEquals("2", record.column(2));
    assertEquals("pumm:concolor", record.column(3));
    assertEquals("occurrence", record.column(4));
    iterator.close();

    // since basisOfRecord was occurrence, and this is ambiguous, there should be a warning message!
    boolean foundWarningAboutAmbiguousBOR = false;
    // since there was an empty line at bottom of file, there should be a warning message!
    boolean foundWarningAboutEmptyLine = false;
    for (TaskMessage msg : generateDwca.report().getMessages()) {
      if (msg.getMessage().startsWith("2 line(s) use ambiguous basisOfRecord")) {
        foundWarningAboutAmbiguousBOR = true;
      } else if (msg.getMessage().startsWith("1 empty line(s) skipped")) {
        foundWarningAboutEmptyLine = true;
      }
    }
    assertTrue(foundWarningAboutAmbiguousBOR);
    assertTrue(foundWarningAboutEmptyLine);
  }

  /**
   * Confirm resource DOI used for datasetID, when setting "doi used for DatasetID" has been turned on in the extension
   * mapping.
   */
  @Test
  public void testGenerateCoreFromSingleSourceFileDOIForDatasetID() throws Exception {
    // retrieve sample zipped resource XML configuration file, where setting "doi used for datasetID" has been turned on
    File resourceXML = FileUtils.getClasspathFile("resources/res1/resource_doi_dataset_id.xml");
    // create resource from single source file
    File occurrence = FileUtils.getClasspathFile("resources/res1/occurrence_doi_dataset_id.txt");
    // set DOI
    Resource resource = getResource(resourceXML, occurrence);
    resource.setDoi(new DOI("10.5072/gc8gqc"));
    resource.setIdentifierStatus(IdentifierStatus.PUBLIC_PENDING_PUBLICATION);
    // assert DOI set properly
    assertNotNull(resource.getDoi());
    assertEquals("10.5072/gc8gqc", resource.getDoi().getDoiName());
    assertEquals(IdentifierStatus.PUBLIC_PENDING_PUBLICATION, resource.getIdentifierStatus());

    generateDwca = new GenerateDwca(resource, mockHandler, mockDataDir, mockSourceManager, mockAppConfig,
        mockVocabulariesManager);
    Map<String, Long> recordsByExtension = generateDwca.call();
    // count for occurrence core only
    assertEquals(1, recordsByExtension.size());

    // 2 rows in core file
    String coreRowType = resource.getCoreRowType();
    assertEquals(Constants.DWC_ROWTYPE_OCCURRENCE, coreRowType);
    long recordCount = recordsByExtension.get(resource.getCoreRowType());
    assertEquals(2, recordCount);

    // confirm existence of versioned (archived) DwC-A "dwca-3.0.zip"
    File versionedDwca = new File(resourceDir, VERSIONED_ARCHIVE_FILENAME);
    assertTrue(versionedDwca.exists());

    // investigate the DwC-A
    File dir = FileUtils.createTempDir();
    CompressionUtil.decompressFile(dir, versionedDwca, true);

    Archive archive = DwcFiles.fromLocation(dir.toPath());
    assertEquals(DwcTerm.Occurrence, archive.getCore().getRowType());
    assertEquals(0, archive.getCore().getId().getIndex().intValue());
    assertEquals(5, archive.getCore().getFieldsSorted().size());

    // confirm order of fields appear honors order of Occurrence Core Extension
    assertEquals("datasetID", archive.getCore().getFieldsSorted().get(0).getTerm().simpleName());
    assertEquals("basisOfRecord", archive.getCore().getFieldsSorted().get(1).getTerm().simpleName());
    assertEquals("occurrenceID", archive.getCore().getFieldsSorted().get(2).getTerm().simpleName());
    assertEquals("scientificName", archive.getCore().getFieldsSorted().get(3).getTerm().simpleName());
    assertEquals("kingdom", archive.getCore().getFieldsSorted().get(4).getTerm().simpleName());

    // confirm data written to file
    ArchiveFile coreFile = archive.getCore();
    ClosableIterator<Record> iterator = coreFile.iterator();
    // 1st record
    Record record = iterator.next();
    assertEquals("1", record.column(0));
    assertEquals("doi:10.5072/gc8gqc", record.column(1)); // confirm resource DOI used for datasetID
    assertEquals("occurrence", record.column(2));
    assertEquals("1", record.column(3));
    assertEquals("puma concolor", record.column(4));
    assertEquals("occurrence", record.column(5));

    // 2nd record
    record = iterator.next();
    assertEquals("2", record.column(0));
    assertEquals("doi:10.5072/gc8gqc", record.column(1)); // confirm resource DOI used for datasetID
    assertEquals("occurrence", record.column(2));
    assertEquals("2", record.column(3));
    assertEquals("pumm:concolor", record.column(4));
    assertEquals("occurrence", record.column(5));
    iterator.close();
  }

  /**
   * An occurrence core without occurrenceID and without institutionCode, collectionCode and catalogNumber: GBIF
   * can't tell the records apart, so it is expected to throw a GeneratorException (#3109).
   */
  @Test
  public void testValidateCoreFromSingleSourceFileNoIdNoCatalogueCodes() throws Exception {
    File resourceXML = FileUtils.getClasspathFile("resources/res1/resource_no_id_mapped.xml");
    File occurrence = FileUtils.getClasspathFile("resources/res1/occurrence_non_unique_ids.txt");
    Resource resource = getResource(resourceXML, occurrence);

    generateDwca = new GenerateDwca(resource, mockHandler, mockDataDir, mockSourceManager, mockAppConfig,
        mockVocabulariesManager);
    GeneratorException e = assertThrows(GeneratorException.class, () -> generateDwca.call());
    assertTrue(e.getMessage().contains("catalogNumber"), e.getMessage());
  }

  /**
   * An occurrence core without occurrenceID, whose catalogNumber is missing on a line, is expected to throw a
   * GeneratorException (#3109).
   */
  @Test
  public void testValidateCoreFromSingleSourceFileNoIdMissingCatalogNumber() throws Exception {
    // catalogNumber comes from the id column
    File resourceXML = FileUtils.getClasspathFile("resources/res1/resource_no_id_catalogue_codes_from_id.xml");
    File occurrence = FileUtils.getClasspathFile("resources/res1/occurrence_missing_ids.txt");
    Resource resource = getResource(resourceXML, occurrence);

    generateDwca = new GenerateDwca(resource, mockHandler, mockDataDir, mockSourceManager, mockAppConfig,
        mockVocabulariesManager);
    GeneratorException e = assertThrows(GeneratorException.class, () -> generateDwca.call());
    assertTrue(e.getMessage().contains("catalogNumber"), e.getMessage());
  }

  /**
   * An occurrence core without occurrenceID, with two lines having the same institutionCode, collectionCode and
   * catalogNumber, is expected to throw a GeneratorException (#3109).
   */
  @Test
  public void testValidateCoreFromSingleSourceFileNoIdDuplicateCatalogueCodes() throws Exception {
    // catalogNumber comes from the id column, which has a duplicate value
    File resourceXML = FileUtils.getClasspathFile("resources/res1/resource_no_id_catalogue_codes_from_id.xml");
    File occurrence = FileUtils.getClasspathFile("resources/res1/occurrence_non_unique_ids.txt");
    Resource resource = getResource(resourceXML, occurrence);

    generateDwca = new GenerateDwca(resource, mockHandler, mockDataDir, mockSourceManager, mockAppConfig,
        mockVocabulariesManager);
    GeneratorException e = assertThrows(GeneratorException.class, () -> generateDwca.call());
    assertTrue(e.getMessage().contains("catalogNumber"), e.getMessage());
  }

  @Test
  public void testGenerateCoreFromSingleSourceFileNoIdMapped() throws Exception {
    // retrieve sample zipped resource XML configuration file, with no id mapped, but institutionCode and
    // collectionCode as constant values and catalogNumber from the scientificName column, unique together
    File resourceXML = FileUtils.getClasspathFile("resources/res1/resource_no_id_catalogue_codes.xml");
    // create resource from single source file with an id column with non unique values (mapped to individual ID).
    // since the non unique ids aren't mapped to the core record identifier (occurrenceID) validation isn't triggered.
    File occurrence = FileUtils.getClasspathFile("resources/res1/occurrence_non_unique_ids.txt");
    Resource resource = getResource(resourceXML, occurrence);

    generateDwca = new GenerateDwca(resource, mockHandler, mockDataDir, mockSourceManager, mockAppConfig,
        mockVocabulariesManager);
    Map<String, Long> recordsByExtension = generateDwca.call();
    // count for occurrence core only
    assertEquals(1, recordsByExtension.size());

    // 4 rows in core file
    String coreRowType = resource.getCoreRowType();
    assertEquals(Constants.DWC_ROWTYPE_OCCURRENCE, coreRowType);
    long recordCount = recordsByExtension.get(resource.getCoreRowType());
    assertEquals(4, recordCount);

    // confirm existence of versioned DwC-A "dwca-3.0.zip"
    File versionedDwca = new File(resourceDir, VERSIONED_ARCHIVE_FILENAME);
    assertTrue(versionedDwca.exists());

    // investigate the DwC-A
    File dir = FileUtils.createTempDir();
    CompressionUtil.decompressFile(dir, versionedDwca, true);

    Archive archive = DwcFiles.fromLocation(dir.toPath());
    assertEquals(DwcTerm.Occurrence, archive.getCore().getRowType());
    assertEquals(0, archive.getCore().getId().getIndex().intValue());
    // confirm order of fields appear honors order of Occurrence Core Extension
    List<String> fieldNames = archive.getCore().getFieldsSorted().stream()
        .map(f -> f.getTerm().simpleName())
        .toList();
    assertEquals(List.of("institutionCode", "collectionCode", "basisOfRecord", "catalogNumber", "organismID",
        "scientificName", "kingdom"), fieldNames);

    // confirm data written to file
    ArchiveFile coreFile = archive.getCore();
    ClosableIterator<Record> iterator = coreFile.iterator();
    // 1st record
    Record record = iterator.next();
    // no id was mapped, so the first column (ID column, index 0) is empty
    assertNull(record.column(0));
    assertEquals("INST", record.column(1));
    assertEquals("COLL", record.column(2));
    assertEquals("HumanObservation", record.column(3));
    assertEquals("puma concolor", record.column(4));
    assertEquals("1", record.column(5));
    assertEquals("puma concolor", record.column(6));
    assertEquals("Animalia", record.column(7));
    // 2nd record
    record = iterator.next();
    assertNull(record.column(0));
    assertEquals("Panthera onca", record.column(4));
    assertEquals("2", record.column(5));
    iterator.close();
  }

  /**
   * A generated DwC-a with occurrenceID mapped, but missing one or more occurrenceID values, is expected to
   * throw a GeneratorException.
   */
  @Test
  public void testValidateCoreFromSingleSourceFileMissingIds() throws Exception {
    // retrieve sample zipped resource XML configuration file
    File resourceXML = FileUtils.getClasspathFile("resources/res1/resource.xml");
    // create resource, with single source file that is missing occurrenceIDs
    File occurrence = FileUtils.getClasspathFile("resources/res1/occurrence_missing_ids.txt");
    Resource resource = getResource(resourceXML, occurrence);

    generateDwca = new GenerateDwca(resource, mockHandler, mockDataDir, mockSourceManager, mockAppConfig,
        mock(VocabulariesManager.class));
    assertThrows(GeneratorException.class, () -> generateDwca.call());
  }

  /**
   * A generated DwC-a with occurrenceID mapped, but having non unique occurrenceID values, is expected to
   * throw a GeneratorException.
   */
  @Test
  public void testValidateCoreFromSingleSourceFileNonUniqueIds() throws Exception {
    // retrieve sample zipped resource XML configuration file
    File resourceXML = FileUtils.getClasspathFile("resources/res1/resource.xml");
    // create resource, with single source file that has non-unique occurrenceIDs, regardless of case
    File occurrence = FileUtils.getClasspathFile("resources/res1/occurrence_non_unique_ids.txt");
    Resource resource = getResource(resourceXML, occurrence);

    generateDwca = new GenerateDwca(resource, mockHandler, mockDataDir, mockSourceManager, mockAppConfig,
        mock(VocabulariesManager.class));
    assertThrows(GeneratorException.class, () -> generateDwca.call());
  }

  /**
   * A generated DwC-a with occurrenceID mapped, but with occurrenceID values that are non unique when compared with
   * case insensitivity, is expected to throw a GeneratorException. E.g. FISHES:1 and fishes:1 are considered equal.
   */
  @Test
  public void testValidateCoreFromSingleSourceFileNonUniqueIdsCase() throws Exception {
    // retrieve sample zipped resource XML configuration file
    File resourceXML = FileUtils.getClasspathFile("resources/res1/resource.xml");
    // create resource, with single source file that has unique occurrenceIDs due when compared with case sensitivity
    // and non-unique occurrenceIDs when compared with case sensitivity
    File occurrence = FileUtils.getClasspathFile("resources/res1/occurrence_non_unique_ids_case.txt");
    Resource resource = getResource(resourceXML, occurrence);

    generateDwca = new GenerateDwca(resource, mockHandler, mockDataDir, mockSourceManager, mockAppConfig,
        mock(VocabulariesManager.class));
    assertThrows(GeneratorException.class, () -> generateDwca.call());
  }

  /**
   * Generates a test Resource.
   * </br>
   * The test resource is built from the test occurrence resource /res1 (res1/resource.xml, res1/eml.xml) mocking all
   * necessary methods executed by GenerateDwca.call().
   * </br>
   * For flexibility, the source file used to generate the core data file can be changed. The columns of this
   * source file must match the resourceXML configuration file passed in. By changing the source file and resource
   * configuration file, multiple scenarios can be created for testing.
   *
   * @param resourceXML resource (XML) configuration file defining column mapping of sourceFile
   * @param sourceFile  source file
   * @return test Resource
   */
  private Resource getResource(@NotNull File resourceXML, @NotNull File sourceFile) throws Exception {
    UserAccountManager mockUserAccountManager = mock(UserAccountManager.class);
    UserEmailConverter mockEmailConverter = new UserEmailConverter(mockUserAccountManager);
    RegistrationManager mockRegistrationManager = mock(RegistrationManager.class);
    OrganisationKeyConverter mockOrganisationKeyConverter = new OrganisationKeyConverter(mockRegistrationManager);
    RegistryManager mockRegistryManager = MockRegistryManager.buildMock();
    VocabulariesManager mockVocabulariesManager = mock(VocabulariesManager.class);
    SimpleTextProvider mockSimpleTextProvider = mock(SimpleTextProvider.class);
    BaseAction baseAction = new BaseAction(mockSimpleTextProvider, mockAppConfig, mockRegistrationManager);


    // construct ExtensionFactory using injected parameters
    HttpClient httpClient = TestBeanProvider.provideHttpClient();
    ThesaurusHandlingRule thesaurusRule = new ThesaurusHandlingRule(mock(VocabulariesManagerImpl.class));
    SAXParserFactory saxf = TestBeanProvider.provideNsAwareSaxParserFactory();
    ExtensionFactory extensionFactory = new ExtensionFactory(thesaurusRule, saxf, httpClient);
    JdbcSupport support = TestBeanProvider.provideJdbcSupport();
    PasswordEncrypter passwordEncrypter = new PasswordEncrypter(TestBeanProvider.providePasswordEncryption());
    JdbcInfoConverter jdbcConverter = new JdbcInfoConverter(support);

    DataPackageSchemaManager mockSchemaManager = mock(DataPackageSchemaManager.class);

    // construct occurrence core Extension
    InputStream occurrenceCoreIs = GenerateDwcaTest.class.getResourceAsStream(
        "/extensions/dwc_occurrence_2015-04-24.xml");
    Extension occurrenceCore = extensionFactory.build(occurrenceCoreIs);
    ExtensionManager extensionManager = mock(ExtensionManager.class);
    ExtensionsHolder extensionsHolder = mock(ExtensionsHolder.class);

    // construct event core Extension
    InputStream eventCoreIs = GenerateDwcaTest.class.getResourceAsStream("/extensions/dwc_event_2015-04-24.xml");
    Extension eventCore = extensionFactory.build(eventCoreIs);

    // mock ExtensionManager returning occurrence core Extension
    when(extensionManager.get("http://rs.tdwg.org/dwc/terms/Occurrence")).thenReturn(occurrenceCore);
    when(extensionManager.get("http://rs.tdwg.org/dwc/terms/Event")).thenReturn(eventCore);
    when(extensionManager.get("http://rs.tdwg.org/dwc/xsd/simpledarwincore/SimpleDarwinRecord"))
        .thenReturn(occurrenceCore);

    // mock ExtensionHolder returning Occurrence and Event
    when(extensionsHolder.getExtensionsByRowtype()).thenReturn(Map.ofEntries(
        Map.entry("http://rs.tdwg.org/dwc/terms/Occurrence", occurrenceCore),
        Map.entry("http://rs.tdwg.org/dwc/terms/Event", eventCore),
        Map.entry("http://rs.tdwg.org/dwc/xsd/simpledarwincore/SimpleDarwinRecord", occurrenceCore)));

    ExtensionRowTypeConverter extensionRowTypeConverter = new ExtensionRowTypeConverter(extensionsHolder);
    ConceptTermConverter conceptTermConverter = new ConceptTermConverter(extensionRowTypeConverter);

    // mock finding resource.xml file
    when(mockDataDir.resourceFile(anyString())).thenReturn(resourceXML);

    // mock finding inferredMetadata.xml file
    when(mockDataDir.resourceInferredMetadataFile(anyString())).thenReturn(new File(DataDir.INFERRED_METADATA_FILENAME));

    // retrieve sample zipped resource folder
    File zippedResourceFolder = FileUtils.getClasspathFile("resources/res1.zip");

    // retrieve sample eml.xml file
    File emlXML = FileUtils.getClasspathFile("resources/res1/eml.xml");
    // mock finding eml.xml file
    when(mockDataDir.resourceEmlFile(anyString())).thenReturn(emlXML);

    // mock finding dwca.zip file that does not exist
    when(mockDataDir.resourceDwcaFile(anyString())).thenReturn(new File("dwca.zip"));

    // create SourceManagerImpl
    mockSourceManager = new SourceManagerImpl(mock(AppConfig.class), mockDataDir, mock(FileStoreManager.class));

    ResourceConvertersManager mockResourceConvertersManager = new ResourceConvertersManager(
        mockEmailConverter,
        mockOrganisationKeyConverter,
        extensionRowTypeConverter,
        conceptTermConverter,
        mock(DataPackageIdentifierConverter.class),
        mock(TableSchemaNameConverter.class),
        mock(DataPackageFieldConverter.class),
        jdbcConverter);

    ResourceVersioningService resourceVersioningService = new ResourceVersioningServiceImpl(mockDataDir);
    ResourceTypeService resourceTypeService = new ResourceTypeServiceImpl(mockVocabulariesManager);
    MetadataReader mockMetadataReader = mock(MetadataReader.class);
    ResourceMetadataLoader resourceMetadataLoader = new ResourceMetadataLoaderImpl(mockDataDir, mockMetadataReader);

    // a reference to the resource manager, the manager is created in the end
    AtomicReference<ResourceManager> resourceManagerRef = new AtomicReference<>();

    Provider<ResourceManager> resourceManagerProvider = mock(Provider.class);
    when(resourceManagerProvider.get()).thenAnswer(invocation -> resourceManagerRef.get());
    ResourcePersister resourcePersister = new XStreamResourcePersister(mockResourceConvertersManager, passwordEncrypter);

    ResourceImportService resourceImportService = new ResourceImportServiceImpl(
        mockDataDir,
        mockSourceManager,
        extensionManager,
        mockSchemaManager,
        mockMetadataReader,
        resourceManagerProvider,
        mock(PhylogeneticTreeManager.class));

    ResourceLoader resourceLoader = new ResourceLoaderImpl(
        mockAppConfig,
        mockDataDir,
        extensionManager,
        mockSchemaManager,
        resourceTypeService,
        resourceVersioningService,
        resourceMetadataLoader,
        mockSimpleTextProvider,
        mockRegistrationManager,
        resourcePersister);

    ResourceManagerImpl resourceManager =
        new ResourceManagerImpl(
            mockAppConfig,
            mockDataDir,
            mockRegistryManager,
            mockMetadataReader,
            resourceImportService,
            resourceLoader,
            resourcePersister);

    resourceManagerRef.set(resourceManager);

    // create a new resource.
    resource = resourceManager.create(RESOURCE_SHORTNAME, null, zippedResourceFolder, creator, baseAction);

    // copy source file to tmp folder
    File copied = new File(resourceDir, "occurrence.txt");

    // mock file to which source file gets copied to
    when(mockDataDir.sourceFile(any(Resource.class), any(FileSource.class))).thenReturn(copied);
    // mock log file
    when(mockDataDir.sourceLogFile(anyString(), anyString())).thenReturn(new File(resourceDir, "log.txt"));
    when(mockDataDir.sourceLogJsonFile(anyString(), anyString())).thenReturn(new File(resourceDir, "log.json"));
    // add SourceBase.TextFileSource fileSource to test Resource
    FileSource fileSource = mockSourceManager.add(resource, sourceFile, "occurrence.txt");
    resource.getMappings().get(0).setSource(fileSource);

    // mock creation of zipped dwca in temp directory - this later becomes the actual archive generated
    when(mockDataDir.tmpFile(anyString(), anyString())).thenReturn(new File(tmpDataDir, "dwca.zip"));

    // mock creation of versioned zipped dwca in resource directory
    when(mockDataDir.resourceDwcaFile(anyString(), any(BigDecimal.class)))
        .thenReturn(new File(resourceDir, VERSIONED_ARCHIVE_FILENAME));

    return resource;
  }

  @Test
  public void testCreateFileName() throws Exception {
    generateDwca = new GenerateDwca(resource, mockHandler, mockDataDir, mockSourceManager, mockAppConfig,
        mock(VocabulariesManager.class));

    // DwC-A directory
    File dir = FileUtils.createTempDir();

    // first file
    File materialsample = new File(dir, "materialsample.txt");
    materialsample.createNewFile();

    String fileName = generateDwca.createFileName(dir, "materialsample");
    assertEquals("materialsample2.txt", fileName);

    // second file
    File materialsample2 = new File(dir, "materialsample2.txt");
    materialsample2.createNewFile();

    fileName = generateDwca.createFileName(dir, "materialsample");
    assertEquals("materialsample3.txt", fileName);

    // third file
    File materialsample3 = new File(dir, "materialsample3.txt");
    materialsample3.createNewFile();

    fileName = generateDwca.createFileName(dir, "materialsample");
    assertEquals("materialsample4.txt", fileName);
  }

  /**
   * Confirm occurrence core with rows missing basisOfRecord throws GeneratorException.
   */
  @Test
  public void testGenerateCoreFromSingleSourceFileMissingBasisOfRecord() throws Exception {
    // retrieve sample zipped resource XML configuration file corresponding to occurrence_missing_bor.txt
    File resourceXML = FileUtils.getClasspathFile("resources/res1/resource_doi_dataset_id.xml");
    // create resource from single source file
    File occurrence = FileUtils.getClasspathFile("resources/res1/occurrence_missing_bor.txt");
    Resource resource = getResource(resourceXML, occurrence);
    generateDwca = new GenerateDwca(resource, mockHandler, mockDataDir, mockSourceManager, mockAppConfig,
        mockVocabulariesManager);
    assertThrows(GeneratorException.class, () -> generateDwca.call());
  }

  /**
   * Confirm occurrence core with rows with basisOfRecord not matching Darwin Core Type Vocabulary throws
   * GeneratorException.
   */
  @Test
  public void testGenerateCoreFromSingleSourceFileNonMatchingBasisOfRecord() throws Exception {
    // retrieve sample zipped resource XML configuration file corresponding to occurrence_missing_bor.txt
    File resourceXML = FileUtils.getClasspathFile("resources/res1/resource_doi_dataset_id.xml");
    // create resource from single source file
    File occurrence = FileUtils.getClasspathFile("resources/res1/occurrence_non_matching_bor.txt");
    Resource resource = getResource(resourceXML, occurrence);
    generateDwca = new GenerateDwca(resource, mockHandler, mockDataDir, mockSourceManager, mockAppConfig,
        mockVocabulariesManager);
    assertThrows(GeneratorException.class, () -> generateDwca.call());
  }

  /**
   * Confirm occurrence core missing required basisOfRecord mapping throws GeneratorException.
   */
  @Test
  public void testGenerateCoreFromSingleSourceFileMissingBasisOfRecordMapping() throws Exception {
    // retrieve sample zipped resource XML configuration file corresponding to occurrence_missing_bor.txt
    File resourceXML = FileUtils.getClasspathFile("resources/res1/resource_no_bor_mapped.xml");
    // create resource from single source file
    File occurrence = FileUtils.getClasspathFile("resources/res1/occurrence_no_bor_mapped.txt");
    Resource resource = getResource(resourceXML, occurrence);
    generateDwca = new GenerateDwca(resource, mockHandler, mockDataDir, mockSourceManager, mockAppConfig,
        mockVocabulariesManager);
    assertThrows(GeneratorException.class, () -> generateDwca.call());
  }

  /**
   * Test makes sure the multi-value field delimiter gets set on the appropriate term mappings in the meta.xml.
   */
  @Test
  public void testMultiValueFieldDelimiterSet() throws Exception {
    // retrieve sample zipped resource XML configuration file
    File resourceXML = FileUtils.getClasspathFile("resources/res1/resource_multivalue.xml");
    // create resource from single source file
    File occurrence = FileUtils.getClasspathFile("resources/res1/occurrence_multivalue.txt");
    Resource resource = getResource(resourceXML, occurrence);
    resource.getMappings().get(0).getSource().setMultiValueFieldsDelimitedBy("|");

    generateDwca = new GenerateDwca(resource, mockHandler, mockDataDir, mockSourceManager, mockAppConfig,
        mockVocabulariesManager);
    Map<String, Long> recordsByExtension = generateDwca.call();
    // count for occurrence core only
    assertEquals(1, recordsByExtension.size());

    // 2 rows in core file
    String coreRowType = resource.getCoreRowType();
    assertEquals(Constants.DWC_ROWTYPE_OCCURRENCE, coreRowType);
    long recordCount = recordsByExtension.get(resource.getCoreRowType());
    assertEquals(2, recordCount);

    // confirm existence of versioned (archived) DwC-A "dwca-3.0.zip"
    File versionedDwca = new File(resourceDir, VERSIONED_ARCHIVE_FILENAME);
    assertTrue(versionedDwca.exists());

    // investigate the DwC-A
    File dir = FileUtils.createTempDir();
    CompressionUtil.decompressFile(dir, versionedDwca, true);

    Archive archive = DwcFiles.fromLocation(dir.toPath());
    assertEquals(DwcTerm.Occurrence, archive.getCore().getRowType());
    assertEquals(0, archive.getCore().getId().getIndex().intValue());
    assertEquals(4, archive.getCore().getFieldsSorted().size());
    assertEquals("|", archive.getCore().getField(DwcTerm.associatedMedia).getDelimitedBy());
    assertNull(archive.getCore().getField(DwcTerm.occurrenceID).getDelimitedBy());

    // confirm order of fields appear honors order of Occurrence Core Extension
    assertEquals("associatedMedia", archive.getCore().getFieldsSorted().get(2).getTerm().simpleName());

    // confirm data written to file
    ArchiveFile coreFile = archive.getCore();
    ClosableIterator<Record> iterator = coreFile.iterator();
    // 1st record
    Record record = iterator.next();
    assertEquals("http://dummyimage.com/1|http://dummyimage.com/2", record.column(3));
    // 2nd record
    record = iterator.next();
    assertEquals("http://dummyimage.com/3|http://dummyimage.com/4", record.column(3));
    iterator.close();
  }

  /**
   * A generated DwC-a with event core, but not having associated occurrences, is expected to show a warning message
   */
  @Test
  public void testValidateEventCoreFromSingleSourceFileMissingOccurrenceExtension() throws Exception {
    // retrieve sample zipped resource XML configuration file
    File resourceXML = FileUtils.getClasspathFile("resources/res1/resource_event_1.xml");
    // create sampling event resource, with single source file
    File event = FileUtils.getClasspathFile("resources/res1/event.txt");
    Resource resource = getResource(resourceXML, event);

    generateDwca = new GenerateDwca(resource, mockHandler, mockDataDir, mockSourceManager, mockAppConfig,
        mock(VocabulariesManager.class));
    generateDwca.call();

    // check for warning message
    boolean foundWarning = false;
    for (TaskMessage msg : generateDwca.report().getMessages()) {
      if (msg.getMessage().equals("The sampling event resource has no associated occurrences.")) {
        foundWarning = true;
        break;
      }
    }
    assertTrue(foundWarning);
  }

  @Test
  public void testTabRow() throws IOException {
    generateDwca = new GenerateDwca(resource, mockHandler, mockDataDir, mockSourceManager, mockAppConfig,
        mockVocabulariesManager);

    String[] elements = new String[]{"1", "humanObservation", "Panthera tigris"};
    String tabRow = generateDwca.tabRow(elements);
    assertEquals("1\thumanObservation\tPanthera tigris\n", tabRow);

    // with line-breaking characters replaced with empty space
    elements = new String[]{"OBS\t1", "human\rObservation", "Panthera ti\ngris"};
    tabRow = generateDwca.tabRow(elements);
    assertEquals("OBS 1\thuman Observation\tPanthera ti gris\n", tabRow);

    // check column with null value is still represented
    elements = new String[]{"1", null, "humanObservation"};
    tabRow = generateDwca.tabRow(elements);
    assertEquals("1\t\thumanObservation\n", tabRow);

    // with null values
    elements = new String[]{null, null, null};
    tabRow = generateDwca.tabRow(elements);
    assertNull(tabRow);
  }

  @Test
  public void testConstantFillsEmptyAndMissingCells() {
    // the record ID column (0) isn't a property mapping
    PropertyMapping[] cols = new PropertyMapping[6];
    for (int i = 1; i <= 4; i++) {
      cols[i] = propertyMapping(i - 1, "fallback");
    }
    // without a constant an empty cell stays as it is
    cols[5] = propertyMapping(0, null);
    String[] record = new String[cols.length];
    GenerateDwca.applyTranslations(cols, new String[] {"", "  ", "value", null}, record, false, null);
    assertArrayEquals(new String[] {null, "fallback", "fallback", "value", "fallback", ""}, record);
  }

  private static PropertyMapping propertyMapping(int index, String constant) {
    PropertyMapping pm = new PropertyMapping();
    pm.setIndex(index);
    pm.setTerm(DwcTerm.locality);
    pm.setDefaultValue(constant);
    // a translation doesn't stop the missing cell (null) from getting the constant
    pm.setTranslation(new TreeMap<>(Map.of("x", "y")));
    return pm;
  }
}
