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
import org.gbif.ipt.action.BaseAction;
import org.gbif.ipt.config.AppConfig;
import org.gbif.ipt.config.DataDir;
import org.gbif.ipt.model.ExcelFileSource;
import org.gbif.ipt.model.PublicationAttempt;
import org.gbif.ipt.model.Resource;
import org.gbif.ipt.model.SqlSource;
import org.gbif.ipt.model.TextFileSource;
import org.gbif.ipt.model.VersionHistory;
import org.gbif.ipt.model.voc.PublicationMode;
import org.gbif.ipt.model.voc.PublicationStatus;
import org.gbif.ipt.service.InvalidConfigException;
import org.gbif.ipt.service.admin.RegistrationManager;
import org.gbif.ipt.service.manage.InferredMetadataManager;
import org.gbif.ipt.service.manage.ResourceManager;
import org.gbif.ipt.service.registry.RegistryManager;
import org.gbif.ipt.struts2.SimpleTextProvider;
import org.gbif.ipt.task.Eml2Rtf;
import org.gbif.ipt.task.GenerateDarwinCoreDataPackageFactory;
import org.gbif.ipt.task.GenerateDataPackageFactory;
import org.gbif.ipt.task.GenerateDwcaFactory;
import org.gbif.ipt.task.StatusReport;
import org.gbif.metadata.eml.ipt.model.MaintenanceUpdateFrequency;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link ResourcePublicationManagerImpl} state handling (locks, reports, failures), visibility and versions, with its
 * collaborators mocked.
 */
public class ResourcePublicationManagerImplStateTest {

  private static final String SHORTNAME = "bees";
  private static final Date BEFORE_PUBLICATION = new Date(1_000_000L);
  private static final Date PUBLICATION = new Date(2_000_000L);
  private static final Date AFTER_PUBLICATION = new Date(3_000_000L);

  @TempDir
  Path tempDir;

  private File resourceDir;
  private AppConfig cfg;
  private DataDir dataDir;
  private ResourceManager resourceManager;
  private ResourcePublicationManagerImpl manager;

  @BeforeEach
  public void setUp() throws IOException {
    resourceDir = Files.createDirectory(tempDir.resolve(SHORTNAME)).toFile();
    cfg = mock(AppConfig.class);
    when(cfg.getMaxThreads()).thenReturn(3);
    dataDir = mock(DataDir.class);
    when(dataDir.resourceEmlFile(anyString(), any(BigDecimal.class))).thenAnswer(invocation ->
        versionedFile("eml-", invocation.getArgument(1, BigDecimal.class), ".xml"));
    when(dataDir.resourceDatapackageMetadataFile(anyString(), any(), any(BigDecimal.class))).thenAnswer(invocation ->
        versionedFile("datapackage-", invocation.getArgument(2, BigDecimal.class), ".json"));
    when(dataDir.resourceRtfFile(anyString(), any(BigDecimal.class))).thenAnswer(invocation ->
        versionedFile(SHORTNAME + "-", invocation.getArgument(1, BigDecimal.class), ".rtf"));
    when(dataDir.resourceDwcaFile(anyString(), any(BigDecimal.class))).thenAnswer(invocation ->
        versionedFile("dwca-", invocation.getArgument(1, BigDecimal.class), ".zip"));
    when(dataDir.resourceDataPackageFile(anyString(), any(BigDecimal.class))).thenAnswer(invocation ->
        versionedFile("datapackage-", invocation.getArgument(1, BigDecimal.class), ".zip"));
    resourceManager = mock(ResourceManager.class);

    manager = new ResourcePublicationManagerImpl(cfg, dataDir, resourceManager, mock(RegistryManager.class),
        mock(RegistrationManager.class), mock(Eml2Rtf.class), mock(GenerateDwcaFactory.class),
        mock(GenerateDataPackageFactory.class), mock(GenerateDarwinCoreDataPackageFactory.class),
        mock(SimpleTextProvider.class), mock(InferredMetadataManager.class),
        new ResourceDoiServiceImpl(cfg, dataDir, mock(RegistrationManager.class)));
  }

  @AfterEach
  public void tearDown() {
    manager.getExecutor().shutdownNow();
  }

  @Test
  public void testExecutorUsesConfiguredThreads() {
    assertEquals(3, manager.getExecutor().getCorePoolSize());
    assertEquals(3, manager.getExecutor().getMaximumPoolSize());
  }

  /**
   * When the IPT shuts down or is redeployed, a running publication is interrupted and its resource goes back to the
   * previous version, with the reason at the end of the publication log.
   */
  @Test
  public void testStopRestoresInterruptedPublication() throws Exception {
    Resource resource = resource();
    resource.addVersionHistory(new VersionHistory(new BigDecimal("1.0"), BEFORE_PUBLICATION, PublicationStatus.PUBLIC));
    // the version being published has no release date yet
    resource.addVersionHistory(new VersionHistory(new BigDecimal("1.1"), PublicationStatus.PUBLIC));
    resource.setMetadataVersion(new BigDecimal("1.1"));
    when(resourceManager.get(SHORTNAME)).thenReturn(resource);
    createVersionFiles(new BigDecimal("1.1"));
    File log = publicationLog("Interrupting dwca generator. Last status: WRITING");

    AtomicBoolean interrupted = runningPublication();
    manager.stop();

    assertTrue(interrupted.get());
    assertTrue(manager.getExecutor().isShutdown());
    assertTrue(manager.getProcessFutures().isEmpty());
    assertEquals(new BigDecimal("1.0"), resource.getMetadataVersion());
    assertFalse(versionedFile("eml-", new BigDecimal("1.1"), ".xml").exists());
    assertFalse(versionedFile("dwca-", new BigDecimal("1.1"), ".zip").exists());
    verify(resourceManager).save(resource);
    List<String> lines = Files.readAllLines(log.toPath());
    assertEquals(2, lines.size());
    assertEquals("Publication of version 1.1 did not finish because the IPT was shut down or redeployed. "
        + "Version 1.0 has been restored.", lines.get(1));
  }

  @Test
  public void testStopWithoutPreviousVersion() throws Exception {
    Resource resource = resource();
    resource.addVersionHistory(new VersionHistory(new BigDecimal("1.0"), PublicationStatus.PUBLIC));
    resource.setMetadataVersion(new BigDecimal("1.0"));
    when(resourceManager.get(SHORTNAME)).thenReturn(resource);
    File log = publicationLog("Interrupting dwca generator. Last status: WRITING");

    runningPublication();
    manager.stop();

    assertEquals(new BigDecimal("1.0"), resource.getMetadataVersion());
    assertEquals("Publication of version 1.0 did not finish because the IPT was shut down or redeployed. "
        + "There was no previous version to restore.", Files.readAllLines(log.toPath()).get(1));
  }

  @Test
  public void testStopWithoutPublications() {
    manager.stop();

    assertTrue(manager.getExecutor().isShutdown());
    verify(resourceManager, never()).get(any());
  }

  /**
   * Starts a publication that runs until it is interrupted.
   *
   * @return set once the publication has been interrupted
   */
  private AtomicBoolean runningPublication() throws InterruptedException {
    AtomicBoolean interrupted = new AtomicBoolean();
    CountDownLatch started = new CountDownLatch(1);
    Future<Map<String, Long>> publication = manager.getExecutor().submit(() -> {
      started.countDown();
      try {
        Thread.sleep(60_000);
      } catch (InterruptedException e) {
        interrupted.set(true);
        throw e;
      }
      return Map.<String, Long>of();
    });
    manager.getProcessFutures().put(SHORTNAME, publication);
    assertTrue(started.await(10, TimeUnit.SECONDS));
    return interrupted;
  }

  private File publicationLog(String content) throws IOException {
    File log = new File(resourceDir, "publication.log");
    Files.writeString(log.toPath(), content + System.lineSeparator());
    when(dataDir.resourcePublicationLogFile(SHORTNAME)).thenReturn(log);
    return log;
  }

  @Test
  public void testNotLocked() {
    assertFalse(manager.isLocked(SHORTNAME));
    assertFalse(manager.isLocked(SHORTNAME, mock(BaseAction.class)));
  }

  @Test
  public void testLockedWhilePublishing() {
    when(resourceManager.get(SHORTNAME)).thenReturn(resource());
    manager.getProcessFutures().put(SHORTNAME, new CompletableFuture<>());

    assertTrue(manager.isLocked(SHORTNAME));
    assertTrue(manager.getProcessFutures().containsKey(SHORTNAME));
  }

  /**
   * The publishing monitor and requests check the lock at the same time: a finished publication must be finished
   * (registration, DOI, version history...) by only one of them.
   */
  @Test
  public void testFinishedPublicationIsFinishedOnce() throws Exception {
    // the resource is only looked up by the caller finishing the publication
    when(resourceManager.get(SHORTNAME)).thenReturn(null);
    manager.getProcessFutures().put(SHORTNAME, CompletableFuture.completedFuture(Map.of()));

    int callers = 16;
    ExecutorService pool = Executors.newFixedThreadPool(callers);
    try {
      CountDownLatch start = new CountDownLatch(1);
      List<Future<Boolean>> results = new ArrayList<>();
      for (int i = 0; i < callers; i++) {
        results.add(pool.submit(() -> {
          start.await();
          return manager.isLocked(SHORTNAME);
        }));
      }
      start.countDown();
      for (Future<Boolean> result : results) {
        assertFalse(result.get(10, TimeUnit.SECONDS));
      }
    } finally {
      pool.shutdownNow();
    }

    verify(resourceManager, times(1)).get(SHORTNAME);
    assertFalse(manager.getProcessFutures().containsKey(SHORTNAME));
  }

  @Test
  public void testFinishedPublicationOfRemovedResource() {
    when(resourceManager.get(SHORTNAME)).thenReturn(null);
    manager.getProcessFutures().put(SHORTNAME, CompletableFuture.completedFuture(Map.of()));

    assertFalse(manager.isLocked(SHORTNAME));
    assertFalse(manager.getProcessFutures().containsKey(SHORTNAME));
    // status() checks the lock too
    assertNull(manager.status(SHORTNAME));
  }

  @Test
  public void testLockedWhilePublishingDoesNotLookUpResource() {
    manager.getProcessFutures().put(SHORTNAME, new CompletableFuture<>());

    assertTrue(manager.isLocked(SHORTNAME));
    verify(resourceManager, never()).get(any());
  }

  /**
   * The lock is checked (e.g. by the publishing monitor) between cancelling the job and removing it.
   */
  @Test
  public void testCancelledPublicationIsNotFinished() {
    when(resourceManager.get(SHORTNAME)).thenReturn(resource());
    CompletableFuture<Map<String, Long>> cancelled = new CompletableFuture<>();
    cancelled.cancel(true);
    manager.getProcessFutures().put(SHORTNAME, cancelled);

    assertFalse(manager.isLocked(SHORTNAME));

    assertFalse(manager.getProcessFutures().containsKey(SHORTNAME));
    verify(resourceManager, never()).get(any());
    assertFalse(manager.getProcessFailures().containsKey(SHORTNAME));
  }

  @Test
  public void testCancelPublishingKeepsNewPublication() {
    CompletableFuture<Map<String, Long>> next = new CompletableFuture<>();
    // a new publication is started while the previous one is being cancelled
    CompletableFuture<Map<String, Long>> cancelled = new CompletableFuture<>() {
      @Override
      public boolean cancel(boolean mayInterruptIfRunning) {
        manager.getProcessFutures().put(SHORTNAME, next);
        return super.cancel(mayInterruptIfRunning);
      }
    };
    manager.getProcessFutures().put(SHORTNAME, cancelled);

    assertTrue(manager.cancelPublishing(SHORTNAME));

    assertSame(next, manager.getProcessFutures().get(SHORTNAME));
    assertTrue(manager.isLocked(SHORTNAME));
  }

  @Test
  public void testCancelPublishingWithoutJob() {
    assertFalse(manager.cancelPublishing(SHORTNAME));
  }

  @Test
  public void testCancelPublishing() {
    CompletableFuture<Map<String, Long>> future = new CompletableFuture<>();
    manager.getProcessFutures().put(SHORTNAME, future);

    assertTrue(manager.cancelPublishing(SHORTNAME));

    assertTrue(future.isCancelled());
    assertFalse(manager.getProcessFutures().containsKey(SHORTNAME));
    assertFalse(manager.isLocked(SHORTNAME));
  }

  @Test
  public void testCancelPublishingIsLastAttempt() {
    assertNull(manager.getLastAttempt(SHORTNAME));
    manager.getProcessFutures().put(SHORTNAME, new CompletableFuture<>());

    assertTrue(manager.cancelPublishing(SHORTNAME));

    assertEquals(PublicationAttempt.Outcome.CANCELLED, manager.getLastAttempt(SHORTNAME).getOutcome());
    assertNull(manager.getLastAttempt("ants"));
  }

  @Test
  public void testRecordFailedAttempt() {
    manager.recordFailedAttempt(SHORTNAME, "Core mapping missing");

    PublicationAttempt attempt = manager.getLastAttempt(SHORTNAME);
    assertEquals(PublicationAttempt.Outcome.FAILED, attempt.getOutcome());
    assertEquals("Core mapping missing", attempt.getReason());
    assertNotNull(attempt.getDate());
  }

  @Test
  public void testCancelFinishedPublishing() {
    manager.getProcessFutures().put(SHORTNAME, CompletableFuture.completedFuture(Map.of()));

    assertFalse(manager.cancelPublishing(SHORTNAME));

    // left for isLocked to finish the publication
    assertTrue(manager.getProcessFutures().containsKey(SHORTNAME));
  }

  @Test
  public void testCancelPublishingOfOtherResource() {
    CompletableFuture<Map<String, Long>> future = new CompletableFuture<>();
    manager.getProcessFutures().put("ants", future);

    assertFalse(manager.cancelPublishing(SHORTNAME));

    assertFalse(future.isCancelled());
    assertTrue(manager.getProcessFutures().containsKey("ants"));
  }

  @Test
  public void testReportAndStatus() {
    assertNull(manager.status(SHORTNAME));

    StatusReport report = new StatusReport(false, "Creating data files", "DATAFILES", List.of());
    manager.report(SHORTNAME, report);

    assertSame(report, manager.status(SHORTNAME));
    assertSame(report, manager.getProcessReports().get(SHORTNAME));
    assertNull(manager.status("ants"));

    // a generator that made its archive hasn't finished the publication yet (#3289)
    manager.report(SHORTNAME, new StatusReport(true, "Done", List.of()));
    assertFalse(manager.status(SHORTNAME).isCompleted());
    assertEquals("Done", manager.status(SHORTNAME).getState());
  }

  @Test
  public void testHasMaxProcessFailures() {
    Resource resource = resource();
    assertFalse(manager.hasMaxProcessFailures(resource));

    addFailures(SHORTNAME, 2);
    assertFalse(manager.hasMaxProcessFailures(resource));
    assertFalse(manager.hasMaxProcessFailures(resource, false));

    addFailures(SHORTNAME, 1);
    assertTrue(manager.hasMaxProcessFailures(resource));
    // logged once a day, the result is the same
    assertTrue(manager.hasMaxProcessFailures(resource));
    assertTrue(manager.hasMaxProcessFailures(resource, false));

    manager.getProcessFailures().remove(SHORTNAME);
    assertFalse(manager.hasMaxProcessFailures(resource));
  }

  @Test
  public void testVisibilityToPrivate() {
    Resource resource = resource();
    resource.setDataPackageIdentifier("http://rs.tdwg.org/dwc/dwc-dp");
    resource.setStatus(PublicationStatus.PUBLIC);

    manager.visibilityToPrivate(resource, mock(BaseAction.class));

    assertEquals(PublicationStatus.PRIVATE, resource.getPendingStatus());
    // applies on the next publication
    assertEquals(PublicationStatus.PUBLIC, resource.getStatus());
    verify(resourceManager).save(resource);
  }

  @Test
  public void testVisibilityToPrivateOfPrivateResource() {
    Resource resource = resource();
    resource.setStatus(PublicationStatus.PRIVATE);

    manager.visibilityToPrivate(resource, mock(BaseAction.class));

    assertNull(resource.getPendingStatus());
    verify(resourceManager, never()).save(any());
  }

  @Test
  public void testVisibilityToPrivateOfRegisteredResource() {
    Resource resource = resource();
    resource.setStatus(PublicationStatus.REGISTERED);

    InvalidConfigException e = assertThrows(InvalidConfigException.class,
        () -> manager.visibilityToPrivate(resource, mock(BaseAction.class)));
    assertEquals(InvalidConfigException.TYPE.RESOURCE_ALREADY_REGISTERED, e.getType());
    verify(resourceManager, never()).save(any());
  }

  @Test
  public void testVisibilityToPublic() {
    Resource resource = resource();
    resource.setDataPackageIdentifier("http://rs.tdwg.org/dwc/dwc-dp");
    resource.setStatus(PublicationStatus.PRIVATE);
    resource.setMakePublicDate(new Date());

    manager.visibilityToPublic(resource, mock(BaseAction.class));

    assertEquals(PublicationStatus.PUBLIC, resource.getPendingStatus());
    assertEquals(PublicationStatus.PRIVATE, resource.getStatus());
    assertNull(resource.getMakePublicDate());
    verify(resourceManager).save(resource);
  }

  @Test
  public void testVisibilityToPublicOfPublicResource() {
    Resource resource = resource();
    resource.setStatus(PublicationStatus.PUBLIC);

    manager.visibilityToPublic(resource, mock(BaseAction.class));

    assertNull(resource.getPendingStatus());
    verify(resourceManager, never()).save(any());
  }

  @Test
  public void testVisibilityToPublicOfRegisteredResource() {
    Resource resource = resource();
    resource.setStatus(PublicationStatus.REGISTERED);

    assertThrows(InvalidConfigException.class, () -> manager.visibilityToPublic(resource, mock(BaseAction.class)));
    verify(resourceManager, never()).save(any());
  }

  @Test
  public void testUpdatePublicationModeOff() {
    Resource resource = resource();
    resource.setPublicationMode(PublicationMode.AUTO_PUBLISH_OFF);
    resource.setUpdateFrequency(MaintenanceUpdateFrequency.DAILY.getIdentifier());
    resource.setNextPublished(new Date());

    manager.updatePublicationMode(resource);

    assertNull(resource.getNextPublished());
  }

  @Test
  public void testUpdatePublicationModeOnWithoutFrequency() {
    Resource resource = resource();
    resource.setPublicationMode(PublicationMode.AUTO_PUBLISH_ON);
    resource.setNextPublished(new Date());

    manager.updatePublicationMode(resource);

    assertNull(resource.getNextPublished());
  }

  @Test
  public void testRemoveVersion() throws Exception {
    Resource resource = resource();
    resource.setMetadataVersion(new BigDecimal("2.0"));
    resource.addVersionHistory(new VersionHistory(new BigDecimal("1.0"), new Date(), PublicationStatus.PUBLIC));
    resource.addVersionHistory(new VersionHistory(new BigDecimal("2.0"), new Date(), PublicationStatus.PUBLIC));
    List<File> version1Files = createVersionFiles(new BigDecimal("1.0"));
    List<File> version2Files = createVersionFiles(new BigDecimal("2.0"));

    manager.removeVersion(resource, new BigDecimal("1.0"));

    version1Files.forEach(f -> assertFalse(f.exists(), f.getName()));
    version2Files.forEach(f -> assertTrue(f.exists(), f.getName()));
    assertEquals(1, resource.getVersionHistory().size());
    assertEquals("2.0", resource.getVersionHistory().get(0).getVersion());
    verify(resourceManager).save(resource);
  }

  @Test
  public void testRemoveCurrentVersionIsNotAllowed() throws Exception {
    Resource resource = resource();
    resource.setMetadataVersion(new BigDecimal("2.0"));
    resource.addVersionHistory(new VersionHistory(new BigDecimal("2.0"), new Date(), PublicationStatus.PUBLIC));
    List<File> files = createVersionFiles(new BigDecimal("2.0"));

    manager.removeVersion(resource, new BigDecimal("2.0"));
    manager.removeVersion(resource, null);

    files.forEach(f -> assertTrue(f.exists(), f.getName()));
    assertEquals(1, resource.getVersionHistory().size());
    verify(resourceManager, never()).save(any());
  }

  @Test
  public void testRemoveArchiveVersionKeepsMetadata() throws Exception {
    createVersionFiles(new BigDecimal("1.0"));

    manager.removeArchiveVersion(SHORTNAME, new BigDecimal("1.0"));

    assertFalse(versionedFile("dwca-", new BigDecimal("1.0"), ".zip").exists());
    assertFalse(versionedFile("datapackage-", new BigDecimal("1.0"), ".zip").exists());
    assertTrue(versionedFile("eml-", new BigDecimal("1.0"), ".xml").exists());
    assertTrue(versionedFile("datapackage-", new BigDecimal("1.0"), ".json").exists());
    assertTrue(versionedFile(SHORTNAME + "-", new BigDecimal("1.0"), ".rtf").exists());
  }

  @Test
  public void testRemoveMissingArchiveVersion() {
    manager.removeArchiveVersion(SHORTNAME, new BigDecimal("7.0"));
    assertFalse(versionedFile("dwca-", new BigDecimal("7.0"), ".zip").exists());
  }

  @Test
  public void testCleanArchiveVersionsKeepsLatestVersions() throws Exception {
    when(cfg.isArchivalMode()).thenReturn(true);
    when(cfg.getArchivalLimit()).thenReturn(2);
    Resource resource = resource();
    for (String version : List.of("1.0", "2.0", "3.0", "4.0")) {
      resource.addVersionHistory(new VersionHistory(new BigDecimal(version), new Date(), PublicationStatus.PUBLIC));
      createVersionFiles(new BigDecimal(version));
    }

    manager.cleanArchiveVersions(resource);

    assertFalse(versionedFile("dwca-", new BigDecimal("1.0"), ".zip").exists());
    assertFalse(versionedFile("dwca-", new BigDecimal("2.0"), ".zip").exists());
    assertTrue(versionedFile("dwca-", new BigDecimal("3.0"), ".zip").exists());
    assertTrue(versionedFile("dwca-", new BigDecimal("4.0"), ".zip").exists());
    // metadata and history are kept
    assertTrue(versionedFile("eml-", new BigDecimal("1.0"), ".xml").exists());
    assertEquals(4, resource.getVersionHistory().size());
  }

  @Test
  public void testCleanArchiveVersionsKeepsVersionsWithDoi() throws Exception {
    when(cfg.isArchivalMode()).thenReturn(true);
    when(cfg.getArchivalLimit()).thenReturn(1);
    Resource resource = resource();
    // DOI A for 1.0 and 1.1, no DOI for 2.0 and 3.0, DOI B for 4.0 and 4.1
    Map<String, DOI> dois = Map.of(
        "1.0", new DOI("10.5072/a"), "1.1", new DOI("10.5072/a"),
        "4.0", new DOI("10.5072/b"), "4.1", new DOI("10.5072/b"));
    for (String version : List.of("1.0", "1.1", "2.0", "3.0", "4.0", "4.1")) {
      VersionHistory history = new VersionHistory(new BigDecimal(version), new Date(), PublicationStatus.PUBLIC);
      history.setDoi(dois.get(version));
      resource.addVersionHistory(history);
      createVersionFiles(new BigDecimal(version));
    }

    manager.cleanArchiveVersions(resource);

    // the last version of each DOI (4.1, 1.1) is kept and not counted; the limit of 1 keeps 4.0
    assertTrue(versionedFile("dwca-", new BigDecimal("4.1"), ".zip").exists());
    assertTrue(versionedFile("dwca-", new BigDecimal("4.0"), ".zip").exists());
    assertFalse(versionedFile("dwca-", new BigDecimal("3.0"), ".zip").exists());
    assertFalse(versionedFile("dwca-", new BigDecimal("2.0"), ".zip").exists());
    assertTrue(versionedFile("dwca-", new BigDecimal("1.1"), ".zip").exists());
    assertFalse(versionedFile("dwca-", new BigDecimal("1.0"), ".zip").exists());
  }

  @Test
  public void testCleanArchiveVersionsWithoutArchivalMode() throws Exception {
    when(cfg.isArchivalMode()).thenReturn(false);
    when(cfg.getArchivalLimit()).thenReturn(1);
    Resource resource = resource();
    for (String version : List.of("1.0", "2.0")) {
      resource.addVersionHistory(new VersionHistory(new BigDecimal(version), new Date(), PublicationStatus.PUBLIC));
      createVersionFiles(new BigDecimal(version));
    }

    manager.cleanArchiveVersions(resource);

    assertTrue(versionedFile("dwca-", new BigDecimal("1.0"), ".zip").exists());
  }

  @Test
  public void testCalculateChecksum() throws Exception {
    File file = Files.writeString(tempDir.resolve("abc.txt"), "abc", StandardCharsets.UTF_8).toFile();

    assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", manager.calculateChecksum(file));
  }

  @Test
  public void testCalculateArchiveChecksumIgnoresMetadata() throws Exception {
    File archive = zip("a.zip", Map.of("occurrence.txt", "id\n1\n", "eml.xml", "<eml>v1</eml>"));
    File changedEml = zip("b.zip", Map.of("occurrence.txt", "id\n1\n", "eml.xml", "<eml>v2</eml>"));
    File changedDatapackage = zip("c.zip", Map.of("occurrence.txt", "id\n1\n", "datapackage.json", "{}"));
    File changedData = zip("d.zip", Map.of("occurrence.txt", "id\n2\n", "eml.xml", "<eml>v1</eml>"));

    String checksum = manager.calculateArchiveChecksum(archive);

    assertEquals(checksum, manager.calculateArchiveChecksum(changedEml));
    assertEquals(checksum, manager.calculateArchiveChecksum(changedDatapackage));
    assertNotEquals(checksum, manager.calculateArchiveChecksum(changedData));
  }

  @Test
  public void testFileSourcesResourceUnchanged() throws Exception {
    Resource resource = publishedFileSourcesResource();

    assertTrue(manager.isFileSourcesResourceUnchangedSinceLastPublication(resource));
  }

  @Test
  public void testFileSourcesResourceWithChangedSources() throws Exception {
    Resource resource = publishedFileSourcesResource();
    resource.setSourcesModified(AFTER_PUBLICATION);

    assertFalse(manager.isFileSourcesResourceUnchangedSinceLastPublication(resource));
  }

  /**
   * Metadata edited, source files not re-uploaded: the resource must be published.
   */
  @Test
  public void testFileSourcesResourceWithChangedMetadata() throws Exception {
    Resource resource = publishedFileSourcesResource();
    resource.setMetadataModified(AFTER_PUBLICATION);

    assertFalse(manager.isFileSourcesResourceUnchangedSinceLastPublication(resource));
  }

  /**
   * Mapping edited, source files not re-uploaded: the resource must be published.
   */
  @Test
  public void testFileSourcesResourceWithChangedMappings() throws Exception {
    Resource resource = publishedFileSourcesResource();
    resource.setMappingsModified(AFTER_PUBLICATION);

    assertFalse(manager.isFileSourcesResourceUnchangedSinceLastPublication(resource));
  }

  @Test
  public void testResourceWithSqlSourceIsNotJudgedByDates() throws Exception {
    Resource resource = publishedFileSourcesResource();
    SqlSource sql = new SqlSource();
    sql.setName("db");
    resource.addSource(sql, false);

    assertFalse(manager.isFileSourcesResourceUnchangedSinceLastPublication(resource));
  }

  @Test
  public void testPublishSkipsUnchangedResourceBeforeGenerating() throws Exception {
    Resource resource = publishedFileSourcesResource();
    BaseAction action = mock(BaseAction.class);
    when(action.getText("publishing.notChanged")).thenReturn("Not changed");

    assertFalse(manager.publish(resource, new BigDecimal("2.0"), action, true));

    // no new version, nothing generated
    assertNull(resource.findVersionHistory(new BigDecimal("2.0")));
    assertTrue(manager.getProcessFutures().isEmpty());
    StatusReport report = manager.status(SHORTNAME);
    assertTrue(report.isCompleted());
    assertFalse(report.hasException());
    assertEquals("Not changed", report.getState());
    // not a failure
    assertFalse(manager.getProcessFailures().containsKey(SHORTNAME));
    assertEquals(PublicationAttempt.Outcome.NOT_CHANGED, manager.getLastAttempt(SHORTNAME).getOutcome());
  }

  @Test
  public void testPublishSkipsUnchangedMetadataOnlyResource() throws Exception {
    Resource resource = resource();
    resource.setCoreType(Resource.CoreRowType.METADATA.toString());
    resource.setMetadataModified(BEFORE_PUBLICATION);
    resource.setLastPublished(PUBLICATION);
    BaseAction action = mock(BaseAction.class);
    when(action.getText("publishing.metadataNotChanged")).thenReturn("Metadata not changed");

    assertFalse(manager.publish(resource, new BigDecimal("2.0"), action, true));

    assertNull(resource.findVersionHistory(new BigDecimal("2.0")));
    assertEquals("Metadata not changed", manager.status(SHORTNAME).getState());
  }

  /**
   * Auto-publishing with "skip if unchanged" moves on to the next date, instead of retrying on every monitor cycle.
   */
  @Test
  public void testPublishSkipMovesAutoPublishingToNextDate() throws Exception {
    Resource resource = publishedFileSourcesResource();
    resource.setPublicationMode(PublicationMode.AUTO_PUBLISH_ON);
    resource.setUpdateFrequency(MaintenanceUpdateFrequency.DAILY.getIdentifier());
    resource.setNextPublished(BEFORE_PUBLICATION);

    manager.publish(resource, new BigDecimal("2.0"), mock(BaseAction.class), true);

    assertTrue(resource.getNextPublished().after(new Date()));
    verify(resourceManager).save(resource);
  }

  @Test
  public void testNeverPublishedResourceIsNotUnchanged() throws Exception {
    Resource resource = publishedFileSourcesResource();
    resource.setLastPublished(null);
    assertFalse(manager.isUnchangedSinceLastPublication(resource));

    Resource metadataOnly = resource();
    metadataOnly.setCoreType(Resource.CoreRowType.METADATA.toString());
    metadataOnly.setMetadataModified(BEFORE_PUBLICATION);
    assertFalse(manager.isUnchangedSinceLastPublication(metadataOnly));
  }

  @Test
  public void testResourceWithPendingVisibilityChangeIsNotUnchanged() throws Exception {
    Resource resource = publishedFileSourcesResource();
    resource.setPendingStatus(PublicationStatus.PUBLIC);

    assertFalse(manager.isUnchangedSinceLastPublication(resource));
  }

  @Test
  public void testMetadataOnlyResourceWithChangedMetadataIsNotUnchanged() {
    Resource resource = resource();
    resource.setCoreType(Resource.CoreRowType.METADATA.toString());
    resource.setMetadataModified(AFTER_PUBLICATION);
    resource.setLastPublished(PUBLICATION);

    assertFalse(manager.isUnchangedSinceLastPublication(resource));
  }

  @Test
  public void testChangedFileSourcesResourceIsNotUnchanged() throws Exception {
    Resource resource = publishedFileSourcesResource();
    assertTrue(manager.isUnchangedSinceLastPublication(resource));

    resource.setMappingsModified(AFTER_PUBLICATION);
    assertFalse(manager.isUnchangedSinceLastPublication(resource));
  }

  private Resource publishedFileSourcesResource() throws Exception {
    Resource resource = resource();
    TextFileSource csv = new TextFileSource();
    csv.setName("occurrence");
    resource.addSource(csv, false);
    ExcelFileSource excel = new ExcelFileSource();
    excel.setName("events");
    resource.addSource(excel, false);
    resource.setSourcesModified(BEFORE_PUBLICATION);
    resource.setMetadataModified(BEFORE_PUBLICATION);
    resource.setMappingsModified(BEFORE_PUBLICATION);
    resource.setLastPublished(PUBLICATION);
    return resource;
  }

  private Resource resource() {
    Resource resource = new Resource();
    resource.setShortname(SHORTNAME);
    return resource;
  }

  private void addFailures(String shortname, int count) {
    for (int i = 0; i < count; i++) {
      manager.getProcessFailures().computeIfAbsent(shortname, k -> new CopyOnWriteArrayList<>()).add(new Date());
    }
  }

  private File versionedFile(String prefix, BigDecimal version, String suffix) {
    return new File(resourceDir, prefix + version.toPlainString() + suffix);
  }

  private List<File> createVersionFiles(BigDecimal version) throws IOException {
    List<File> files = List.of(
        versionedFile("eml-", version, ".xml"),
        versionedFile("datapackage-", version, ".json"),
        versionedFile(SHORTNAME + "-", version, ".rtf"),
        versionedFile("dwca-", version, ".zip"),
        versionedFile("datapackage-", version, ".zip"));
    for (File f : files) {
      Files.writeString(f.toPath(), f.getName());
    }
    return files;
  }

  private File zip(String name, Map<String, String> entries) throws IOException {
    File file = tempDir.resolve(name).toFile();
    try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(file))) {
      for (String entry : entries.keySet().stream().sorted().toList()) {
        zos.putNextEntry(new ZipEntry(entry));
        zos.write(entries.get(entry).getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
      }
    }
    return file;
  }
}
