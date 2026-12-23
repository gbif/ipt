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

import org.gbif.ipt.config.AppConfig;
import org.gbif.ipt.config.DataDir;
import org.gbif.ipt.config.JdbcSupport;
import org.gbif.ipt.model.Resource;
import org.gbif.ipt.model.SqlSource;
import org.gbif.ipt.model.UrlSource;
import org.gbif.ipt.service.file.FileStoreManager;

import java.io.File;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.DriverPropertyInfo;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.logging.Logger;

import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * What a source may open: URL sources only read from the web, and the host and database of an SQL source can't change
 * how the IPT connects. Checked when a source is used, as sources also come from uploaded resource.xml files.
 */
public class SourceManagerImplAccessTest {

  @TempDir
  Path dir;

  private FileStoreManager fileStoreManager;
  private SourceManagerImpl manager;
  private JdbcSupport.JdbcInfo rdbms;
  private RecordingDriver driver;

  @BeforeEach
  public void setup() throws Exception {
    DataDir dataDir = mock(DataDir.class);
    when(dataDir.tmpFile(anyString())).thenAnswer(i -> dir.resolve(i.getArgument(0, String.class)).toFile());
    when(dataDir.sourceLogFile(any(), any())).thenReturn(dir.resolve("source.log").toFile());
    when(dataDir.sourceLogJsonFile(any(), any())).thenReturn(dir.resolve("source.log.json").toFile());
    fileStoreManager = mock(FileStoreManager.class);
    manager = new SourceManagerImpl(mock(AppConfig.class), dataDir, fileStoreManager);

    rdbms = mock(JdbcSupport.JdbcInfo.class);
    when(rdbms.getDriver()).thenReturn(RecordingDriver.class.getName());
    when(rdbms.usesHost()).thenReturn(true);
    when(rdbms.getJdbcUrl(any(SqlSource.class))).thenAnswer(i -> {
      SqlSource source = i.getArgument(0);
      return "jdbc:recording://" + source.getHost() + "/" + source.getDatabase();
    });
    driver = new RecordingDriver();
    DriverManager.registerDriver(driver);
  }

  @AfterEach
  public void deregister() throws SQLException {
    DriverManager.deregisterDriver(driver);
  }

  @Test
  public void localFileIsNotReadAsUrl() throws Exception {
    UrlSource source = urlSource(localFile().toURI());

    assertNull(source.rowIterator());
    assertTrue(source.columns().isEmpty());
  }

  @Test
  public void localFileIsNotDownloaded() throws Exception {
    UrlSource source = urlSource(localFile().toURI());

    manager.analyze(source);

    assertFalse(source.isReadable());
    assertFalse(source.isProcessing());
    verify(fileStoreManager, never()).downloadDataFile(anyString(), anyString(), any(), any());
  }

  @Test
  public void redirectToLocalFileIsNotFollowed() throws Exception {
    String target = localFile().toURI().toString();
    HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    server.createContext("/", exchange -> {
      exchange.getResponseHeaders().add("Location", target);
      exchange.sendResponseHeaders(302, -1);
      exchange.close();
    });
    server.start();
    try {
      UrlSource source = urlSource(URI.create("http://localhost:" + server.getAddress().getPort() + "/data.csv"));

      manager.analyze(source);

      assertFalse(source.isReadable());
      verify(fileStoreManager, never()).downloadDataFile(anyString(), anyString(), any(), any());
    } finally {
      server.stop(0);
    }
  }

  @ParameterizedTest
  @CsvSource({
      "db.example.org?option=1, biodiversity",
      "db.example.org/other?option=1&x=, biodiversity",
      "db.example.org;option=1, biodiversity",
      "(host=db.example.org), biodiversity",
      "user@db.example.org, biodiversity",
      "db.example.org, biodiversity?option=1",
      "db.example.org, biodiversity;option=1",
      "ldap, //db.example.org/biodiversity"
  })
  public void connectionOptionsAreRefused(String host, String database) {
    assertThrows(SQLException.class, () -> manager.getDbConnection(sqlSource(host, database)));
    assertEquals(List.of(), driver.urls);
  }

  @ParameterizedTest
  @CsvSource({
      "localhost, biodiversity",
      "db.example.org:3306, IPT_Test",
      "10.0.0.5:1433, my-db.v2",
      "[2001:db8::1]:5432, biodiversity",
      "server\\SQLEXPRESS, Biodiversity Data",
      "db1.example.org:5432\\,db2.example.org:5432, biodiversity",
      "oracle.example.org, 1521:ORCL",
      "oracle.example.org, 1521/service.example.org"
  })
  public void plainHostAndDatabaseConnect(String host, String database) throws Exception {
    String plainHost = host.replace("\\,", ",");
    manager.getDbConnection(sqlSource(plainHost, database));
    assertEquals(List.of("jdbc:recording://" + plainHost + "/" + database), driver.urls);
  }

  /**
   * The form asks for a host even if the database is a file, so anything can be in it. It isn't in the JDBC URL.
   */
  @Test
  public void hostIsIgnoredWhenTheDatabaseIsAFile() throws Exception {
    when(rdbms.usesHost()).thenReturn(false);
    when(rdbms.getJdbcUrl(any(SqlSource.class)))
        .thenAnswer(i -> "jdbc:recording:" + i.getArgument(0, SqlSource.class).getDatabase());

    manager.getDbConnection(sqlSource("n/a", "//server/share/data.db"));
    assertEquals(List.of("jdbc:recording://server/share/data.db"), driver.urls);

    assertThrows(SQLException.class, () -> manager.getDbConnection(sqlSource("n/a", "/data/data.db?option=1")));
  }

  private File localFile() throws Exception {
    return Files.writeString(dir.resolve("local.csv"), "id\tname\n1\tlocal\n", StandardCharsets.UTF_8).toFile();
  }

  private UrlSource urlSource(URI url) throws Exception {
    Resource resource = new Resource();
    resource.setShortname("res1");
    UrlSource source = new UrlSource();
    source.setName("data");
    source.setEncoding("UTF-8");
    source.setIgnoreHeaderLines(1);
    source.setReadable(true);
    source.setUrl(url);
    source.setResource(resource);
    resource.addSource(source, true);
    return source;
  }

  private SqlSource sqlSource(String host, String database) {
    SqlSource source = new SqlSource();
    source.setName("occurrence");
    source.setRdbms(rdbms);
    source.setHost(host);
    source.setDatabase(database);
    source.setUsername("ipt");
    source.setPassword("");
    return source;
  }

  /**
   * Keeps the URLs it's asked to connect to.
   */
  public static class RecordingDriver implements Driver {

    private final List<String> urls = new ArrayList<>();

    @Override
    public Connection connect(String url, Properties info) {
      if (!acceptsURL(url)) {
        return null;
      }
      urls.add(url);
      return mock(Connection.class);
    }

    @Override
    public boolean acceptsURL(String url) {
      return url.startsWith("jdbc:recording:");
    }

    @Override
    public DriverPropertyInfo[] getPropertyInfo(String url, Properties info) {
      return new DriverPropertyInfo[0];
    }

    @Override
    public int getMajorVersion() {
      return 1;
    }

    @Override
    public int getMinorVersion() {
      return 0;
    }

    @Override
    public boolean jdbcCompliant() {
      return false;
    }

    @Override
    public Logger getParentLogger() {
      return Logger.getGlobal();
    }
  }
}
