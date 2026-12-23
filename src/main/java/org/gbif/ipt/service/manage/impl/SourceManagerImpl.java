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

import org.gbif.dwc.Archive;
import org.gbif.dwc.ArchiveFile;
import org.gbif.dwc.DwcFiles;
import org.gbif.dwc.UnsupportedArchiveException;
import org.gbif.ipt.config.AppConfig;
import org.gbif.ipt.config.DataDir;
import org.gbif.ipt.model.ExcelFileSource;
import org.gbif.ipt.model.FileSource;
import org.gbif.ipt.model.Resource;
import org.gbif.ipt.model.RowIterable;
import org.gbif.ipt.model.Source;
import org.gbif.ipt.model.SourceFileProblem;
import org.gbif.ipt.model.SourceLog;
import org.gbif.ipt.model.SqlSource;
import org.gbif.ipt.model.TextFileSource;
import org.gbif.ipt.model.UrlMetadata;
import org.gbif.ipt.model.UrlSource;
import org.gbif.ipt.service.AlreadyExistingException;
import org.gbif.ipt.service.BaseManager;
import org.gbif.ipt.service.ImportException;
import org.gbif.ipt.service.InvalidFilenameException;
import org.gbif.ipt.service.SourceException;
import org.gbif.ipt.service.file.DataFile;
import org.gbif.ipt.service.file.FileStoreManager;
import org.gbif.ipt.service.manage.SourceManager;
import org.gbif.ipt.service.manage.ResourceUpdateListener;
import org.gbif.ipt.utils.IptFileUtils;
import org.gbif.ipt.utils.URLUtils;
import org.gbif.utils.file.ClosableIterator;
import org.gbif.utils.file.ClosableReportingIterator;
import org.gbif.utils.file.csv.UnknownDelimitersException;
import org.gbif.utils.file.tabular.TabularFileNormalizer;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.StringWriter;
import java.io.UnsupportedEncodingException;
import java.io.Writer;
import java.net.URI;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.SQLWarning;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.annotation.Nullable;

import org.apache.commons.io.FileUtils;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

import static org.gbif.ipt.service.file.MediaTypeAndFormatDetector.APPLICATION_ZIP;

public class SourceManagerImpl extends BaseManager implements SourceManager {

  // the key the core of an archive is also kept under in the files its descriptor describes
  private static final String CORE_KEY = "";

  private static final ObjectMapper SOURCE_LOG_MAPPER =
    new ObjectMapper().setSerializationInclusion(JsonInclude.Include.NON_NULL)
      // logs written by a later version can still be read
      .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

  private static class ColumnIterator implements ClosableIterator<Object> {

    private final ClosableReportingIterator<String[]> rows;
    private final int column;

    ColumnIterator(RowIterable source, int column) throws IOException {
      rows = source.rowIterator();
      this.column = column;
    }

    @Override
    public void close() throws Exception {
      rows.close();
    }

    @Override
    public boolean hasNext() {
      return rows.hasNext();
    }

    @Override
    public Object next() {
      String[] row = rows.next();
      if (row == null || row.length < column) {
        return null;
      }
      return row[column];
    }

    @Override
    public void remove() {
      // unsupported
    }
  }

  /**
   * Closes the result set, statement and connection of an SQL iterator, each one even if closing another fails.
   * Any of them can be null. An open connection keeps the database in use, e.g. a shared DuckDB instance with its
   * memory and file lock.
   */
  private void closeSqlResources(ResultSet rs, Statement stmt, Connection conn, String sourceName) {
    for (AutoCloseable resource : new AutoCloseable[] {rs, stmt, conn}) {
      if (resource != null) {
        try {
          resource.close();
        } catch (Exception e) {
          LOG.error("Can't close iterator for SQL source {}", sourceName, e);
        }
      }
    }
  }

  private class SqlColumnIterator implements ClosableIterator<Object> {

    private final Connection conn;
    private final Statement stmt;
    private final ResultSet rs;
    private final int column;
    private boolean hasNext;
    private final String sourceName;

    public SqlColumnIterator(SqlSource source, int column) throws SQLException {
      this(source, column, source.getSql());
    }

    public SqlColumnIterator(SqlSource source, int column, int limit) throws SQLException {
      this(source, column, source.getSqlLimited(limit));
    }

    /**
     * SqlColumnIterator constructor
     *
     * @param source of the sql data
     * @param column to inspect, zero based numbering as used in the dwc archives
     * @param sql statement to query in the sql source
     */
    private SqlColumnIterator(SqlSource source, int column, String sql) throws SQLException {
      this.column = column + 1;
      sourceName = source.getName();
      Connection c = getDbConnection(source);
      Statement s = null;
      ResultSet r = null;
      try {
        s = c.createStatement(ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY);
        source.getRdbms().enableLargeResultSet(s);
        LOG.debug("Executing SQL {}", sql);
        r = s.executeQuery(sql);
        this.hasNext = r.next();
      } catch (SQLException | RuntimeException e) {
        // the caller gets no iterator to close
        closeSqlResources(r, s, c, sourceName);
        throw e;
      }
      this.conn = c;
      this.stmt = s;
      this.rs = r;
    }

    @Override
    public void close() {
      closeSqlResources(rs, stmt, conn, sourceName);
    }

    @Override
    public boolean hasNext() {
      return hasNext;
    }

    @Override
    public Object next() {
      String val = null;
      if (hasNext) {
        try {
          // the cursor is on the current row: read it, then move on
          val = rs.getString(column);
          hasNext = rs.next();
        } catch (SQLException e2) {
          hasNext = false;
        }
      }
      return val;
    }

    @Override
    public void remove() {
      // unsupported
    }
  }

  private class SqlRowIterator implements ClosableReportingIterator<String[]> {

    private final Connection conn;
    private final Statement stmt;
    private final ResultSet rs;
    private boolean hasNext;
    private final String sourceName;
    private final int rowSize;
    private boolean rowError;
    private String errorMessage;
    private Exception exception;

    SqlRowIterator(SqlSource source) throws SQLException {
      sourceName = source.getName();
      this.rowError = false;
      Connection c = getDbConnection(source);
      Statement s = null;
      ResultSet r = null;
      try {
        s = c.createStatement(ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY);
        source.getRdbms().enableLargeResultSet(s);
        LOG.debug("Executing SQL {}", source.getSql());
        r = s.executeQuery(source.getSql());
        this.rowSize = r.getMetaData().getColumnCount();
        this.hasNext = r.next();
      } catch (SQLException | RuntimeException e) {
        // the caller gets no iterator to close
        closeSqlResources(r, s, c, sourceName);
        throw e;
      }
      this.conn = c;
      this.stmt = s;
      this.rs = r;
    }

    @Override
    public void close() {
      closeSqlResources(rs, stmt, conn, sourceName);
    }

    @Override
    public boolean hasNext() {
      return hasNext;
    }

    @Override
    public String[] next() {
      String[] val = new String[rowSize];
      if (hasNext) {
        try {
          resetReportingIterator();
          int gotTo = 0; // field reached in row
          try {
            for (int i = 1; i <= rowSize; i++) {
              val[i - 1] = rs.getString(i);
              gotTo = i;
            }
          } catch (SQLException exOnRow) {
            LOG.debug("Exception caught reading row: {}", exOnRow.getMessage(), exOnRow);
            rowError = true;
            exception = exOnRow;

            // construct error message showing exception and problem row
            StringBuilder msg = new StringBuilder();
            msg.append("Exception caught reading row: ");
            msg.append(exOnRow.getMessage());
            msg.append("\n");
            msg.append("Row: ");
            for (int i = 0; i < gotTo; i++) {
              msg.append("[").append(val[i]).append("]");
            }
            errorMessage = msg.toString();
          } finally {
            // forward rs cursor
            hasNext = rs.next();
          }
        } catch (SQLException e2) {
          // Exception on advancing cursor, assume no more rows.
          LOG.debug("Exception caught advancing cursor: {}", e2.getMessage(), e2);
          hasNext = false;
          exception = e2;
          errorMessage = e2.getMessage();
        }
      }
      return val;
    }

    /**
     * Reset all iterator reporting parameters.
     */
    private void resetReportingIterator() {
      rowError = false;
      exception = null;
      errorMessage = null;
    }

    @Override
    public void remove() {
      // unsupported
    }

    @Override
    public boolean hasRowError() {
      return rowError;
    }

    @Override
    public String getErrorMessage() {
      return errorMessage;
    }

    @Override
    public Exception getException() {
      return exception;
    }
  }

  // default fetch sized used in SQL statements
  private static final int FETCH_SIZE = 10;
  // the maximum time in seconds that a driver will wait while attempting to connect to a database
  private static final int CONNECTION_TIMEOUT_SECS = 5;

  private static final String ACCEPTED_FILE_NAMES = "[\\w.\\-\\s\\)\\(]+";

  private FileStoreManager fileStoreManager;

  // Allowed characters in file names: alphanumeric characters, plus ".", "-", "_", ")", "(", and " "
  private Pattern acceptedPattern = Pattern.compile(ACCEPTED_FILE_NAMES);
  private final List<ResourceUpdateListener> listeners = new ArrayList<>();

  public SourceManagerImpl(AppConfig cfg, DataDir dataDir, FileStoreManager fileStoreManager) {
    super(cfg, dataDir);
    this.fileStoreManager = fileStoreManager;
  }

  // TODO: 24/04/2023 implement
  public static void copyArchiveFileProperties(File from, TextFileSource to) {
    to.setEncoding("UTF-8");
    to.setFieldsEnclosedBy(null);
    to.setFieldsTerminatedBy(",");
    to.setIgnoreHeaderLines(1);
  }
  public static void copyArchiveFileProperties(ArchiveFile from, TextFileSource to) {
    to.setEncoding(from.getEncoding());
    to.setFieldsEnclosedBy(from.getFieldsEnclosedBy() == null ? "\"" : from.getFieldsEnclosedBy().toString());
    to.setFieldsTerminatedBy(from.getFieldsTerminatedBy());
    to.setIgnoreHeaderLines(from.getIgnoreHeaderLines());
  }

  public static void copyArchiveFileProperties(ArchiveFile from, UrlSource to) {
    to.setEncoding(from.getEncoding());
    to.setFieldsEnclosedBy(from.getFieldsEnclosedBy() == null ? "\"" : from.getFieldsEnclosedBy().toString());
    to.setFieldsTerminatedBy(from.getFieldsTerminatedBy());
    to.setIgnoreHeaderLines(from.getIgnoreHeaderLines());
  }

  /**
   * Tests if the file name is composed of alphanumeric characters, plus ".", "-", "_", ")", "(", and " ".
   *
   * @param fileName the file name
   *
   * @return <tt> if accepted, <tt>false</tt> otherwise
   */
  protected boolean acceptableFileName(String fileName) {
    boolean matches = acceptedPattern.matcher(fileName).matches();
    if (!matches) {
      LOG.error("File name contains illegal characters: {}", fileName);
    }
    return matches;
  }

  private static String describeDelimiter(char delimiter) {
    switch (delimiter) {
      case '\t':
        return "tab";
      case ',':
        return "comma";
      case ';':
        return "semicolon";
      case '|':
        return "pipe (|)";
      default:
        return "'" + delimiter + "'";
    }
  }

  private ExcelFileSource addExcelFile() throws ImportException {
    ExcelFileSource src = new ExcelFileSource();
    // TODO: encoding, header rows, date format?
    src.setSheetIdx(0);
    return src;
  }

  private TextFileSource addTextFile(File file) throws ImportException {
    TextFileSource src = new TextFileSource();
    try {
      // analyze individual files using the dwca reader
      Archive arch = DwcFiles.fromLocation(file.toPath());
      copyArchiveFileProperties(arch.getCore(), src);
    } catch (UnknownDelimitersException e) {
      // this file is invalid
      LOG.info("Couldn't find the delimiters of {}: {}", file.getName(), e.getMessage());
      throw new ImportException(e);
    } catch (IOException e) {
      LOG.warn("Couldn't read {}", file.getName(), e);
      throw new ImportException(e);
    } catch (UnsupportedArchiveException e) {
      // fine, cant read it with dwca library, but might still be a valid file for manual setup
      LOG.debug("Couldn't analyse {} with the DwC-A reader: {}", file.getName(), e.getMessage());
    }
    return src;
  }

  /**
   * Copies an uploaded delimited text file into the resource's data directory, normalizing it on the
   * way so that quoted fields containing an embedded line break don't silently corrupt row/column
   * alignment further downstream (see https://github.com/gbif/ipt/issues/1135). IPT's own CSV reader
   * (org.gbif.utils.file.csv.CSVReader) locates record boundaries with BufferedReader#readLine(), which
   * knows nothing about quoting, so a literal newline inside a quoted value splits one record into two
   * as far as it is concerned. That corruption is invisible until publish time, when it typically shows
   * up as a confusing "missing occurrenceID" validation error on an otherwise unrelated row.
   * <p>
   * {@link TabularFileNormalizer} is backed by a proper RFC 4180 aware CSV parser (Jackson's
   * jackson-dataformat-csv, already a transitive dependency via gbif-common), so it treats a quoted
   * embedded line break as part of one logical record rather than a record boundary, strips it out
   * (along with other control characters), and rewrites the file with exactly one record per line. The
   * resulting file is what gets stored as the source and is what every later step (preview, mapping,
   * DwC-A generation) reads from.
   * <p>
   * The rewritten file is only kept if embedded line breaks were removed. Otherwise, the file is stored exactly as
   * uploaded, since the delimiter and quote are detected and a wrong guess would make the rewrite change values
   * (e.g. strip the tabs between columns when a comma is taken for the delimiter).
   * <p>
   * The file is also stored as uploaded if it can't be checked: if it has characters that aren't valid in the
   * encoding, or quoted values that can't be read with the delimiter and quote. Analysing the source reports those
   * (see {@link TextFileChecker}), for SourceAction to warn about, so the publisher can correct the source's settings
   * or upload a fixed file.
   *
   * @param uploadedFile file as uploaded by the publisher, untouched
   * @param destination  final location of the source file inside the resource's data directory
   * @param src          the source, already populated with the delimiter/quote/encoding settings
   *                      detected by {@code addTextFile(File)}
   */
  private void normalizeAndCopyTextFile(File uploadedFile, File destination, TextFileSource src)
    throws IOException {
    Charset charset = StringUtils.isNotBlank(src.getEncoding())
      ? Charset.forName(src.getEncoding()) : StandardCharsets.UTF_8;
    String delimiterStr = src.getFieldsTerminatedBy();
    char delimiter = StringUtils.isEmpty(delimiterStr) ? '\t' : delimiterStr.charAt(0);
    Character quoteChar = src.getFieldQuoteChar();

    if (quoteChar == null) {
      // nothing quoted means embedded line breaks can't be hiding inside a field per RFC 4180 -
      // skip the extra parsing pass and copy as-is
      FileUtils.copyFile(uploadedFile, destination);
      src.setLinesWithEmbeddedBreaksRemoved(0);
      return;
    }

    long physicalLinesBefore;
    try {
      physicalLinesBefore = countPhysicalLines(uploadedFile, charset);
    } catch (CharacterCodingException e) {
      // analysing the source reports the lines
      LOG.warn("Source file {} has characters that are not valid {}, storing it as uploaded", src.getName(),
               charset.name());
      FileUtils.copyFile(uploadedFile, destination);
      return;
    }

    File normalized = new File(destination.getParentFile(), destination.getName() + ".normalized");
    int recordsWritten;
    try {
      recordsWritten = TabularFileNormalizer.normalizeFile(
        uploadedFile.toPath(), normalized.toPath(), charset, delimiter, "\n", quoteChar);
    } catch (RuntimeException e) {
      LOG.warn("Source file {} can't be read with columns separated by {} and values quoted with {}, storing it as "
               + "uploaded", src.getName(), describeDelimiter(delimiter), quoteChar, e);
      FileUtils.deleteQuietly(normalized);
      FileUtils.copyFile(uploadedFile, destination);
      return;
    }

    // approximate: every embedded line break collapses two physical lines into one logical record,
    // so any shortfall between physical lines and records written is (at least) that many line breaks
    int linesRemoved = (int) Math.max(0, physicalLinesBefore - recordsWritten);
    src.setLinesWithEmbeddedBreaksRemoved(linesRemoved);
    if (linesRemoved > 0) {
      Files.move(normalized.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING);
      LOG.warn("Removed {} embedded line break(s) from quoted field(s) in source file {} while normalizing it "
                + "for upload", linesRemoved, src.getName());
    } else {
      FileUtils.deleteQuietly(normalized);
      FileUtils.copyFile(uploadedFile, destination);
    }
  }

  /**
   * Counts the lines of the file, and in doing so checks the whole file decodes in the given charset. The charset is
   * detected from the start of the file only, so a file can be mostly ASCII and still have bytes that aren't valid
   * in it further on (e.g. a value saved in another encoding by a manual edit).
   *
   * @throws CharacterCodingException if the file doesn't decode in the charset
   */
  private long countPhysicalLines(File file, Charset charset) throws IOException {
    long count = 0;
    try (BufferedReader reader = Files.newBufferedReader(file.toPath(), charset)) {
      while (reader.readLine() != null) {
        count++;
      }
    }
    return count;
  }

  @Override
  public FileSource add(Resource resource, File file, String fileName) throws ImportException,
    InvalidFilenameException {
    LOG.debug("ADDING SOURCE {} FROM {}", fileName, file.getAbsolutePath());

    if (acceptableFileName(fileName)) {
      // reject empty files, they would be added as readable sources with no columns
      if (file.length() == 0) {
        throw new ImportException("File is empty");
      }

      FileSource src;
      String suffix = FilenameUtils.getExtension(fileName);
      if (suffix != null && (suffix.equalsIgnoreCase("xls") || suffix.equalsIgnoreCase("xlsx"))) {
        src = addExcelFile();
      } else {
        src = addTextFile(file);
      }

      src.setName(fileName);
      src.setResource(resource);

      try {
        // copy file
        File ddFile = dataDir.sourceFile(resource, src);
        try {
          if (src instanceof TextFileSource) {
            normalizeAndCopyTextFile(file, ddFile, (TextFileSource) src);
          } else {
            FileUtils.copyFile(file, ddFile);
          }
        } catch (IOException e1) {
          throw new ImportException(StringUtils.defaultIfEmpty(e1.getMessage(), e1.toString()), e1);
        }
        src.setFile(ddFile);
        src.setLastModified(new Date());

        // add to resource, allow overwriting existing ones
        // if the file is uploaded not for the first time
        resource.addSource(src, true);
      } catch (AlreadyExistingException e) {
        throw new ImportException(e);
      }

      // analyze file
      analyze(src);
      return src;
    } else {
      throw new InvalidFilenameException("Filename contains illegal characters");
    }
  }

  @Override
  public UrlSource add(Resource resource, URI url, String sourceName, boolean eachArchiveFile) throws ImportException {
    LOG.debug("ADDING URL SOURCE {}", url);

    UrlSource src;
    String finalSourceName;
    if (StringUtils.isEmpty(sourceName)) {
      finalSourceName = FilenameUtils.getBaseName(url.toString());
      LOG.debug("No source name provided, extract from URL: {}", finalSourceName);
    } else {
      finalSourceName = sourceName;
    }

    src = new UrlSource();
    src.setProcessing(true);

    src.setName(finalSourceName);
    src.setUrl(url);
    src.setResource(resource);

    try {
      UrlMetadata urlMetadata = IptFileUtils.fetchUrlMetadata(url.toString());
      src.setFileSize(urlMetadata.getContentLength());
    } catch (IOException e) {
      LOG.info("Failed to read URL metadata from {}: {}", url, e.getMessage());
    }

    try {
      src.setLastModified(new Date());

      resource.addSource(src, true);
    } catch (AlreadyExistingException e) {
      throw new ImportException(e);
    }

    // once the source is in the resource, so it's found when the download is done
    downloadDataFromUrlAsync(resource, url, finalSourceName, eachArchiveFile);

    return src;
  }

  /**
   * @param eachArchiveFile whether to add a source for each of the other data files when the URL is a zip archive
   */
  private void downloadDataFromUrlAsync(Resource resource, URI url, String sourceName, boolean eachArchiveFile) {
    LOG.info("Staring asynchronous download data from the URL {}", url);
    UUID key = UUID.randomUUID();

    try {
      String encodedFileURL = url.toString();
      URLUtils.requireHttpUrl(encodedFileURL);

      Optional<String> redirectedUrl = URLUtils.getRedirectedUrl(encodedFileURL);
      if (redirectedUrl.isPresent()) {
        encodedFileURL = redirectedUrl.get();
        URLUtils.requireHttpUrl(encodedFileURL);
      }

      FileStoreManager.AsyncDownloadResult downloadResult =
          fileStoreManager.downloadDataFile(
              encodedFileURL,
              dataDir.tmpFile(key.toString()).getAbsolutePath(),
              resultDataFile -> {
                LOG.info(
                    "File has been downloaded and decompressed from URL {}, key {}", url, key);
                processSuccessfulDownload(key, resource, sourceName, resultDataFile, eachArchiveFile);
              },
              err -> {
                LOG.error("Error processing file", err);
                processFailedDownload(key, resource, sourceName, err.getMessage());
              });
      LOG.info("Asynchronous download {}", downloadResult);
    } catch (Exception e) {
      LOG.error("Failed to download data from URL {}", url);
      processFailedDownload(key, resource, sourceName, e.getMessage());
    }
  }

  private void processSuccessfulDownload(UUID key, Resource resource, String sourceName, DataFile dataFile,
                                         boolean eachArchiveFile) {
    LOG.info("Processing successful download {}", key);
    LOG.info("Data file: {}", dataFile);

    UrlSource src = (UrlSource) resource.getSource(sourceName);
    File downloadDir = dataDir.tmpFile(key.toString());
    if (src == null) {
      // deleted while it was downloaded
      LOG.warn("Source {} of resource {} not found for download {}", sourceName, resource.getShortname(), key);
      FileUtils.deleteQuietly(downloadDir);
      return;
    }

    try (Stream<Path> paths = Files.list(downloadDir.toPath()).filter(Files::isRegularFile)) {
      List<Path> files = paths.sorted().collect(Collectors.toList());
      boolean archive = dataFile != null && APPLICATION_ZIP.equals(dataFile.getReceivedAsMediaType());
      // how the archive's descriptor says its files are read, by file name
      Map<String, ArchiveFile> described = archive ? describedFiles(downloadDir) : Collections.emptyMap();
      List<Path> dataFiles = files.stream()
        .filter(path -> !archive || !path.getFileName().toString().toLowerCase().endsWith(".xml"))
        .collect(Collectors.toList());

      Path targetFile = archive && src.getArchiveFile() != null
        ? archiveFile(dataFiles, src.getArchiveFile())
        : chooseFile(dataFiles, described);
      // the source is read from the same file when it's read from the URL; none if the URL isn't a zip archive anymore
      src.setArchiveFile(archive ? targetFile.getFileName().toString() : null);
      processFile(resource, targetFile, src, described.get(targetFile.getFileName().toString()));

      for (Path file : files) {
        if (targetFile.equals(file)) {
          continue;
        }
        if (archive && eachArchiveFile && dataFiles.contains(file)) {
          addArchiveFileSource(resource, src, file, described.get(file.getFileName().toString()));
        } else {
          LOG.info("Skipped: {}", file.getFileName());
        }
      }

      FileUtils.deleteDirectory(downloadDir);

      notifyListeners(resource);
    } catch (Exception e) {
      // IOException, or a file that can't be read as a delimited text file
      LOG.error("Failed to process downloaded file(s) {}", key, e);
      processFailedDownload(key, resource, sourceName, e.getMessage());
    } finally {
      src.setProcessing(false);
    }
  }

  /**
   * The file in a downloaded zip archive that a URL source reads when it's analysed again, so what's mapped from it
   * stays the same.
   */
  private static Path archiveFile(List<Path> dataFiles, String name) throws IOException {
    return dataFiles.stream()
      .filter(path -> path.getFileName().toString().equals(name))
      .findFirst()
      .orElseThrow(() -> new IOException("The file " + name + " is not in the archive"));
  }

  /**
   * The file a URL source reads when it's added, or analysed again without one kept: the core of an archive whose
   * descriptor describes it, otherwise an occurrence file, an event file or the largest file.
   */
  private static Path chooseFile(List<Path> files, Map<String, ArchiveFile> described) throws IOException {
    ArchiveFile core = described.get(CORE_KEY);
    if (core != null) {
      String coreName = fileName(core);
      Optional<Path> coreFile = files.stream()
        .filter(path -> path.getFileName().toString().equals(coreName))
        .findFirst();
      if (coreFile.isPresent()) {
        return coreFile.get();
      }
    }
    for (String term : List.of("occurrence", "event")) {
      Optional<Path> matching = files.stream()
        .filter(path -> path.getFileName().toString().toLowerCase().contains(term))
        .findFirst();
      if (matching.isPresent()) {
        return matching.get();
      }
    }
    return files.stream()
      .max(Comparator.comparingLong(path -> path.toFile().length()))
      .orElseThrow(() -> new IOException("No data file was downloaded"));
  }

  /**
   * @return how the descriptor (meta.xml) of a downloaded archive says its files are read, by file name, with the core
   * also kept under {@link #CORE_KEY}; empty if there's no descriptor or it can't be read
   */
  private Map<String, ArchiveFile> describedFiles(File downloadDir) {
    Map<String, ArchiveFile> described = new HashMap<>();
    if (!new File(downloadDir, "meta.xml").isFile()) {
      return described;
    }
    try {
      Archive arch = DwcFiles.fromLocation(downloadDir.toPath());
      List<ArchiveFile> archiveFiles = new ArrayList<>();
      if (arch.getCore() != null) {
        archiveFiles.add(arch.getCore());
        described.put(CORE_KEY, arch.getCore());
      }
      archiveFiles.addAll(arch.getExtensions());
      for (ArchiveFile af : archiveFiles) {
        String name = fileName(af);
        if (name != null) {
          described.put(name, af);
        }
      }
    } catch (Exception e) {
      LOG.warn("Can't read the descriptor of the downloaded archive, its files are read as they're found", e);
      described.clear();
    }
    return described;
  }

  @Nullable
  private static String fileName(ArchiveFile af) {
    return af.getLocationFiles().isEmpty() ? null : af.getLocationFiles().get(0).getName();
  }

  /**
   * Adds a URL source for another data file of the zip archive a URL source was added from, named after both. One added
   * for the same file of the same URL before is replaced, keeping its mappings; any other source with the name is kept,
   * and the new one gets a number.
   */
  private void addArchiveFileSource(Resource resource, UrlSource from, Path file, @Nullable ArchiveFile described) {
    String fileName = file.getFileName().toString();
    String baseName = from.getName() + "-" + FilenameUtils.getBaseName(fileName);
    String name = baseName;
    for (int i = 2; resource.getSource(name) != null && !isSameArchiveFile(resource.getSource(name), from, fileName);
         i++) {
      name = baseName + "-" + i;
    }

    UrlSource src = new UrlSource();
    src.setName(name);
    src.setUrl(from.getUrl());
    src.setArchiveFile(fileName);
    src.setLastModified(new Date());
    try {
      resource.addSource(src, true);
      processFile(resource, file, src, described);
      LOG.info("Added source {} for the file {} of the archive at {}", name, file.getFileName(), from.getUrl());
    } catch (AlreadyExistingException e) {
      LOG.error("Can't add source {} for the file {} of the archive", name, file.getFileName(), e);
    } catch (Exception e) {
      // kept, so it can be fixed and analysed again
      LOG.error("Failed to analyse source {} for the file {} of the archive", name, file.getFileName(), e);
      src.setReadable(false);
    }
  }

  private static boolean isSameArchiveFile(Source source, UrlSource from, String fileName) {
    return source instanceof UrlSource urlSource
      && from.getUrl().equals(urlSource.getUrl())
      && fileName.equals(urlSource.getArchiveFile());
  }

  /**
   * Analyses the file downloaded for a URL source where it was downloaded: it's only read for the analysis, as the
   * source is read from the URL when it's previewed, mapped or published.
   */
  private void processFile(Resource resource, Path targetFile, UrlSource src, @Nullable ArchiveFile described)
      throws IOException {
    LOG.info("Processing: {}", targetFile.getFileName());
    File file = targetFile.toFile();
    if (described != null) {
      // as the archive's descriptor says it's read
      copyArchiveFileProperties(described, src);
    } else {
      // how it's read is found by the dwca reader
      Archive arch = DwcFiles.fromLocation(targetFile);
      copyArchiveFileProperties(arch.getCore(), src);
    }

    LOG.info("Start analyzing source file {}", file);
    // what was found before doesn't hold for the file as it's downloaded now
    deleteLog(resource.getShortname(), src.getName());
    src.setProblems(null);
    TextFileChecker.Result result = checkTextFile(file, src.getEncoding(), src.getFieldsTerminatedBy(),
                                                  src.getFieldQuoteChar(), src.getIgnoreHeaderLines());
    src.setFileSize(file.length());
    src.setColumns(result.getColumns());
    src.setRows(result.getRows());
    src.setReadable(true);
    src.setProblems(result.getSummary());

    SourceLog log = newLog(src, result, src.getFieldsTerminatedBy(), src.getFieldQuoteChar());
    try {
      writeLog(src, log);
    } catch (IOException e) {
      LOG.warn("Can't write the log of source {}", src.getName(), e);
    }
    deleteOldCopy(resource, src);
  }

  /**
   * Deletes the copy of a URL source's downloaded file that earlier IPT versions kept in the resource's sources. It's
   * looked up by name there, since the path kept is from wherever the data directory was then. Not deleted if another
   * source's file has the same name, as one could have overwritten the other.
   */
  private void deleteOldCopy(Resource resource, UrlSource src) {
    File kept = src.getFile();
    if (kept == null) {
      return;
    }
    src.setFile(null);
    File copy = dataDir.sourceFile(resource, kept.getName());
    if (copy == null) {
      return;
    }
    boolean usedByAnother = resource.getSources().stream()
      .anyMatch(other -> other instanceof FileSource fs && copy.equals(fs.getFile()));
    if (!usedByAnother) {
      LOG.info("Deleting the copy {} of the URL source {} of the resource {}, not used anymore", copy, src.getName(),
               resource.getShortname());
      FileUtils.deleteQuietly(copy);
    }
  }

  private void processFailedDownload(UUID key, Resource resource, String sourceName, String errorMessage) {
    LOG.error("Error processing source {} with key {} for resource {}: {}",
        sourceName, key, resource.getShortname(), errorMessage);
    FileUtils.deleteQuietly(dataDir.tmpFile(key.toString()));
    Source source = resource.getSource(sourceName);
    if (source != null) {
      source.setProcessing(false);
      source.setReadable(false);
      // what was found in an earlier download doesn't hold anymore
      if (source instanceof UrlSource us) {
        us.setProblems(null);
        deleteLog(resource.getShortname(), sourceName);
      }
    }
    notifyListeners(resource);
  }

  @Override
  public String analyze(Source source) {
    if (source instanceof SqlSource) {
      return analyze((SqlSource) source);
    } else if (source instanceof UrlSource) {
      return analyzeAsync((UrlSource) source);
    } else {
      return analyze((FileSource) source);
    }
  }

  private String analyzeAsync(UrlSource src) {
    // skip already in process
    if (src.isProcessing()) {
      LOG.info("URL source {} is already processing", src.getName());
      return null;
    }

    src.setProcessing(true);

    // download data from the URL and analyze it
    downloadDataFromUrlAsync(src.getResource(), src.getUrl(), src.getName(), false);
    return null;
  }

  private String analyze(SqlSource ss) {
    String problem = null;
    Connection con = null;
    Statement stmt = null;
    ResultSet rs = null;
    try {
      con = getDbConnection(ss);
      // test sql
      if (StringUtils.trimToNull(ss.getSql()) != null) {
        stmt = con.createStatement(ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY);
        if ((ss.getJdbcDriver() != null) && !ss.getJdbcDriver().contains("odbc")) {
            stmt.setFetchSize(FETCH_SIZE);
        }
        LOG.debug("Executing SQL {}", ss.getSqlLimited(FETCH_SIZE));
        rs = stmt.executeQuery(ss.getSqlLimited(FETCH_SIZE));
        // get number of columns
        ResultSetMetaData meta = rs.getMetaData();
        ss.setColumns(meta.getColumnCount());
        ss.setReadable(true);
      }
    } catch (SQLException e) {
      LOG.warn("Can't read SQL source {}", ss, e);
      problem = e.getMessage();
      ss.setReadable(false);
    } finally {
      // close result set, statement, and connection in that order
      if (rs != null) {
        try {
          rs.close();
        } catch (SQLException e) {
          LOG.error("ResultSet could not be closed: {}", e.getMessage(), e);
        }
      }
      if (stmt != null) {
        try {
          stmt.close();
        } catch (SQLException e) {
          LOG.error("Statement could not be closed: {}", e.getMessage(), e);
        }
      }
      if (con != null) {
        try {
          con.close();
        } catch (SQLException e) {
          LOG.error("Connection could not be closed: {}", e.getMessage(), e);
        }
      }
    }
    return problem;
  }

  private String analyze(FileSource src) {
    // what was found before doesn't hold for the file as it's read now
    deleteLog(src.getResource().getShortname(), src.getName());
    if (src instanceof TextFileSource textSource) {
      return analyze(textSource);
    }

    ExcelFileSource excelSource = (ExcelFileSource) src;
    excelSource.setProblems(null);
    List<SourceLog.Problem> problems;
    try {
      problems = excelSource.analyze();
    } catch (IOException e) {
      return e.getMessage();
    }
    excelSource.setProblems(problems.stream()
      .map(p -> new SourceFileProblem(p.getType(), p.getLines(), p.getFirstLine()))
      .collect(Collectors.toList()));

    SourceLog log = newLog(src, src.getRows());
    log.getProblems().addAll(problems);
    try {
      writeLog(src, log);
    } catch (IOException e) {
      LOG.warn("Can't write the log of source {}", src.getName(), e);
      return e.getMessage();
    }
    return null;
  }

  private String analyze(TextFileSource src) {
    src.setProblems(null);
    TextFileChecker.Result result;
    try {
      result = checkTextFile(src.getFile(), src.getEncoding(), src.getFieldsTerminatedBy(), src.getFieldQuoteChar(),
                             src.getIgnoreHeaderLines());
    } catch (IOException e) {
      LOG.warn("Can't read source file {}", src.getName(), e);
      return e.getMessage();
    }
    src.setFileSize(src.getFile().length());
    src.setColumns(result.getColumns());
    src.setRows(result.getRows());
    src.setReadable(true);
    src.setProblems(result.getSummary());

    SourceLog log = newLog(src, result, src.getFieldsTerminatedBy(), src.getFieldQuoteChar());
    log.setLinesWithEmbeddedBreaksRemoved(src.getLinesWithEmbeddedBreaksRemoved());
    try {
      writeLog(src, log);
    } catch (IOException e) {
      LOG.warn("Can't write the log of source {}", src.getName(), e);
      return e.getMessage();
    }
    return null;
  }

  /**
   * Reads a delimited text file once to count its rows and columns and check it for problems (see
   * {@link TextFileChecker}).
   */
  private static TextFileChecker.Result checkTextFile(File file, String encoding, String delimiter, Character quote,
                                                      int headerLines) throws IOException {
    Charset charset;
    try {
      charset = StringUtils.isNotBlank(encoding) ? Charset.forName(encoding) : StandardCharsets.UTF_8;
    } catch (IllegalArgumentException e) {
      throw new UnsupportedEncodingException(encoding);
    }
    return new TextFileChecker(delimiter, quote, headerLines).check(file, charset);
  }

  /**
   * @return the log of a text file's analysis, with how it was read and the problems found
   */
  private static SourceLog newLog(Source src, TextFileChecker.Result result, String delimiter, Character quote) {
    SourceLog log = newLog(src, result.getRows());
    String d = StringUtils.defaultString(delimiter);
    log.setEncoding(src.getEncoding());
    log.setDelimiter(d.length() == 1 ? describeDelimiter(d.charAt(0)) : "'" + d + "'");
    log.setQuote(quote == null ? null : quote.toString());
    log.getProblems().addAll(result.getProblems());
    return log;
  }

  private static SourceLog newLog(Source src, int rows) {
    SourceLog log = new SourceLog();
    log.setSource(src.getName());
    log.setAnalysed(new Date());
    log.setRows(rows);
    log.setColumns(src.getColumns());
    return log;
  }

  /**
   * Writes the source's log as JSON, for the source log page and its download (see {@link #logText}). The text log of
   * an earlier analysis is deleted.
   */
  private void writeLog(Source src, SourceLog log) throws IOException {
    String resourceName = src.getResource().getShortname();
    deleteLog(resourceName, src.getName());
    SOURCE_LOG_MAPPER.writeValue(dataDir.sourceLogJsonFile(resourceName, src.getName()), log);
  }

  /**
   * Deletes the source's log, and its text log if it was analysed before the log was kept as JSON only.
   */
  private void deleteLog(String resourceName, String sourceName) {
    FileUtils.deleteQuietly(dataDir.sourceLogJsonFile(resourceName, sourceName));
    FileUtils.deleteQuietly(dataDir.sourceLogFile(resourceName, sourceName));
  }

  static void writeLogText(Source src, SourceLog log, Writer writer) throws IOException {
    writer.write("Log for source " + src.getName() + " of resource " + src.getResource().getShortname() + "\n");
    if (log.getEncoding() != null) {
      writer.write("Read as " + log.getEncoding() + ", with columns separated by " + log.getDelimiter()
                   + (log.getQuote() == null ? " and values not quoted" : " and values quoted with " + log.getQuote())
                   + "\n");
    }
    writer.write(log.getRows() + " rows, " + log.getColumns() + " columns\n");

    if (log.getLinesWithEmbeddedBreaksRemoved() > 0) {
      writer.write("\nFixed when the file was uploaded: " + log.getLinesWithEmbeddedBreaksRemoved()
                   + " line break(s) inside quoted values were removed\n");
    }

    if (log.getProblems().isEmpty()) {
      writer.write("\nNo problems found\n");
    }
    // an Excel sheet has rows rather than lines
    boolean excel = src instanceof ExcelFileSource;
    for (SourceLog.Problem problem : log.getProblems()) {
      writer.write("\n" + describeProblem(problem.getType(), log, excel) + ": " + problem.getLines()
                   + (excel ? " row(s)\n" : " line(s)\n"));
      for (SourceLog.Example example : problem.getExamples()) {
        writer.write("  " + describeExample(example, log, excel ? "Row " : "Line ") + "\n");
      }
      if (problem.getLines() > problem.getExamples().size()) {
        writer.write("  ... and " + (problem.getLines() - problem.getExamples().size()) + " more\n");
      }
    }
  }

  private static String describeProblem(SourceFileProblem.Type type, SourceLog log, boolean excel) {
    switch (type) {
      case INVALID_CHARACTERS:
        return "Characters that aren't valid " + log.getEncoding() + ", shown as \uFFFD";
      case COLUMN_COUNT:
        return "Rows with a different number of columns than the first line";
      case UNREADABLE_QUOTES:
        return "Quoted values that can't be read";
      case DAMAGED_VALUES:
        return "Values that look damaged by an encoding problem (such as \u00C3\u00B8 for \u00F8, or ? or \uFFFD for "
               + "a letter)";
      case CELLS_BEYOND_COLUMNS:
        return "Values to the right of the first row's last column, which aren't read";
      case EMPTY_LINES:
        return excel ? "Empty rows, which are skipped" : "Empty lines, which are skipped";
      default:
        return type.name();
    }
  }

  /**
   * @return the example as a line of the text log, e.g. "Line 12, column locality: Ã¸stfold"
   */
  static String describeExample(SourceLog.Example example, SourceLog log) {
    return describeExample(example, log, "Line ");
  }

  /**
   * @param prefix what the example's line is called, e.g. "Row " in an Excel sheet
   */
  private static String describeExample(SourceLog.Example example, SourceLog log, String prefix) {
    StringBuilder sb = new StringBuilder(prefix).append(example.getLine());
    if (example.getLineColumns() != null) {
      return sb.append(": ").append(example.getLineColumns()).append(" columns, the first line has ")
        .append(log.getColumns()).toString();
    }
    if (example.getColumnNumber() != null) {
      sb.append(", column ")
        .append(example.getColumn() != null ? example.getColumn() : "#" + example.getColumnNumber()).append(": ");
      if (example.getReason() == SourceLog.Reason.QUOTE_NOT_CLOSED) {
        sb.append("the quoted value isn't closed on the line: ");
      } else if (example.getReason() == SourceLog.Reason.TEXT_AFTER_QUOTE) {
        sb.append("text after the closing quote: ");
      }
      sb.append(example.getValue());
    }
    return sb.toString();
  }

  @Override
  public String logText(Source source, SourceLog log) {
    StringWriter writer = new StringWriter();
    try {
      writeLogText(source, log, writer);
    } catch (IOException e) {
      // a StringWriter doesn't throw
      throw new IllegalStateException(e);
    }
    return writer.toString();
  }

  @Override
  public SourceLog readLog(Source source) {
    File jsonFile = dataDir.sourceLogJsonFile(source.getResource().getShortname(), source.getName());
    if (jsonFile == null || !jsonFile.exists()) {
      return null;
    }
    try {
      return SOURCE_LOG_MAPPER.readValue(jsonFile, SourceLog.class);
    } catch (IOException e) {
      LOG.warn("Can't read the log of source {}", source.getName(), e);
      return null;
    }
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public List<String> columns(Source source) {
    if (source == null) {
      return new ArrayList<>();
    }

    if (source instanceof SqlSource) {
      return columns((SqlSource) source);
    }

    if (source instanceof UrlSource) {
      return ((UrlSource) source).columns();
    }

    return ((FileSource) source).columns();
  }

  private List<String> columns(SqlSource source) {
    List<String> columns = new ArrayList<>();
    Connection con = null;
    Statement stmt = null;
    ResultSet rs = null;
    try {
      con = getDbConnection(source);
      if (con != null) {
        // test sql
        stmt = con.createStatement(ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY);
        if ((source.getJdbcDriver() != null) && !source.getJdbcDriver().contains("odbc")) {
            stmt.setFetchSize(1);
        }
        LOG.debug("Executing SQL {}", source.getSqlLimited(1));
        rs = stmt.executeQuery(source.getSqlLimited(1));
        // get column metadata
        ResultSetMetaData meta = rs.getMetaData();
        int idx = 1;
        int max = meta.getColumnCount();
        while (idx <= max) {
          columns.add(meta.getColumnLabel(idx));
          idx++;
        }
      } else {
        String msg = "Can't read SQL source, the connection couldn't be created with the current parameters";
        columns.add(msg);
        LOG.warn("{} {}", msg, source);
      }
    } catch (SQLException e) {
      LOG.warn("Can't read SQL source {}", source, e);
    } finally {
      // close result set, statement, and connection in that order
      if (rs != null) {
        try {
          rs.close();
        } catch (SQLException e) {
          LOG.error("ResultSet could not be closed: {}", e.getMessage(), e);
        }
      }
      if (stmt != null) {
        try {
          stmt.close();
        } catch (SQLException e) {
          LOG.error("Statement could not be closed: {}", e.getMessage(), e);
        }
      }
      if (con != null) {
        try {
          con.close();
        } catch (SQLException e) {
          LOG.error("Connection could not be closed: {}", e.getMessage(), e);
        }
      }
    }
    return columns;
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public boolean delete(Resource resource, Source source) {
    if (source == null) {
      return false;
    }

    resource.deleteSource(source);
    deleteLog(resource.getShortname(), source.getName());

    if (source instanceof UrlSource us) {
      deleteOldCopy(resource, us);
    }

    if (source instanceof TextFileSource fs) {
      // also delete source data file
      boolean delete = fs.getFile().delete();

      if (!delete) {
        LOG.error("Failed to delete the file {} for the Text file source {} of the resource {}",
            fs.getFile().getAbsolutePath(), source.getName(), resource.getShortname());
      }
    }

    if (source instanceof ExcelFileSource es) {
      // also delete source data file if no further source uses it
      boolean del = true;
      for (Source src : resource.getSources()) {
        if (!src.equals(es) && src.isExcelSource() && ((ExcelFileSource) src).getFile().equals(es.getFile())) {
          // another Excel source using the same file, don't delete
          del = false;
          break;
        }
      }
      if (del) {
        del = es.getFile().delete();

        if (!del) {
          LOG.error("Failed to delete the file {} for the Excel file source {} of the resource {}",
              es.getFile().getAbsolutePath(), source.getName(), resource.getShortname());
        }
      }
    }
    return true;
  }

  Connection getDbConnection(SqlSource source) throws SQLException {
    Connection conn = null;
    // try to connect to db via simple JDBC
    if (source.getJdbcUrl() != null && source.getJdbcDriver() != null) {
      try {
        DriverManager.setLoginTimeout(CONNECTION_TIMEOUT_SECS);
        Class.forName(source.getJdbcDriver());
        if (isDuckDb(source)) {
          validateDuckDbDatabase(source.getDatabase());
          conn = DriverManager.getConnection(source.getJdbcUrl(), duckDbConnectionProperties());
        } else {
          validateHostAndDatabase(source);
          conn = DriverManager.getConnection(source.getJdbcUrl(), source.getUsername(), source.getPassword());
        }
        // Disable Auto Commit to allow use of cursors (in PostgreSQL, but probably others too).
        conn.setAutoCommit(false);

        // If an SQLWarning object is available, log its warning(s). There may be multiple warnings chained.
        SQLWarning warn = conn.getWarnings();
        while (warn != null) {
          LOG.warn("SQLWarning: state={}, message={}, vendor={}", warn.getSQLState(), warn.getMessage(), warn
              .getErrorCode());
          warn = warn.getNextWarning();
        }
      } catch (java.lang.ClassNotFoundException e) {
        closeQuietly(conn);
        String msg =
          String
            .format(
              "Couldn't load JDBC driver to create new external datasource connection with JDBC Class=%s and URL=%s. Error: %s",
              source.getJdbcDriver(), source.getJdbcUrl(), e.getMessage());
        LOG.warn(msg, e);
        throw new SQLException(msg, e);
      } catch (Exception e) {
        // don't leak a connection that was opened before a later step failed
        closeQuietly(conn);
        String msg = String
          .format("Couldn't create new external datasource connection with JDBC Class=%s, URL=%s, user=%s. Error: %s",
            source.getJdbcDriver(), source.getJdbcUrl(), source.getUsername(), e.getMessage());
        LOG.warn(msg, e);
        throw new SQLException(msg);
      }
    }
    return conn;
  }

  /**
   * Connection properties for the embedded DuckDB driver.
   * <p>
   * Unlike the other supported RDBMS, DuckDB runs in-process within the IPT JVM. By default it can read and write
   * local files (e.g. {@code read_csv}, {@code read_parquet}, {@code read_blob}, {@code COPY ... TO}), attach other
   * databases and install or load extensions, which would let any manager who can configure a source read or write
   * any file the IPT process can access. The database is therefore opened read-only, with external access and
   * extension installing/loading disabled, and the configuration locked so the user-supplied SQL cannot re-enable
   * any of it.
   * <p>
   * These are startup settings of the DuckDB instance, which the driver shares between all connections to the same
   * database file. Setting them here (rather than with {@code SET} on an open connection) means every connection
   * opens the instance with the same configuration, so concurrent connections to one file keep working.
   * <p>
   * As a consequence, SQL that needs files outside the database (e.g. a view over {@code read_csv} or Parquet files)
   * or an extension (e.g. spatial) fails: the source has to select from tables stored in the database file itself.
   */
  static Properties duckDbConnectionProperties() {
    Properties props = new Properties();
    props.setProperty("duckdb.read_only", "true");
    props.setProperty("enable_external_access", "false");
    props.setProperty("allow_community_extensions", "false");
    props.setProperty("autoinstall_known_extensions", "false");
    props.setProperty("autoload_known_extensions", "false");
    props.setProperty("lock_configuration", "true");
    return props;
  }

  /**
   * Refuses a DuckDB database that isn't a plain local file path (see {@link SqlSource#isValidDuckDbDatabase}),
   * as it could undo the restrictions in {@link #duckDbConnectionProperties()}.
   * <p>
   * The source form checks this when the source is saved. It is checked again when connecting because sources also
   * come from uploaded resource.xml files and from sources saved before this check existed.
   *
   * @param database the database of the SQL source
   * @throws SQLException if the database isn't a plain local file path
   */
  static void validateDuckDbDatabase(String database) throws SQLException {
    if (!SqlSource.isValidDuckDbDatabase(database)) {
      throw new SQLException(
          "The DuckDB database must be the path of a local database file, without connection options (';' or '?')");
    }
  }

  /**
   * Refuses a host or database that would change how the IPT connects (see {@link SqlSource#hasValidHost()} and
   * {@link SqlSource#hasValidDatabase()}). Checked when connecting for the same reason as the DuckDB database.
   */
  private static void validateHostAndDatabase(SqlSource source) throws SQLException {
    if (!source.hasValidHost()) {
      throw new SQLException("The host must be a server name or address, optionally with a port");
    }
    if (!source.hasValidDatabase()) {
      throw new SQLException("The database must be a name, without connection options (';' or '?')");
    }
  }

  private void closeQuietly(Connection conn) {
    if (conn != null) {
      try {
        conn.close();
      } catch (SQLException e) {
        LOG.debug("Failed to close the connection after an error", e);
      }
    }
  }

  /**
   * @return true if the source is backed by the embedded DuckDB driver, which runs in-process and therefore needs
   * extra filesystem hardening compared to the other (client/server) RDBMS drivers.
   */
  private boolean isDuckDb(SqlSource source) {
    String driver = source.getJdbcDriver();
    return driver != null && driver.toLowerCase().contains("duckdb");
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public ColumnValues inspectColumn(Source source, int column, int maxValues, int maxRows) throws SourceException {
    // only SQL sources are limited: a file is read to the end
    int rowLimit = source instanceof SqlSource && maxRows > 0 ? maxRows : 0;
    // insertion order, so truncating the values keeps the first ones found
    Set<String> values = new LinkedHashSet<>();
    boolean rowLimitReached = false;
    // one row more than the limit, to tell whether the source has more rows
    try (ClosableIterator<Object> iter = iterSourceColumn(source, column, rowLimit > 0 ? rowLimit + 1 : 0)) {
      int rows = 0;
      // get distinct values
      while (iter.hasNext() && (maxValues < 1 || values.size() < maxValues)) {
        if (rowLimit > 0 && rows == rowLimit) {
          rowLimitReached = true;
          break;
        }
        Object obj = iter.next();
        rows++;
        if (obj != null) {
          String val = obj.toString();
          values.add(val);
        }
      }
    } catch (Exception e) {
      LOG.error(e);
      throw new SourceException("Error reading source " + source.getName() + ": " + e.getMessage());
    }
    return new ColumnValues(values, rowLimitReached);
  }

  /**
   * @param limit limit for the recordset passed into the sql. If negative or zero no limit will be used
   */
  private ClosableIterator<Object> iterSourceColumn(Source source, int column, int limit) throws Exception {
    if (source instanceof SqlSource src) {
      if (limit > 0) {
        return new SqlColumnIterator(src, column, limit);
      } else {
        return new SqlColumnIterator(src, column);
      }
    } else {
      return new ColumnIterator((RowIterable) source, column);
    }
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public List<String[]> peek(Source source, int rows) {
    if (source instanceof SqlSource) {
      return peek((SqlSource) source, rows);
    } else {
      // Excel, file and URL sources
      return peek((RowIterable) source, rows);
    }
  }

  private List<String[]> peek(RowIterable source, int rows) {
    List<String[]> preview = new ArrayList<>();
    if (source != null) {
      try (ClosableReportingIterator<String[]> iter = source.rowIterator()){
        while (rows > 0 && iter.hasNext()) {
          rows--;
          preview.add(iter.next());
        }
      } catch (Exception e) {
        LOG.warn("Can't peek into source {}", ((Source) source).getName(), e);
      }
    }

    return preview;
  }

  private List<String[]> peek(SqlSource source, int rows) {
    List<String[]> preview = new ArrayList<>();
    Connection con = null;
    Statement stmt = null;
    ResultSet rs = null;
    try {
      con = getDbConnection(source);
      if (con != null) {
        // test SQL
        stmt = con.createStatement(ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY);
        if ((source.getJdbcDriver() != null) && !source.getJdbcDriver().contains("odbc")) {
            stmt.setFetchSize(rows);
        }
        LOG.debug("Executing SQL {}", source.getSqlLimited(rows + 1));
        rs = stmt.executeQuery(source.getSqlLimited(rows + 1));
        // loop over result
        int columnCount = rs.getMetaData().getColumnCount();
        while (rows > 0 && rs.next()) {
          rows--;
          String[] row = new String[columnCount];
          for (int idx = 0; idx < columnCount; idx++) {
            row[idx] = rs.getString(idx + 1);
          }
          preview.add(row);
        }
      }
    } catch (SQLException e) {
      LOG.warn("Can't read SQL source {}", source, e);
    } finally {
      // close result set, statement, and connection in that order
      if (rs != null) {
        try {
          rs.close();
        } catch (SQLException e) {
          LOG.error("ResultSet could not be closed: {}", e.getMessage(), e);
        }
      }
      if (stmt != null) {
        try {
          stmt.close();
        } catch (SQLException e) {
          LOG.error("Statement could not be closed: {}", e.getMessage(), e);
        }
      }
      if (con != null) {
        try {
          con.close();
        } catch (SQLException e) {
          LOG.error("Connection could not be closed: {}", e.getMessage(), e);
        }
      }
    }
    return preview;
  }

  @Override
  public ClosableReportingIterator<String[]> rowIterator(Source source) throws SourceException {
    if (source == null) {
      return null;
    }

    try {
      if (source instanceof SqlSource) {
        return new SqlRowIterator((SqlSource) source);
      } else {
        // Excel, file and URL sources
        return ((RowIterable) source).rowIterator();
      }
    } catch (Exception e) {
      LOG.error("Exception while reading source {}", source.getName(), e);
      throw new SourceException("Can't build iterator for source " + source.getName() + " :" + e.getMessage());
    }
  }

  @Override
  public void addListener(ResourceUpdateListener listener) {
    listeners.add(listener);
  }

  private void notifyListeners(Resource resource) {
    for (ResourceUpdateListener listener : listeners) {
      listener.onSourceUpdated(resource);
    }
  }
}
