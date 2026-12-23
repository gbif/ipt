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

import org.apache.tika.Tika;
import org.gbif.ipt.config.AppConfig;
import org.gbif.ipt.config.Constants;
import org.gbif.ipt.config.DataDir;
import org.gbif.ipt.config.JdbcSupport;
import org.gbif.ipt.model.ExcelFileSource;
import org.gbif.ipt.model.Source;
import org.gbif.ipt.model.SourceFileProblem;
import org.gbif.ipt.model.SourceWithHeader;
import org.gbif.ipt.model.SqlSource;
import org.gbif.ipt.model.TextFileSource;
import org.gbif.ipt.model.UrlSource;
import org.gbif.ipt.service.AlreadyExistingException;
import org.gbif.ipt.service.ImportException;
import org.gbif.ipt.service.InvalidFilenameException;
import org.gbif.ipt.service.admin.RegistrationManager;
import org.gbif.ipt.service.manage.ResourceManager;
import org.gbif.ipt.service.manage.SourceManager;
import org.gbif.ipt.struts2.RequirePost;
import org.gbif.ipt.struts2.SimpleTextProvider;
import org.gbif.ipt.utils.URLUtils;
import org.gbif.utils.file.CompressionUtil;
import org.gbif.utils.file.CompressionUtil.UnsupportedCompressionType;

import jakarta.activation.MimeTypeParseException;
import jakarta.inject.Inject;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.Serial;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.Set;

import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.struts2.action.UploadedFilesAware;
import org.apache.struts2.dispatcher.multipart.UploadedFile;
import org.apache.struts2.interceptor.parameter.StrutsParameter;
import org.apache.struts2.ServletActionContext;

import lombok.Getter;

public class SourceAction extends ManagerBaseAction implements UploadedFilesAware {

  @Serial
  private static final long serialVersionUID = 3324051864626106131L;

  private static final Logger LOG = LogManager.getLogger(SourceAction.class);

  /**
   * The source.*, fileSource.* and sqlSource.* parameters the source form submits. The source is the resource's live
   * source, so any other parameter, e.g. source.readable, source.columns or sqlSource.password, is refused.
   */
  private static final Set<String> SOURCE_PARAMETERS = Set.of(
      "source.name",
      "source.encoding",
      "source.ignoreHeaderLines",
      "source.fieldsTerminatedByEscaped",
      "source.fieldsEnclosedByEscaped",
      "source.multiValueFieldsDelimitedBy",
      "source.sheetIdx",
      "fileSource.fieldsTerminatedByEscaped",
      "fileSource.fieldsEnclosedByEscaped",
      "sqlSource.host",
      "sqlSource.database",
      "sqlSource.username",
      "sqlSource.sql");

  // a GET request (the source page and its preview) only selects the source
  private static final Set<String> GET_PARAMETERS = Set.of(Constants.REQ_PARAM_RESOURCE, "id");

  private static final Tika TIKA = new Tika();

  private SourceManager sourceManager;
  private JdbcSupport jdbcSupport;
  private DataDir dataDir;
  // config
  private Source source;
  @Getter
  private String rdbms;
  @Getter
  private String problem;
  @Getter
  private String sqlSourcePassword;
  // to store password internally
  private String sqlSourcePasswordCache;
  // URL
  private String url;
  private String sourceName;
  // whether to add a source for each data file when the URL is a zip archive
  private boolean eachArchiveFile = false;
  // file upload
  private List<UploadedFile> uploadedFiles = new ArrayList<>();
  private boolean analyze = false;
  // how a text file source was read before the form changed it, see #readingSettings
  private List<Object> originalReadingSettings;
  // the column names of a mapped SQL source before the form changed its query, see #alertMovedColumns
  private List<String> originalSqlColumns = List.of();
  // preview
  @Getter
  private List<String> columns;
  @Getter
  private List<String[]> peek;
  private int peekRows = 10;
  private int analyzeRows = 1000;

  private String sourceType;

  @Inject
  public SourceAction(
      SimpleTextProvider textProvider,
      AppConfig cfg,
      RegistrationManager registrationManager,
      ResourceManager resourceManager,
      SourceManager sourceManager,
      JdbcSupport jdbcSupport,
      DataDir dataDir) {
    super(textProvider, cfg, registrationManager, resourceManager);
    this.sourceManager = sourceManager;
    this.jdbcSupport = jdbcSupport;
    this.dataDir = dataDir;
  }

  @RequirePost
  public String add() throws IOException {
    if (UiSourceType.SOURCE_URL.value.equals(sourceType)) {
      return addUrlSource();
    } else if (UiSourceType.SOURCE_FILE.value.equals(sourceType)) {
      return addFileSource();
    } else if (UiSourceType.SOURCE_SQL.value.equals(sourceType)) {
      return addSqlSource();
    } else {
      addActionError(getText("manage.source.type.nullOrUnknown"));
      return ERROR;
    }
  }

  private String addUrlSource() {
    if (StringUtils.isEmpty(url)) {
      addActionError(getText("manage.source.url.empty"));
      return ERROR;
    }

    if (StringUtils.isEmpty(sourceName)) {
      addActionError(getText("manage.source.name.empty"));
      return ERROR;
    }

    if (!URLUtils.isHttpUrl(url)) {
      addActionError(getAlertText("manage.source.url.invalid", url));
      return ERROR;
    }

    // prepare a new, empty URL source
    source = new UrlSource();
    source.setResource(resource);
    URI urlWrapped = URI.create(url);

    // check URL is fine otherwise throw an exception
    try {
      HttpURLConnection connection = (HttpURLConnection) urlWrapped.toURL().openConnection();
      int responseCode = connection.getResponseCode();

      // check not found
      if (responseCode == 404) {
        LOG.error("Can't read URL {} : Not Found", url);
        addActionError(getAlertText("manage.source.url.notFound", url));
        return ERROR;
      }

      // check a text file (or no extension)
      String extension = FilenameUtils.getExtension(url);
      boolean extensionNotAllowed = (!extension.isEmpty()
          && !Strings.CS.equalsAny(extension, "txt", "tsv", "csv", "zip"));

      if (extensionNotAllowed) {
        LOG.debug("No extension in the URL, checking content type.");
        String contentType = URLUtils.getUrlContentType(url);
        LOG.debug("Content type confirmed: {}", contentType);

        // check a mime type
        if (!URLUtils.VALID_CONTENT_TYPES.contains(contentType)) {
          LOG.info("Not allowed content type: {}", contentType);
          addActionError(getAlertText("manage.source.url.invalidExtension", url, extension));
          return ERROR;
        }
      }
    } catch (IOException | MimeTypeParseException e) {
      LOG.info("Failed to create a URL source from {}: {}", url, e.getMessage());
      addActionError(getAlertText("manage.source.url.invalid", url));
      return ERROR;
    }

    addUrl(urlWrapped);

    return SUCCESS;
  }

  private String addFileSource() {
    if (uploadedFiles == null || uploadedFiles.isEmpty()) {
      addErrorHeader("manage.source.upload.unexpectedException");
      addActionError(getText("manage.source.upload.unexpectedException"));
      return ERROR;
    }

    List<String> createdSourceNames = new ArrayList<>();

    for (UploadedFile upload : uploadedFiles) {
      if (upload == null || upload.getContent() == null) {
        continue; // ignore empty slots, but don’t fail whole request
      }

      File content = (File) upload.getContent();
      String contentType = StringUtils.defaultString(upload.getContentType()).toLowerCase();
      String originalName = StringUtils.trimToNull(upload.getOriginalName());

      // before the compression check: office documents are zip containers too
      if (isUnsupportedFormat(content, originalName)) {
        addErrorHeader("manage.source.unsupportedFormat");
        addActionError(getText("manage.source.unsupportedFormat"));
        return ERROR;
      }

      // uploaded a new file. Is it compressed?
      // application/zip, application/x-gzip
      if (isCompressed(content, contentType, originalName)) {
        try {
          File tmpDir = dataDir.tmpDir();
          // override auto-generated name
          String unzippedFileName = originalName != null && originalName.contains(".")
              ? originalName.substring(0, originalName.lastIndexOf("."))
              : null;

          List<File> files = CompressionUtil.decompressFile(tmpDir, content, unzippedFileName);
          addActionMessage(getAlertText("manage.source.compressed.files", String.valueOf(files.size())));

          // import each file from the archive
          for (File f : files) {
            if (isXmlFile(f)) {
              LOG.debug("Skipping XML file {}", f.getName());
              continue;
            }

            String created = addDataFileAndReturnSourceName(f, f.getName());
            if (created != null) {
              createdSourceNames.add(created);
            }
          }
        } catch (IOException e) {
          LOG.error(e);
          addErrorHeader("manage.source.filesystem.error");
          addActionError(getAlertText("manage.source.filesystem.error", e.getMessage()));
          return ERROR;
        } catch (UnsupportedCompressionType e) {
          LOG.error(e);
          addErrorHeader("manage.source.unsupported.compression.format");
          addActionError(getText("manage.source.unsupported.compression.format"));
          return ERROR;
        } catch (InvalidFilenameException e) {
          LOG.error(e);
          addErrorHeader("manage.source.invalidFileName.archive");
          addActionError(getText("manage.source.invalidFileName.archive"));
          return ERROR;
        } catch (Exception e) {
          LOG.error("Unexpected exception while uploading {}", originalName, e);
          addErrorHeader("manage.source.upload.unexpectedException");
          addActionError(getText("manage.source.upload.unexpectedException"));
          return ERROR;
        }
      } else {
        try {
          // treat as is - hopefully a simple text or Excel file
          String created = addDataFileAndReturnSourceName(content, originalName);
          if (created != null) {
            createdSourceNames.add(created);
          }
        } catch (InvalidFilenameException e) {
          LOG.error(e);
          addErrorHeader("manage.source.invalidFileName");
          addActionError(getText("manage.source.invalidFileName"));
          return ERROR;
        } catch (Exception e) {
          LOG.error("Unexpected exception while uploading {}", originalName, e);
          addErrorHeader("manage.source.upload.unexpectedException");
          addActionError(getText("manage.source.upload.unexpectedException"));
          return ERROR;
        }
      }
    }

    if (createdSourceNames.isEmpty()) {
      // a file that couldn't be added has already said why
      if (!hasActionErrors()) {
        addErrorHeader("manage.source.upload.unexpectedException");
        addActionError(getText("manage.source.upload.unexpectedException"));
      }
      return ERROR;
    }

    if (createdSourceNames.size() == 1) {
      addActionMessage(getAlertText("manage.overview.source.created", createdSourceNames.get(0)));
    } else {
      addActionMessage(getAlertText("manage.overview.sources.created", String.join(", ", createdSourceNames)));
    }

    return SUCCESS;
  }

  private boolean isCompressed(File content, String contentType, String originalName) {
    // Office Open XML formats (.xlsx, .xlsm, .docx, etc.) are zip containers,
    // and Tika can misidentify minimally structured ones (e.g., produced by
    // lightweight writer libraries lacking a theme part) as plain zip/gzip.
    // Trust the extension for known spreadsheet formats before falling back
    // to content sniffing.
    if (originalName != null) {
      String lower = originalName.toLowerCase();
      if (lower.endsWith(".xlsx") || lower.endsWith(".xlsm") || lower.endsWith(".xls")) {
        return false;
      }
    }

    boolean compressed;
    try {
      String realType = TIKA.detect(content);
      compressed = realType.contains("zip") || realType.contains("gzip") || realType.contains("tar");
    } catch (IOException e) {
      LOG.error("Failed to detect content type of file {}, inferring it from an extension.", content.getName(), e);
      compressed = looksCompressed(contentType, originalName);
    }
    return compressed;
  }

  private boolean looksCompressed(String contentType, String originalName) {
    if (Strings.CS.endsWithAny(contentType, "zip", "gzip", "compressed", "x-tar", "x-7z-compressed")) {
      return true;
    }
    if (originalName != null) {
      String lower = originalName.toLowerCase();
      return lower.endsWith(".zip") || lower.endsWith(".gz") || lower.endsWith(".tgz")
          || lower.endsWith(".tar") || lower.endsWith(".tar.gz") || lower.endsWith(".7z")
          || lower.endsWith(".rar");
    }
    return false;
  }

  /**
   * Whether an uploaded file is in a format that can never be read as a source: XML, HTML, JSON, PDF, images, audio,
   * video, and office documents other than Excel. Anything else, including files that aren't recognised, is tried as
   * delimited text, so an unusual CSV is never refused.
   */
  static boolean isUnsupportedFormat(File content, String originalName) {
    if (Strings.CI.equalsAny(FilenameUtils.getExtension(originalName), "xls", "xlsx")) {
      return false;
    }

    String mediaType;
    // the uploaded temp file has its own name, so the original one is passed for detection
    try (InputStream in = new BufferedInputStream(Files.newInputStream(content.toPath()))) {
      mediaType = TIKA.detect(in, originalName);
    } catch (IOException e) {
      LOG.warn("Failed to detect the format of uploaded file {}, trying it as a source", originalName, e);
      return false;
    }
    boolean unsupported = isUnsupportedMediaType(mediaType);
    if (unsupported) {
      LOG.info("Refused uploaded file {} of type {}", originalName, mediaType);
    }
    return unsupported;
  }

  static boolean isUnsupportedMediaType(String mediaType) {
    if (mediaType == null) {
      return false;
    }
    String type = mediaType.toLowerCase();
    return type.startsWith("image/")
        || type.startsWith("audio/")
        || type.startsWith("video/")
        || type.equals("application/xml")
        || type.equals("text/xml")
        || type.endsWith("+xml")
        || type.equals("text/html")
        || type.equals("application/json")
        || type.endsWith("+json")
        || type.equals("application/pdf")
        || type.equals("application/rtf")
        || type.equals("application/msword")
        || type.equals("application/vnd.ms-powerpoint")
        || type.startsWith("application/vnd.openxmlformats-officedocument.wordprocessingml")
        || type.startsWith("application/vnd.openxmlformats-officedocument.presentationml")
        || type.startsWith("application/vnd.oasis.opendocument.")
        || type.startsWith("application/vnd.apple.");
  }

  private boolean isXmlFile(File f) {
    return f.getName().toLowerCase().endsWith(".xml");
  }

  private String addDataFileAndReturnSourceName(File f, String filename) throws InvalidFilenameException {
    Source existingSource = resource.getSource(filename);
    boolean replaced = existingSource != null;
    // read before the new file overwrites the old one
    List<String> originalColumns = replaced && resource.hasMappedSource(existingSource) && hasHeaderRow(existingSource)
      ? sourceManager.columns(existingSource)
      : List.of();

    try {
      source = sourceManager.add(resource, f, filename);

      resource.setSourcesModified(new Date());
      saveResource();

      id = source.getName();

      if (replaced) {
        addActionMessage(getAlertText("manage.source.replaced.existing", source.getName()));
        // moved or missing mapped columns say more than a different number of columns
        if (!alertMovedColumns(originalColumns, sourceManager.columns(source))) {
          alertColumnNumberChange(resource.hasMappedSource(existingSource), source.getColumns(),
            existingSource.getColumns());
        }
      } else {
        addActionMessage(getAlertText("manage.source.added.new", source.getName()));
      }
      alertEmbeddedLineBreaksRemoved(source);
      alertProblems(source);

      return source.getName();

    } catch (ImportException e) {
      LOG.error("Cannot add source {}: {}", filename, e.getMessage(), e);
      // the header is shown as plain text (overview.ftl), the alert as HTML
      setErrorHeaderMessage(getText("manage.source.cannot.add", new String[]{filename, e.getMessage()}));
      addActionError(getAlertText("manage.source.cannot.add", filename, e.getMessage()));
      return null;
    }
  }

  private void addErrorHeader(String value) {
    setErrorHeaderMessage(getText(value));
  }

  private void setErrorHeaderMessage(String message) {
    HttpServletResponse response = ServletActionContext.getResponse();
    response.setHeader("X-Error-Message", message);
  }

  private String addSqlSource() {
    if (StringUtils.isEmpty(sourceName)) {
      addActionError(getText("manage.source.name.empty"));
      return ERROR;
    }

    source = new SqlSource();
    source.setResource(resource);
    source.setName(sourceName);
    ((SqlSource) source).setRdbms(jdbcSupport.get("mysql"));

    try {
      resource.addSource(source, true);
    } catch (AlreadyExistingException e) {
      addActionError(getText("manage.source.existing"));
      return ERROR;
    }

    // set sources modified date
    resource.setSourcesModified(new Date());
    // save resource
    saveResource();
    id = source.getName();

    return SUCCESS;
  }

  private void addUrl(URI url) {
    Source existingSource = resource.getSource(sourceName);
    boolean replaced = existingSource != null;

    try {
      source = sourceManager.add(resource, url, sourceName, eachArchiveFile);
      resource.setSourcesModified(new Date());
      saveResource();
      id = source.getName();

      if (replaced) {
        addActionMessage(getAlertText("manage.source.replaced.existing", source.getName()));
        // alert user if the number of columns changed
        alertColumnNumberChange(resource.hasMappedSource(existingSource), source.getColumns(),
            existingSource.getColumns());
      } else {
        addActionMessage(getAlertText("manage.source.added.new", source.getName()));
      }
    } catch (ImportException e) {
      // even though we have problems with this source we'll keep it for manual corrections
      LOG.error("Cannot add URL source {}", url, e);
      addActionError(getAlertText("manage.source.cannot.add", sourceName, e.getMessage()));
    }
  }

  /**
   * Alert the publisher if quoted embedded line breaks were found and stripped out of their file on
   * upload, since those would otherwise silently misalign columns without any visible error.
   * <p>
   * Sets both an action warning (for any classic, non-AJAX form submission) and an
   * {@code X-Warning-Message} response header, mirroring the existing {@code X-Error-Message} header
   * set in {@link #addErrorHeader(String)}. The header exists because the upload widget
   * in overview.ftl talks to this action over a raw XHR and reconstructs its own success banner from
   * sessionStorage after a client-driven reload, so it never sees the action's actionWarnings/messages -
   * reading a response header off the XHR itself is the only reliable way to get this message to it.
   *
   * @param source the just-added/replaced source
   */
  protected void alertEmbeddedLineBreaksRemoved(Source source) {
    if (source instanceof TextFileSource) {
      int removed = ((TextFileSource) source).getLinesWithEmbeddedBreaksRemoved();
      if (removed > 0) {
        String msg = getText("manage.source.lineBreaksRemoved",
          new String[] {source.getName(), String.valueOf(removed)});
        addActionWarning(msg);
        response.setHeader("X-Warning-Message", msg);
      }
    }
  }

  /**
   * Alert the publisher if problems were found in their file when it was analysed after the upload, other than empty
   * lines, which are skipped. Not sent as a response header like {@link #alertEmbeddedLineBreaksRemoved(Source)},
   * since the messages can have characters a header can't (e.g. the replacement character).
   *
   * @param source the just-added/replaced source
   */
  protected void alertProblems(Source source) {
    List<SourceFileProblem> found = problems(source);
    if (found != null) {
      List<SourceFileProblem> problems = found.stream()
        .filter(p -> p.getType() != SourceFileProblem.Type.EMPTY_LINES)
        .collect(Collectors.toList());
      // one problem fits in the warning with how to fix it, more are listed on the source page
      if (problems.size() == 1) {
        addActionWarning(getAlertText("manage.source.problem.found",
          source.getName(), problemMessage(source, problems.get(0), false)));
      } else if (problems.size() > 1) {
        addActionWarning(getAlertText("manage.source.problems.found", source.getName()));
      }
    }
  }

  /**
   * @return the problems found in a text file, Excel or URL source's file when it was last analysed, or null if it's
   *         an SQL source or hasn't been analysed since the IPT started checking for them
   */
  static List<SourceFileProblem> problems(Source source) {
    if (source instanceof TextFileSource textSource) {
      return textSource.getProblems();
    } else if (source instanceof ExcelFileSource excelSource) {
      return excelSource.getProblems();
    } else if (source instanceof UrlSource urlSource) {
      return urlSource.getProblems();
    }
    return null;
  }

  /**
   * @param brief true for the problem alone, false for the problem and how to fix it
   */
  private String problemMessage(Source source, SourceFileProblem problem, boolean brief) {
    String key = brief
      ? "manage.source.problem." + problem.getType().getKey() + ".short"
      : SourceFileProblem.messageKey(problem.getType(), source);
    return getText(key, new String[] {
      String.valueOf(problem.getLines()), String.valueOf(problem.getFirstLine()), source.getEncoding()});
  }

  /**
   * @return the problems found in the source's file when it was last analysed, in short, other than empty lines (see
   *         {@link #getEmptyLinesMessage()}), or null if it's an SQL source or hasn't been analysed
   *         since the IPT started checking for them
   */
  public List<String> getProblemMessages() {
    List<SourceFileProblem> found = problems(source);
    if (found != null) {
      return found.stream()
        .filter(p -> p.getType() != SourceFileProblem.Type.EMPTY_LINES)
        .map(p -> problemMessage(source, p, true))
        .collect(Collectors.toList());
    }
    return null;
  }

  /**
   * @return the empty lines found in the source's file when it was last analysed, or null if none. They're skipped,
   *         so they're shown as a note rather than a problem
   */
  public String getEmptyLinesMessage() {
    List<SourceFileProblem> found = problems(source);
    if (found != null) {
      return found.stream()
        .filter(p -> p.getType() == SourceFileProblem.Type.EMPTY_LINES)
        .map(p -> problemMessage(source, p, false))
        .findFirst().orElse(null);
    }
    return null;
  }

  /**
   * Alert the user if the number of columns changed when the existing source has already been mapped.
   *
   * @param sourceIsMapped true if the source is mapped, false otherwise
   * @param number         current number of columns in source
   * @param originalNumber original number of columns in source
   *
   * @return true if alert was sent, false otherwise
   */
  protected boolean alertColumnNumberChange(boolean sourceIsMapped, int number, int originalNumber) {
    if (sourceIsMapped) {
      if (originalNumber != number) {
        addActionWarning(getAlertText("manage.source.numColumns.changed",
          source.getName(), String.valueOf(originalNumber), String.valueOf(number)));
      return true;
      }
    }
    return false;
  }

  /**
   * Alert the publisher if columns the mappings read are elsewhere, or gone, in the source's new file or query.
   * Mappings store column positions only, so they would read other data without any error. Compared by the column
   * names, so files without a header row (no names) and columns without a name are skipped.
   *
   * @param originalColumns the column names before the file or the query was replaced, empty when the source isn't
   *                        mapped or had no header row
   * @param columns         the column names now
   *
   * @return true if an alert was sent, false otherwise
   */
  protected boolean alertMovedColumns(List<String> originalColumns, List<String> columns) {
    if (originalColumns.isEmpty() || !hasHeaderRow(source)) {
      return false;
    }
    List<String> moved = new ArrayList<>();
    List<String> missing = new ArrayList<>();
    for (Integer index : resource.mappedColumnIndexes(source)) {
      String name = index < originalColumns.size() ? StringUtils.trimToNull(originalColumns.get(index)) : null;
      if (name == null || (index < columns.size() && name.equals(StringUtils.trim(columns.get(index))))) {
        continue;
      }
      int now = indexOfTrimmed(columns, name);
      if (now >= 0) {
        moved.add(getText("manage.source.columns.moved.item",
          new String[] {name, String.valueOf(index + 1), String.valueOf(now + 1)}));
      } else {
        missing.add(getText("manage.source.columns.missing.item", new String[] {name, String.valueOf(index + 1)}));
      }
    }
    if (!moved.isEmpty()) {
      addActionWarning(getAlertText("manage.source.columns.moved", source.getName(), String.join(", ", moved)));
    }
    if (!missing.isEmpty()) {
      addActionWarning(getAlertText("manage.source.columns.missing", source.getName(), String.join(", ", missing)));
    }
    return !moved.isEmpty() || !missing.isEmpty();
  }

  /**
   * @return true if the source's columns have names: an SQL source, or a file (uploaded or from a URL) whose first line
   *         is a header. Without names the IPT can't tell when columns move (see {@link #alertMovedColumns})
   */
  static boolean hasHeaderRow(Source source) {
    if (source instanceof SourceWithHeader withHeader) {
      return withHeader.getIgnoreHeaderLines() > 0;
    }
    return source instanceof SqlSource;
  }

  private static int indexOfTrimmed(List<String> columns, String name) {
    for (int i = 0; i < columns.size(); i++) {
      if (name.equals(StringUtils.trim(columns.get(i)))) {
        return i;
      }
    }
    return -1;
  }

  @Override
  @RequirePost
  public String delete() {
    if (notFound) {
      return NOT_FOUND;
    }
    if (sourceManager.delete(resource, resource.getSource(id))) {
      addActionMessage(getAlertText("manage.source.deleted", id));
      // set sources modified date
      resource.setSourcesModified(new Date());
      saveResource();
    } else {
      addActionMessage(getAlertText("manage.source.deleted.couldnt", id));
    }
    return SUCCESS;
  }

  @StrutsParameter(depth = 2)
  public TextFileSource getFileSource() {
    if (source instanceof TextFileSource) {
      return (TextFileSource) source;
    }
    return null;
  }

  public Map<String, String> getJdbcOptions() {
    return jdbcSupport.optionMap();
  }

  public boolean getLogExists() {
    return dataDir.sourceLogJsonFile(resource.getShortname(), source.getName()).exists()
           || dataDir.sourceLogFile(resource.getShortname(), source.getName()).exists();
  }

  public int getPreviewSize() {
    return peekRows;
  }

  @StrutsParameter(depth = 2)
  public SqlSource getSqlSource() {
    if (source instanceof SqlSource) {
      return (SqlSource) source;
    }
    return null;
  }

  public String peek() {
    if (source == null) {
      return NOT_FOUND;
    }
    // without an id, prepare() created a new, unsaved SQL source, which can't be previewed
    if (id == null) {
      return badRequest("manage.400.source.body", "manage.400.source.hint", resource.getShortname());
    }
    peek = sourceManager.peek(source, peekRows);
    columns = sourceManager.columns(source);
    return SUCCESS;
  }

  @Override
  public void prepare() {
    super.prepare();
    session.remove(Constants.SESSION_FILE_NUMBER_COLUMNS);
    // no resource: RequireManagerInterceptor already returned a 400 or a 404, so this only happens when the action
    // runs without it, e.g. in tests. The action methods then return a 404 (notFound)
    if (resource == null) {
      return;
    }
    if (id != null) {
      source = resource.getSource(id);
      if (source == null) {
        // no action error here: the workflow interceptor would return the input form (without a source) for it
        LOG.error("No source with id {} found!", id);
        notFound("manage.404.source.title", "manage.404.source.body", resource.getShortname(), id);
      } else {
        // store the original number of columns, in case they change, the user should be warned to update its mappings
        session.put(Constants.SESSION_FILE_NUMBER_COLUMNS, source.getColumns());
        originalReadingSettings = readingSettings(source);
        // the query is run once more, only when the form is saved or analysed, and only if mappings read the source
        if (source instanceof SqlSource && isHttpPost()
            && (req.getParameter("save") != null || req.getParameter("analyze") != null)
            && resource.hasMappedSource(source)) {
          List<String> named = sourceManager.columns(source);
          // a failed connection gives an error message instead of the columns
          if (named.size() == source.getColumns()) {
            originalSqlColumns = named;
          }
        }
      }

      // we don't display password after saving, store password internally
      if (source instanceof SqlSource sqlSrc) {
        String pw = sqlSrc.getPassword();
        if (StringUtils.isNotEmpty(pw)) {
          sqlSourcePasswordCache = pw;
        }
      }
    } else if (uploadedFiles == null || uploadedFiles.isEmpty()) {
      // prepare a new, empty sql source
      source = new SqlSource();
      source.setResource(resource);
      ((SqlSource) source).setRdbms(jdbcSupport.get("mysql"));
    } else {
      // prepare a new, empty file source
      source = new TextFileSource();
      source.setResource(resource);
    }
  }

  @Override
  public String save() throws IOException {
    if (source != null) {
      source.setLastModified(new Date());
    }

    // treat jdbc special
    if (source != null && rdbms != null) {
      ((SqlSource) source).setRdbms(jdbcSupport.get(rdbms));
    }

    String result = INPUT;
    if (id != null && source != null) {
      boolean readingSettingsChanged = readingSettingsChanged();
      if (this.analyze || !source.isReadable() || readingSettingsChanged) {
        problem = sourceManager.analyze(source);
        result = "analyze";
        if (problem == null) {
          if (source instanceof UrlSource) {
            addActionMessage(getText("manage.source.analyze.inProcess"));
          } else if (source instanceof SqlSource) {
            // only the statement is tried, so there's no source log
            addActionMessage(getAlertText("manage.source.analyzed.sql",
              String.valueOf(source.getColumns())));
          } else if (readingSettingsChanged && !this.analyze) {
            addActionMessage(getText("manage.source.analyzed.settingsChanged"));
          } else {
            addActionMessage(getText("manage.source.analyzed"));
          }
        } else {
          addActionError(getAlertText("manage.source.analyzed.problem", problem));
        }
      } else {
        result = SUCCESS;
      }
    }
    resource.setSourcesModified(new Date());
    // save resource
    saveResource();

    return result;
  }

  /**
   * @return the settings that decide how a text file or Excel source is read into rows and columns, or null for other
   *         sources. Empty values are null, as the form sends no quote as an empty value
   */
  static List<Object> readingSettings(Source source) {
    if (source instanceof TextFileSource textSource) {
      return Arrays.asList(StringUtils.defaultIfEmpty(textSource.getEncoding(), null),
                           textSource.getIgnoreHeaderLines(),
                           StringUtils.defaultIfEmpty(textSource.getFieldsTerminatedBy(), null),
                           StringUtils.defaultIfEmpty(textSource.getFieldsEnclosedBy(), null));
    } else if (source instanceof ExcelFileSource excelSource) {
      return Arrays.asList(excelSource.getSheetIdx(), excelSource.getIgnoreHeaderLines());
    }
    return null;
  }

  /**
   * @return true if the form changed how a text file or Excel source is read, so what was found when it was last
   *         analysed no longer holds
   */
  protected boolean readingSettingsChanged() {
    return originalReadingSettings != null && !originalReadingSettings.equals(readingSettings(source));
  }

  @StrutsParameter
  public void setAnalyze(String analyze) {
    if (StringUtils.trimToNull(analyze) != null) {
      this.analyze = true;
    }
  }

  @StrutsParameter
  public void setUrl(String url) {
    this.url = url;
  }

  @StrutsParameter
  public void setEachArchiveFile(boolean eachArchiveFile) {
    this.eachArchiveFile = eachArchiveFile;
  }

  @StrutsParameter
  public void setSourceName(String sourceName) {
    this.sourceName = sourceName;
  }

  @StrutsParameter
  public void setSourceType(String sourceType) {
    this.sourceType = sourceType;
  }

  @StrutsParameter
  public void setRdbms(String jdbc) {
    this.rdbms = jdbc;
    if (source != null && source instanceof SqlSource) {
      ((SqlSource) source).setRdbms(jdbcSupport.get(rdbms));
    }
  }

  @StrutsParameter
  public void setSqlSourcePassword(String sqlSourcePassword) {
    if (source != null && source instanceof SqlSource) {
      // ignore empty password
      if (StringUtils.isNotBlank(sqlSourcePassword)) {
        ((SqlSource) source).setPassword(sqlSourcePassword);
        // source should be re-analyzed after password update
        this.analyze = true;
      }
    }
  }

  public void setRows(int previewSize) {
    this.peekRows = previewSize > 0 ? previewSize : 10;
  }

  public void setSource(Source source) {
    this.source = source;
  }

  @Override
  public void validateHttpPostOnly() {
    if (source != null) {
      // ALL SOURCES
      // check if title exists already as a source
      if (StringUtils.trimToEmpty(source.getName()).isEmpty()) {
        addFieldError("source.name", getText("validation.required", new String[] {getText("source.name")}));
      } else if (StringUtils.trimToEmpty(source.getName()).length() < 3) {
        addFieldError("source.name", getText("validation.short", new String[] {getText("source.name"), "3"}));
      } else if (id == null && resource.getSources().contains(source)) {
        addFieldError("source.name", getText("manage.source.unique"));
      }
      if (source instanceof SqlSource src) {
        // ignore host and password validation for DuckDB - not applicable
        if (!"duckdb".equalsIgnoreCase(rdbms)) {
          // restore password if it was not sent from the UI
          if (StringUtils.isEmpty(src.getPassword()) && StringUtils.isNotEmpty(sqlSourcePasswordCache)) {
            src.setPassword(sqlSourcePasswordCache);
          }

          // pure ODBC connections need only a DSN, no server
          if (StringUtils.trimToEmpty(src.getHost()).isEmpty() && rdbms != null && !rdbms.equalsIgnoreCase("odbc")) {
            addFieldError("sqlSource.host", getText("validation.required", new String[]{getText("sqlSource.host")}));
          } else if (StringUtils.trimToEmpty(src.getHost()).length() < 2) {
            addFieldError("sqlSource.host", getText("validation.short", new String[]{getText("sqlSource.host"), "2"}));
          } else if (!src.hasValidHost()) {
            addFieldError("sqlSource.host", getText("sqlSource.host.invalid"));
          }
        }

        if (StringUtils.trimToEmpty(src.getDatabase()).isEmpty()) {
          addFieldError("sqlSource.database",
            getText("validation.required", new String[] {getText("sqlSource.database")}));
        } else if (StringUtils.trimToEmpty(src.getDatabase()).length() < 2) {
          addFieldError("sqlSource.database",
            getText("validation.short", new String[] {getText("sqlSource.database"), "2"}));
        } else if ("duckdb".equalsIgnoreCase(rdbms) && !SqlSource.isValidDuckDbDatabase(src.getDatabase())) {
          addFieldError("sqlSource.database", getText("manage.source.duckdb.database.invalid"));
        } else if (!"duckdb".equalsIgnoreCase(rdbms) && !src.hasValidDatabase()) {
          addFieldError("sqlSource.database", getText("sqlSource.database.invalid"));
        }
      }

      // alert user if the number of columns changed
      Integer originalNumberColumns = (Integer) session.get(Constants.SESSION_FILE_NUMBER_COLUMNS);
      if (originalNumberColumns != null) {
        List<String> currentColumns = sourceManager.columns(source);
        // moved or missing mapped columns say more than a different number of columns
        if (!alertMovedColumns(originalSqlColumns, currentColumns)) {
          alertColumnNumberChange(resource.hasMappedSource(source), currentColumns.size(), originalNumberColumns);
        }
      }
    }
  }

  @Override
  public void withUploadedFiles(List<UploadedFile> uploadedFiles) {
    this.uploadedFiles = uploadedFiles;
  }

  @StrutsParameter(depth = 2)
  public Source getSource() {
    return source;
  }

  /**
   * The source form only sets the fields in {@link #SOURCE_PARAMETERS}, and only with a POST request. A GET request
   * only accepts {@link #GET_PARAMETERS}: rdbms and sqlSourcePassword also change the live source.
   */
  @Override
  public boolean acceptableParameterName(String parameterName) {
    if (!isHttpPost()) {
      return GET_PARAMETERS.contains(parameterName);
    }
    if (!super.acceptableParameterName(parameterName)) {
      return false;
    }
    for (String property : List.of("source", "fileSource", "sqlSource")) {
      if (isPropertyOf(parameterName, property)) {
        return SOURCE_PARAMETERS.contains(parameterName);
      }
    }
    return true;
  }

  enum UiSourceType {
    SOURCE_FILE("source-file"),
    SOURCE_URL("source-url"),
    SOURCE_SQL("source-sql");

    final String value;

    UiSourceType(String value) {
      this.value = value;
    }
  }
}
