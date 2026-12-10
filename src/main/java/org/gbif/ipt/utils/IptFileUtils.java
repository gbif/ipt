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
package org.gbif.ipt.utils;

import org.gbif.ipt.config.Constants;
import org.gbif.ipt.model.UrlMetadata;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.NumberFormat;
import java.util.Arrays;
import java.util.Iterator;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.annotation.Nullable;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

import org.apache.commons.io.ByteOrderMark;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.io.input.BOMInputStream;
import org.apache.commons.lang3.LocaleUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Renamed to {@code IptFileUtils} to avoid confusiong with {@code org.gbif.utils.file.FileUtils} and
 * {@code org.apache.commons.io.FileUtils}
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public class IptFileUtils {

  private static final Logger LOG = LogManager.getLogger(IptFileUtils.class);

  public static final String UTF8 = "UTF8";
  // what a zip archive starts with
  private static final byte[] ZIP_START = {'P', 'K', 3, 4};

  // how often moveIntoPlace tries to replace the target, and how long it waits in between
  private static final int MOVE_ATTEMPTS = 5;
  private static final long MOVE_RETRY_MILLIS = 100;

  private static final int BUFFER_SIZE = 8192;
  private static final int TEMP_DIR_ATTEMPTS = 10000;

  // the byte order marks Java's decoders read as U+FEFF. The UTF-16 and UTF-32 decoders remove their own
  private static final ByteOrderMark[] BYTE_ORDER_MARKS = {
    ByteOrderMark.UTF_8, ByteOrderMark.UTF_16LE, ByteOrderMark.UTF_16BE, ByteOrderMark.UTF_32LE,
    ByteOrderMark.UTF_32BE};

  /**
   * The byte order mark a text file in the charset can start with. It says how the file is encoded and isn't part of
   * the data, but it's read as U+FEFF at the start of the first value, e.g. of a file Excel saved as "CSV UTF-8".
   *
   * @return the mark, or null if the charset has none that's read as data
   */
  public static ByteOrderMark byteOrderMark(Charset charset) {
    for (ByteOrderMark bom : BYTE_ORDER_MARKS) {
      if (bom.getCharsetName().equals(charset.name())) {
        return bom;
      }
    }
    return null;
  }

  /**
   * @return the stream without the byte order mark of the encoding at its start (see {@link #byteOrderMark}), or the
   *         stream as it is if the encoding has none or isn't known
   */
  public static InputStream withoutByteOrderMark(InputStream in, String encoding) throws IOException {
    ByteOrderMark bom;
    try {
      bom = byteOrderMark(Charset.forName(encoding));
    } catch (IllegalArgumentException e) {
      // reading the stream reports the encoding
      return in;
    }
    if (bom == null) {
      return in;
    }
    return BOMInputStream.builder().setInputStream(in).setByteOrderMarks(bom).get();
  }

  /**
   * Reads a file of a zip archive from a stream, if the stream is a zip archive: what it starts with tells, not a file
   * name. Any other stream is returned as it is. The stream is closed if the file isn't in the archive or it fails.
   *
   * @param name the file name, without the directories it's in; the first file in the archive when null
   */
  public static InputStream fileInZipArchive(InputStream in, @Nullable String name) throws IOException {
    BufferedInputStream input = new BufferedInputStream(in);
    try {
      input.mark(ZIP_START.length);
      byte[] start = input.readNBytes(ZIP_START.length);
      input.reset();
      if (!Arrays.equals(start, ZIP_START)) {
        return input;
      }
      ZipInputStream zip = new ZipInputStream(input);
      ZipEntry entry;
      while ((entry = zip.getNextEntry()) != null) {
        if (!entry.isDirectory() && (name == null || name.equals(FilenameUtils.getName(entry.getName())))) {
          return zip;
        }
      }
      throw new IOException(name == null ? "No file in the archive" : "The file " + name + " is not in the archive");
    } catch (IOException | RuntimeException e) {
      input.close();
      throw e;
    }
  }

  public static void copyStreams(InputStream in, OutputStream out) throws IOException {
    // write the file to the file specified
    int bytesRead;
    byte[] buffer = new byte[BUFFER_SIZE];

    while ((bytesRead = in.read(buffer, 0, BUFFER_SIZE)) != -1) {
      out.write(buffer, 0, bytesRead);
    }

    out.close();
    in.close();
  }

  public static void copyStreamToFile(InputStream in, File out) throws IOException {
    copyStreams(in, new FileOutputStream(out));
  }

  public static String formatSize(long longSize, int decimalPos) {
    return formatSize(longSize, decimalPos, false);
  }

  public static String formatSize(long longSize, int decimalPos, boolean inseparableDelimiter) {
    return formatSize(longSize, decimalPos, Locale.UK.toString(), inseparableDelimiter);
  }

  public static String formatSize(long longSize, int decimalPos, String strLocale, boolean inseparableDelimiter) {
    String delimiter = inseparableDelimiter ? "&nbsp;" : " ";

    Locale locale = Optional.ofNullable(strLocale).map(LocaleUtils::toLocale).orElse(Locale.UK);

    NumberFormat fmt = NumberFormat.getNumberInstance(locale);
    if (decimalPos >= 0) {
      fmt.setMaximumFractionDigits(decimalPos);
    }

    double val = longSize / (1000f * 1000f * 1000f);
    if (val > 1) {
      return fmt.format(val) + delimiter + "GB";
    }

    val = longSize / (1000f * 1000f);
    if (val > 1) {
      return fmt.format(val) + delimiter + "MB";
    }

    val = longSize / 1000f;
    if (val > 1) {
      return fmt.format(val) + delimiter +  "KB";
    }

    return longSize + delimiter + "bytes";
  }

  public static Reader getUtf8Reader(File file) throws FileNotFoundException {
    Reader reader;
    reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8));
    return reader;
  }

  public static Writer startNewUtf8File(File file) throws IOException {
    try {
      org.apache.commons.io.FileUtils.touch(file);
    } catch (IOException e) {
      // io error can happen on Windows if last modification cannot be set
      // see http://commons.apache.org/io/api-1.4/org/apache/commons/io/FileUtils.html#touch(java.io.File)
      // we catch this and check if the file was created
      if (file.exists() && file.canWrite()) {
        LOG.warn("Cant touch file, but it was created: {}", e.getMessage());
        LOG.debug(e);
      } else {
        throw e;
      }
    }
    return new BufferedWriter(new OutputStreamWriter(new FileOutputStream(file, false), StandardCharsets.UTF_8));
  }

  /**
   * Construct filename for a persisted file (e.g. vocabulary or extension) replacing certain characters with an
   * underscore, and appending a suffix.
   *
   * @param name   original name, excluding suffix
   * @param suffix suffix to add to filename
   *
   * @return constructed filename
   */
  public static String getSuffixedFileName(String name, String suffix) {
    Objects.requireNonNull(name);
    Objects.requireNonNull(suffix);
    return name.replaceAll("[/.:]+", "_") + suffix;
  }

  /**
   * Atomically creates a new directory somewhere beneath the system's temporary directory (as
   * defined by the {@code java.io.tmpdir} system property), and returns its name.
   *
   * <p>Use this method instead of {@link File#createTempFile(String, String)} when you wish to
   * create a directory, not a regular file. A common pitfall is to call {@code createTempFile},
   * delete the file and create a directory in its place, but this leads a race condition which can
   * be exploited to create security vulnerabilities, especially when executable files are to be
   * written into the directory.
   *
   * <p>This method assumes that the temporary volume is writable, has free inodes and free blocks,
   * and that it will not be called thousands of times per second.
   *
   * <p>Copied from guava.
   *
   * @return the newly created directory
   * @throws IllegalStateException if the directory could not be created
   */
  public static File createTempDir() {
    File baseDir = new File(System.getProperty("java.io.tmpdir"));
    String baseName = System.currentTimeMillis() + "-";

    for (int counter = 0; counter < TEMP_DIR_ATTEMPTS; counter++) {
      File tempDir = new File(baseDir, baseName + counter);
      if (tempDir.mkdir()) {
        return tempDir;
      }
    }
    throw new IllegalStateException(
        "Failed to create directory within "
            + TEMP_DIR_ATTEMPTS
            + " attempts (tried "
            + baseName
            + "0 to "
            + baseName
            + (TEMP_DIR_ATTEMPTS - 1)
            + ')');
  }

  /**
   * Creates an empty temporary file next to the target (creating its directory if needed). Write it, then replace
   * the target with {@link #moveIntoPlace(File, File)}. Unlike {@link Files#createTempFile}, which makes the file
   * readable by its owner only, the file gets the default permissions of new files (the umask).
   */
  public static File createTempSibling(File target) throws IOException {
    Path dir = Files.createDirectories(target.getAbsoluteFile().getParentFile().toPath());
    return Files.createFile(dir.resolve(target.getName() + "." + UUID.randomUUID() + ".tmp")).toFile();
  }

  /**
   * Replaces the target with the source in one step where the file system allows it, so readers never see a partly
   * written target. The source first gets the target's permissions, so replacing the target doesn't change them.
   * <p>
   * On Windows, a file that another thread has open with FileInputStream can't be deleted or renamed over, only
   * written. If the move fails, it is tried again a few times, and as a last resort the target's content is
   * overwritten in place, as before IPT 3.3.8. A reader can then see a partly written target.
   */
  public static void moveIntoPlace(File source, File target) throws IOException {
    Path src = source.toPath();
    Path dst = target.toPath();
    copyPosixPermissions(dst, src);

    FileSystemException failure = null;
    for (int attempt = 1; attempt <= MOVE_ATTEMPTS; attempt++) {
      try {
        move(src, dst);
        return;
      } catch (NoSuchFileException e) {
        throw e;
      } catch (FileSystemException e) {
        failure = e;
        if (attempt < MOVE_ATTEMPTS && !sleep(MOVE_RETRY_MILLIS)) {
          break;
        }
      }
    }

    LOG.warn("Could not replace {} in one step, overwriting it instead: {}", target, failure.toString());
    try (OutputStream out = Files.newOutputStream(dst)) {
      Files.copy(src, out);
    }
    // the target is written, so a source that can't be deleted (it's in the same directory) doesn't fail the write
    if (!source.delete()) {
      LOG.warn("Could not delete {}", source);
    }
  }

  private static void move(Path src, Path dst) throws IOException {
    try {
      Files.move(src, dst, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    } catch (AtomicMoveNotSupportedException e) {
      Files.move(src, dst, StandardCopyOption.REPLACE_EXISTING);
    }
  }

  /**
   * Copies the POSIX permissions of an existing file to another file. Does nothing on other file systems.
   */
  private static void copyPosixPermissions(Path from, Path to) {
    if (!Files.exists(from)) {
      return;
    }
    try {
      Files.setPosixFilePermissions(to, Files.getPosixFilePermissions(from));
    } catch (UnsupportedOperationException e) {
      // not a POSIX file system, e.g. Windows
    } catch (IOException e) {
      LOG.warn("Could not copy the permissions of {}: {}", from, e.toString());
    }
  }

  /**
   * @return false if the thread was interrupted
   */
  private static boolean sleep(long millis) {
    try {
      Thread.sleep(millis);
      return true;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return false;
    }
  }

  /**
   * Returns file extension.
   *
   * @param file file
   * @return extension of the file
   */
  public static String getFileExtension(File file) {
    String fileName = file.getName();
    int lastIndexOfDot = fileName.lastIndexOf(".");
    if (lastIndexOfDot == -1) {
      return "";
    }
    return fileName.substring(lastIndexOfDot + 1);
  }

  public static UrlMetadata fetchUrlMetadata(String url) throws IOException {
    URL remoteUrl = new URL(url);
    HttpURLConnection conn = (HttpURLConnection) remoteUrl.openConnection();
    conn.setRequestMethod("HEAD");
    conn.connect();

    int status = conn.getResponseCode();
    String contentType = conn.getContentType();
    long contentLength = conn.getContentLengthLong();
    String lastModified = conn.getHeaderField("Last-Modified");
    String acceptRanges = conn.getHeaderField("Accept-Ranges");

    return new UrlMetadata(status, contentType, contentLength, lastModified, acceptRanges);
  }

  /**
   * Method deletes the entire directory if it exclusively contains a single file. This method can be used to clean up
   * a resource directory containing an invalid eml.xml/datapackage.json.
   *
   * @param file file enclosed in a resource directory
   */
  public static void deleteDirectoryContainingSingleFile(File file) {
    File parent = file.getParentFile();
    File[] files = parent.listFiles();
    if (files != null && files.length == 1 && files[0].equals(file)) {
      try {
        org.apache.commons.io.FileUtils.deleteDirectory(parent);
        LOG.info("Deleted directory: {}", parent.getAbsolutePath());
      } catch (IOException e) {
        LOG.error("Failed to delete directory {}: {}", parent.getAbsolutePath(), e.getMessage(), e);
      }
    }
  }

  /**
   * Detects the format of an image file from its content, ignoring its name and any content type sent by the browser.
   *
   * @return the format as used in logo file names ("jpeg", "png" or "gif"), or null if the file isn't one of these
   */
  public static String imageType(File file) {
    if (file == null || !file.isFile()) {
      return null;
    }
    try (ImageInputStream in = ImageIO.createImageInputStream(file)) {
      if (in == null) {
        return null;
      }
      Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
      while (readers.hasNext()) {
        ImageReader reader = readers.next();
        try {
          String format = reader.getFormatName().toLowerCase(Locale.ROOT);
          if ("jpg".equals(format)) {
            format = "jpeg";
          }
          for (String type : Constants.IMAGE_TYPES) {
            if (type.equals(format)) {
              return type;
            }
          }
        } finally {
          reader.dispose();
        }
      }
    } catch (IOException e) {
      LOG.debug("Failed to read image {}: {}", file, e.getMessage());
    }
    return null;
  }
}
