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
package org.gbif.ipt.model;

import org.gbif.ipt.config.JdbcSupport;

import java.util.Date;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;

/**
 * A SQL view based data source.
 * The view is configured via a fully custom and raw select statement that can use any db specific feature needed.
 */
public class SqlSource extends SourceBase {

  private static final Pattern HOST = Pattern.compile("[\\p{L}\\p{N}._\\-:,\\[\\]\\\\]+");

  private String sql;
  private JdbcSupport.JdbcInfo rdbms;
  private String host;
  private String database;
  private String username;
  private Date lastModified;
  private Password password = new Password();

  /**
   * Checks that the database of a DuckDB source is a plain local database file path.
   * <p>
   * The value is placed straight into the JDBC URL ({@code jdbc:duckdb:{database}}), and the driver reads
   * {@code ;key=value} options from the URL that override the connection properties. An option such as
   * {@code ;duckdb.read_only=false} or {@code ;session_init_sql_file=...} would undo the restrictions IPT opens the
   * database with, so URL options are refused. In-memory and MotherDuck (remote) databases are refused too, as IPT
   * only reads from a local database file.
   *
   * @param database the database of the SQL source
   * @return true if the database is a plain local file path
   */
  public static boolean isValidDuckDbDatabase(String database) {
    String db = database == null ? "" : database.trim();
    if (db.isEmpty() || db.contains(";") || db.contains("?")) {
      return false;
    }
    String lower = db.toLowerCase();
    return !lower.startsWith(":memory:") && !lower.startsWith("md:") && !lower.startsWith("motherduck:");
  }

  public String getDatabase() {
    return database;
  }

  public String getHost() {
    return host;
  }

  public String getJdbcDriver() {
    return rdbms.getDriver();
  }

  public String getJdbcUrl() {
    return rdbms.getJdbcUrl(this);

  }

  public String getPassword() {
    return password.password;
  }

  public JdbcSupport.JdbcInfo getRdbms() {
    return rdbms;
  }

  public String getSql() {
    return sql;
  }

  /**
   * The host is put in the JDBC URL as it is, so it can only have what a server name or address needs: no characters
   * that would start a path, options or credentials. Allows a port, an IPv6 address, an SQL Server instance
   * (server\instance) and several hosts separated by commas.
   *
   * @return true if the host is blank or valid, or the database type doesn't use one, e.g. a database that is a file
   */
  public boolean hasValidHost() {
    return !usesHost() || StringUtils.isBlank(host) || HOST.matcher(host.trim()).matches();
  }

  /**
   * The database is put in the JDBC URL as it is, so it can't have connection options, which follow a ';' or '?'.
   * An administrator can add options for all sources in jdbc.properties. After a host it can't start with '//' either:
   * with a host like "ldap" that makes the URL of another server.
   */
  public boolean hasValidDatabase() {
    String db = StringUtils.trimToEmpty(database);
    return !StringUtils.containsAny(db, ';', '?')
        && db.chars().noneMatch(Character::isISOControl)
        && !(usesHost() && db.startsWith("//"));
  }

  private boolean usesHost() {
    return rdbms == null || rdbms.usesHost();
  }

  /**
   * The configured sql with an additional limit clause.
   * The exact format of this clause depends on the database and is kept in the JdbcSupport.
   * Select TOP ?, Where ROWNUM<? and LIMIT ? are readily supported.
   *
   * @param limit the number of rowIterator to limit this query by
   *
   * @return the final sql string
   */
  public String getSqlLimited(int limit) {
    return rdbms.addLimit(sql, limit);
  }

  public String getUsername() {
    return username;
  }

  public void setDatabase(String database) {
    this.database = database;
  }

  public void setHost(String host) {
    this.host = host;
  }

  public void setPassword(String password) {
    this.password.password = password;
  }

  public void setRdbms(JdbcSupport.JdbcInfo rdbms) {
    this.rdbms = rdbms;
  }

  public void setSql(String sql) {
    this.sql = sql;
  }

  public void setUsername(String username) {
    this.username = username;
  }

  @Override
  public SourceType getSourceType() {
    return SourceType.SQL;
  }

  public Date getLastModified() {
    return lastModified;
  }

  @Override
  public void setLastModified(Date lastModified) {
    this.lastModified = lastModified;
  }
}
