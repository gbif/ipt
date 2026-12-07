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

import org.gbif.ipt.IptBaseTest;
import org.gbif.ipt.config.AppConfig;
import org.gbif.ipt.config.DataDir;
import org.gbif.ipt.config.JdbcSupport;
import org.gbif.ipt.model.Resource;
import org.gbif.ipt.model.Source;
import org.gbif.ipt.model.SqlSource;
import org.gbif.ipt.model.TextFileSource;
import org.gbif.ipt.service.admin.RegistrationManager;
import org.gbif.ipt.service.manage.ResourceManager;
import org.gbif.ipt.service.manage.SourceManager;
import org.gbif.ipt.struts2.SimpleTextProvider;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.apache.struts2.dispatcher.multipart.UploadedFile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class SourceActionTest extends IptBaseTest {

  private SourceAction action;
  private ResourceManager resourceManager;
  private SourceManager sourceManager;

  @BeforeEach
  public void setup() throws IOException {
    // mock action
    resourceManager = mock(ResourceManager.class);
    sourceManager = mock(SourceManager.class);
    action = new SourceAction(new SimpleTextProvider(), mock(AppConfig.class), mock(RegistrationManager.class),
      resourceManager, sourceManager, mock(JdbcSupport.class), mock(DataDir.class));
  }

  @Test
  public void testAlertColumnNumberChange() {
    Source src = new TextFileSource();
    src.setName("images");
    action.setSource(src);

    assertFalse(action.alertColumnNumberChange(false, 1, 2));
    assertFalse(action.alertColumnNumberChange(true, 0, 0));
    assertFalse(action.alertColumnNumberChange(true, 10, 10));
    assertTrue(action.alertColumnNumberChange(true, 1, 2));
    assertTrue(action.alertColumnNumberChange(true, 2, 1));
  }

  @Test
  public void testAlertColumnNamesChange() {
    Source src = new TextFileSource();
    src.setName("occurrence");
    action.setSource(src);
    HttpServletResponse response = mock(HttpServletResponse.class);
    action.setServletResponse(response);

    assertFalse(action.alertColumnNamesChange(List.of(), List.of("name")));
    assertFalse(action.alertColumnNamesChange(List.of("id", "name"), List.of("id", "name")));
    assertFalse(action.alertColumnNamesChange(List.of("id", "name"), List.of("id")));
    assertTrue(action.getActionWarnings().isEmpty());
    assertTrue(action.alertColumnNamesChange(List.of("id", "name"), List.of("name", "id")));
    String warning = "The column names or order in source occurrence have changed. Review all mappings to this source.";
    assertTrue(action.getActionWarnings().contains(warning), () -> "Warnings: " + action.getActionWarnings());
    verify(response).addHeader("X-Warning-Message", warning);
    assertTrue(action.alertColumnNamesChange(List.of("id", "name"), List.of("id", "species")));
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  public void testReplacingMappedFileComparesReadableHeaders(boolean readable, @TempDir Path tmpDir) throws Exception {
    Path path = Files.writeString(tmpDir.resolve("occurrence.csv"), "name,id\nOak,123\n");
    TextFileSource existing = new TextFileSource();
    existing.setName("occurrence.csv");
    existing.setColumns(2);
    existing.setIgnoreHeaderLines(1);
    TextFileSource replacement = new TextFileSource();
    replacement.setName("occurrence.csv");
    replacement.setColumns(2);
    replacement.setIgnoreHeaderLines(1);

    Resource resource = mock(Resource.class);
    when(resourceManager.get("res1")).thenReturn(resource);
    when(resource.getSource("occurrence.csv")).thenReturn(existing);
    when(resource.hasMappedSource(existing)).thenReturn(true);
    if (readable) {
      when(sourceManager.columns(same(existing))).thenReturn(List.of("id", "name"));
      when(sourceManager.columns(same(replacement))).thenReturn(List.of("name", "id"));
    } else {
      when(sourceManager.columns(same(existing))).thenThrow(new IllegalStateException("Prior file unavailable"));
    }
    when(sourceManager.add(resource, path.toFile(), "occurrence.csv")).thenReturn(replacement);
    String warning = "The column names or order in source " + replacement.getName()
        + " have changed. Review all mappings to this source.";

    UploadedFile upload = mock(UploadedFile.class);
    when(upload.getContent()).thenReturn(path.toFile());
    when(upload.getOriginalName()).thenReturn("occurrence.csv");
    when(upload.getContentType()).thenReturn("text/csv");
    HttpServletRequest request = mock(HttpServletRequest.class);
    when(request.getParameter("r")).thenReturn("res1");
    when(request.getMethod()).thenReturn("POST");
    HttpServletResponse response = mock(HttpServletResponse.class);
    action.setServletRequest(request);
    action.setServletResponse(response);
    action.setSession(new HashMap<>());
    action.setSourceType("source-file");
    action.withUploadedFiles(List.of(upload));
    action.prepare();

    assertEquals(SourceAction.SUCCESS, action.add());
    InOrder reads = inOrder(sourceManager);
    reads.verify(sourceManager).columns(same(existing));
    reads.verify(sourceManager).add(resource, path.toFile(), "occurrence.csv");
    if (readable) {
      reads.verify(sourceManager).columns(same(replacement));
      assertTrue(action.getActionWarnings().contains(warning), () -> "Warnings: " + action.getActionWarnings());
      verify(response).addHeader("X-Warning-Message", warning);
    } else {
      assertTrue(action.getActionWarnings().isEmpty());
    }
  }

  /**
   * No resource parameter: must return 404 instead of throwing an NPE.
   */
  @Test
  public void testNoResourceSelectedReturnsNotFound() throws Exception {
    HttpServletRequest req = mock(HttpServletRequest.class);
    when(req.getParameter("id")).thenReturn("occurrence");
    when(req.getMethod()).thenReturn("GET");
    action.setServletRequest(req);
    action.setSession(new HashMap<>());

    action.prepare();
    assertEquals(SourceAction.NOT_FOUND, action.peek());
    assertEquals(SourceAction.NOT_FOUND, action.execute());

    // POST: validation must not touch the missing resource
    when(req.getMethod()).thenReturn("POST");
    action.validate();
    assertEquals(SourceAction.NOT_FOUND, action.execute());
  }

  /**
   * The resource exists but has no source with the requested id: must return 404 instead of rendering the source
   * form without a source.
   */
  @Test
  public void testUnknownSourceReturnsNotFound() throws Exception {
    Resource resource = new Resource();
    resource.setShortname("res1");
    when(resourceManager.get("res1")).thenReturn(resource);

    HttpServletRequest req = mock(HttpServletRequest.class);
    when(req.getParameter("r")).thenReturn("res1");
    when(req.getParameter("id")).thenReturn("occurrences");
    when(req.getMethod()).thenReturn("GET");
    action.setServletRequest(req);
    action.setSession(new HashMap<>());

    action.prepare();
    // an action error would make the workflow interceptor return the input form before execute()
    assertFalse(action.hasErrors());
    assertEquals(SourceAction.NOT_FOUND, action.execute());
    assertEquals(SourceAction.NOT_FOUND, action.peek());
    assertEquals(SourceAction.NOT_FOUND, action.delete());
  }

  /**
   * No source id: prepare() creates a new, unsaved SQL source, which peek must not try to preview (it threw a 500).
   */
  @Test
  public void testPeekWithoutIdReturnsBadRequest() throws Exception {
    Resource resource = new Resource();
    resource.setShortname("res1");
    when(resourceManager.get("res1")).thenReturn(resource);

    HttpServletRequest req = mock(HttpServletRequest.class);
    when(req.getParameter("r")).thenReturn("res1");
    when(req.getParameter("id")).thenReturn("");
    when(req.getMethod()).thenReturn("GET");
    action.setServletRequest(req);
    action.setSession(new HashMap<>());

    action.prepare();
    assertEquals(SourceAction.BAD_REQUEST, action.peek());
  }

  /**
   * No resource parameter: a resource stored in the session, e.g. by IPT versions up to 3.3.7, must not be used instead.
   */
  @Test
  public void testSessionResourceIsNotUsed() throws Exception {
    Resource resource = new Resource();
    resource.setShortname("res1");
    when(resourceManager.get("res1")).thenReturn(resource);

    HttpServletRequest req = mock(HttpServletRequest.class);
    when(req.getParameter("id")).thenReturn("occurrences");
    when(req.getMethod()).thenReturn("GET");
    action.setServletRequest(req);
    Map<String, Object> session = new HashMap<>();
    session.put("curr_resource", "res1");
    action.setSession(session);

    action.prepare();
    assertNull(action.getResource());
    assertEquals(SourceAction.NOT_FOUND, action.execute());
  }

  /**
   * Saving a DuckDB source with connection options, an in-memory or a MotherDuck database in the database field must
   * fail validation: the options would undo the restrictions the database is opened with (#3283).
   */
  @ParameterizedTest
  @ValueSource(strings = {
      "/data/occ.duckdb;duckdb.read_only=false",
      "/data/occ.duckdb;session_init_sql_file=/data/init.sql",
      "/data/occ.duckdb?enable_external_access=true",
      ":memory:",
      "md:my_db"
  })
  public void testDuckDbDatabaseWithOptionsIsRefusedOnSave(String database) throws Exception {
    assertTrue(validateDuckDbSource(database).containsKey("sqlSource.database"));
  }

  @Test
  public void testDuckDbDatabaseFileIsAcceptedOnSave() throws Exception {
    assertFalse(validateDuckDbSource("/data/occurrences.duckdb").containsKey("sqlSource.database"));
  }

  private Map<String, List<String>> validateDuckDbSource(String database) throws Exception {
    Resource resource = new Resource();
    resource.setShortname("res1");
    when(resourceManager.get("res1")).thenReturn(resource);

    HttpServletRequest req = mock(HttpServletRequest.class);
    when(req.getParameter("r")).thenReturn("res1");
    when(req.getMethod()).thenReturn("POST");
    action.setServletRequest(req);
    action.setSession(new HashMap<>());
    action.prepare();

    SqlSource source = new SqlSource();
    source.setName("occurrences");
    source.setDatabase(database);
    source.setSql("SELECT * FROM occurrence");
    action.setSource(source);
    action.setRdbms("duckdb");
    action.validateHttpPostOnly();
    return action.getFieldErrors();
  }
}
