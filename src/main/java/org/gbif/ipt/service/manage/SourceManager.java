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
package org.gbif.ipt.service.manage;

import org.gbif.ipt.model.FileSource;
import org.gbif.ipt.model.Resource;
import org.gbif.ipt.model.Source;
import org.gbif.ipt.model.SourceLog;
import org.gbif.ipt.model.UrlSource;
import org.gbif.ipt.service.ImportException;
import org.gbif.ipt.service.InvalidFilenameException;
import org.gbif.ipt.service.SourceException;
import org.gbif.utils.file.ClosableReportingIterator;

import java.io.File;
import java.net.URI;
import java.util.List;
import java.util.Set;

import javax.annotation.Nullable;

/**
 * This interface details all methods associated with a source entity.
 */
public interface SourceManager {

  /**
   * Adds one text or excel file as a file source to a resource configuration.
   * The file will be analyzed to detect the character encoding and delimiters if not given explicitly in a dwc-a.
   *
   * @param resource   resource
   * @param file       the text or excel source file to be added to this resource
   * @param sourceName the preferred sourcename. If null the filename will be used
   *
   * @return file or excel source that has been added
   *
   * @throws ImportException if the file is empty or cannot be copied or read
   * @throws InvalidFilenameException if the source filename contained illegal characters
   */
  FileSource add(Resource resource, File file, @Nullable String sourceName)
    throws ImportException, InvalidFilenameException;

  /**
   * Adds a URL source to a resource configuration. It's downloaded and analysed asynchronously. When the URL is a zip
   * archive, the source reads one data file in it: the core if the archive's descriptor describes it, otherwise an
   * occurrence file, an event file or the largest file.
   *
   * @param resource        resource
   * @param url             the URL of the text file or archive
   * @param sourceName      name of the source
   * @param eachArchiveFile whether to also add a source for each of the other data files when the URL is a zip
   *                        archive, named after the source and the file
   *
   * @return URL source that has been added
   *
   * @throws ImportException if the source can't be added
   */
  UrlSource add(Resource resource, URI url, @Nullable String sourceName, boolean eachArchiveFile)
    throws ImportException;

  /**
   * Checks if a source is readable and analyzes its file size, number of rows and other source properties which will
   * be updated. A full analysis might take some time in particular for sql source, so one should use the the quick
   * full=false one as much as possible. For SQL sources the database connection and number of avilable columns will be
   * checked.
   *
   * @param source the source to analyze
   *
   * @return problem message if source is not readable
   */
  String analyze(Source source);

  /**
   * @param source a file or URL source
   *
   * @return what was found when the source was last analysed, or null if it hasn't been since the log was kept as
   *         JSON. Its log may then only be in the text file, see DataDir#sourceLogFile
   */
  SourceLog readLog(Source source);

  /**
   * @param source the source the log is of
   * @param log    the source's log, see {@link #readLog(Source)}
   *
   * @return the log as text, to download
   */
  String logText(Source source, SourceLog log);

  /**
   * Return list of source's column names.
   *
   * @param source source
   *
   * @return list of column names
   */
  List<String> columns(Source source);

  /**
   * Delete source from resource.
   *
   * @param resource resource
   * @param source   source
   *
   * @return true if the source was deleted
   */
  boolean delete(Resource resource, Source source);

  /**
   * Distinct values read from a source column.
   *
   * @param values          distinct values, in the order found
   * @param rowLimitReached true if reading stopped at the row limit while the source had more rows, so values that
   *                        first appear later are missing
   */
  record ColumnValues(Set<String> values, boolean rowLimitReached) {
  }

  /**
   * Retrieves the unique string values used in a given column of a source.
   * The maximum number of distinct values can be restricted.
   *
   * @param source    source
   * @param column    column to inspect, zero based numbering as used in the dwc archives
   * @param maxValues maximum number of distinct values to return. If zero or negative all values will be retrieved.
   * @param maxRows   maximum number of rows of an SQL source to inspect. If zero or negative all rows will be scanned.
   *                  Other sources are read to the end (or until maxValues values are found).
   *
   * @return unique values found in the column, and whether the row limit cut the reading short
   */
  ColumnValues inspectColumn(Source source, int column, int maxValues, int maxRows) throws SourceException;

  /**
   * Return sample rows from the dataset.
   *
   * @param source source
   * @param rows   number of rows to return
   *
   * @return sample rows from the dataset
   */
  List<String[]> peek(Source source, int rows);

  /**
   * Create a ClosableReportingIterator iterator for a source.
   *
   * @param source source
   *
   * @return a ClosableReportingIterator for a source
   */
  ClosableReportingIterator<String[]> rowIterator(Source source) throws SourceException;

  /**
   * Add a listener to a pool.
   *
   * @param listener listener
   */
  void addListener(ResourceUpdateListener listener);
}
