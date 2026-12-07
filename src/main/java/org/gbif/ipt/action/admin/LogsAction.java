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
package org.gbif.ipt.action.admin;

import org.gbif.ipt.action.BaseAction;
import org.gbif.ipt.config.AppConfig;
import org.gbif.ipt.config.DataDir;
import org.gbif.ipt.service.admin.RegistrationManager;
import org.gbif.ipt.struts2.SimpleTextProvider;

import jakarta.inject.Inject;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.io.Serial;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.commons.io.FileUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.struts2.interceptor.parameter.StrutsParameter;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * The Action responsible for showing IPT logs to the admin: the page with the log files, the end of the admin log
 * (warnings and errors) for the page to show, and the log files to download.
 */
public class LogsAction extends BaseAction {

  @Serial
  private static final long serialVersionUID = -5038153790552063249L;

  private static final Logger LOG = LogManager.getLogger(LogsAction.class);

  /**
   * The log files the IPT writes (LoggingConfiguration): admin.log and debug.log, and the older ones they roll into,
   * admin.log.1 etc.
   */
  private static final Pattern LOG_FILE = Pattern.compile("(admin|debug)\\.log(\\.(\\d+))?");

  /**
   * The most of the admin log sent at once, from its end or from where the page has got to.
   */
  static final long TAIL_BYTES = 1024 * 1024;

  private final DataDir dataDir;
  @Getter
  private InputStream inputStream;
  @Getter
  private String log;
  /**
   * The served file's name, for the download's Content-Disposition.
   */
  @Getter
  private String logfile;
  @Getter
  private List<LogFile> logFiles = new ArrayList<>();
  @Getter
  private LogTail tail;
  private long end = -1;

  @Inject
  public LogsAction(
      SimpleTextProvider textProvider,
      AppConfig cfg,
      RegistrationManager registrationManager,
      DataDir dataDir) {
    super(textProvider, cfg, registrationManager);
    this.dataDir = dataDir;
  }

  /**
   * The page: the log files in the logs folder, admin.log first, then debug.log, each followed by its older files,
   * newest first.
   */
  @Override
  public String execute() {
    File[] files = dataDir.loggingDir().listFiles();
    if (files != null) {
      for (File file : files) {
        Matcher m = LOG_FILE.matcher(file.getName());
        if (file.isFile() && m.matches()) {
          logFiles.add(new LogFile(file.getName(), m.group(1), m.group(3) == null,
              FileUtils.byteCountToDisplaySize(file.length()), new Date(file.lastModified())));
        }
      }
    }
    logFiles.sort(Comparator.comparing((LogFile f) -> !"admin".equals(f.getKind()))
        .thenComparing(f -> !f.isCurrent())
        .thenComparing(LogFile::getModified, Comparator.reverseOrder()));
    return SUCCESS;
  }

  /**
   * The end of admin.log for the page, up to {@link #TAIL_BYTES}: from the end of the file, or from {@code end} when
   * the page asks for older entries.
   */
  public String tail() throws IOException {
    File adminLog = dataDir.loggingFile("admin.log");
    tail = readTail(adminLog, end, TAIL_BYTES);
    // the counts are for the whole file, only the first part carries them
    if (end < 0) {
      tail.counts = countLevels(adminLog);
    }
    return SUCCESS;
  }

  /**
   * Reads up to {@code max} bytes of a file before {@code end} (the file's end when negative or past it). The text
   * starts at a line, so it can be put in front of the text read before it; inside a line longer than {@code max} it
   * starts where it was cut, so the next part asked for still moves back.
   */
  static LogTail readTail(File file, long end, long max) throws IOException {
    if (!file.isFile()) {
      return new LogTail(0, 0, 0, "");
    }
    try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
      long size = raf.length();
      long to = end < 0 || end > size ? size : end;
      long from = Math.max(0, to - max);
      byte[] bytes = new byte[(int) (to - from)];
      raf.seek(from);
      raf.readFully(bytes);

      // the part of a line the chunk starts in belongs to the chunk before it, unless the whole chunk is that part (a
      // line longer than max): then the chunk is kept, so the next part asked for still moves back
      int skip = 0;
      if (from > 0) {
        raf.seek(from - 1);
        if (raf.read() != '\n') {
          while (skip < bytes.length && bytes[skip] != '\n') {
            skip++;
          }
          skip = skip + 1 < bytes.length ? skip + 1 : 0;
        }
      }
      return new LogTail(from + skip, to, size, new String(bytes, skip, bytes.length - skip, StandardCharsets.UTF_8));
    }
  }

  /**
   * How many entries of a log file are errors (ERROR and FATAL) and how many warnings: the lines that start with
   * the level (LoggingConfiguration's pattern), not the lines of their details.
   */
  static LevelCounts countLevels(File file) throws IOException {
    int errors = 0;
    int warnings = 0;
    if (file.isFile()) {
      try (BufferedReader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
        String line;
        while ((line = reader.readLine()) != null) {
          if (line.startsWith("ERROR") || line.startsWith("FATAL")) {
            errors++;
          } else if (line.startsWith("WARN")) {
            warnings++;
          }
        }
      }
    }
    return new LevelCounts(errors, warnings);
  }

  /**
   * A log file to download: "debug" (the old link, logfile.do?log=debug) or a file name, e.g. admin.log.2.
   */
  public String logfile() throws IOException {
    String name = log != null && LOG_FILE.matcher(log).matches() ? log : log + ".log";
    File logFile = dataDir.loggingFile(name);
    // Log file must exist and be a file inside the ipt data directory/log
    if (LOG_FILE.matcher(name).matches() && logFile.isFile() && dataDir.loggingDir().equals(logFile.getParentFile())) {
      LOG.debug("Serving logfile {}", logFile.getAbsolutePath());
      logfile = name;
      inputStream = new FileInputStream(logFile);
      return SUCCESS;
    } else {
      return NOT_FOUND;
    }
  }

  @StrutsParameter
  public void setLog(String log) {
    this.log = log;
  }

  /**
   * Where the admin log text asked for ends: the start of the text the page already has.
   */
  @StrutsParameter
  public void setEnd(long end) {
    this.end = end;
  }

  /**
   * A log file in the list on the page.
   */
  @Getter
  @AllArgsConstructor
  public static class LogFile {
    private final String name;
    /** admin or debug */
    private final String kind;
    /** the file being written, not an older one */
    private final boolean current;
    private final String size;
    private final Date modified;
  }

  /**
   * A part of the admin log: the text from byte {@code from} to byte {@code to}, and the file's size when read.
   */
  @Getter
  @RequiredArgsConstructor
  public static class LogTail {
    private final long from;
    private final long to;
    private final long size;
    private final String text;
    /** the whole file's counts, in the first part only */
    private LevelCounts counts;
  }

  /**
   * How many errors and warnings a log file holds.
   */
  @Getter
  @AllArgsConstructor
  public static class LevelCounts {
    private final int errors;
    private final int warnings;
  }
}
