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

import org.gbif.ipt.utils.IptFileUtils;
import org.gbif.ipt.utils.URLUtils;
import org.gbif.utils.file.ClosableReportingIterator;
import org.gbif.utils.file.csv.CSVReader;
import org.gbif.utils.file.csv.CSVReaderFactory;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.Serial;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Objects;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import lombok.Getter;
import lombok.Setter;

public class UrlSource extends SourceBase implements RowIterable, SourceWithHeader {

  @Serial
  private static final long serialVersionUID = 5509301114753152587L;
  private static final Logger LOG = LogManager.getLogger(UrlSource.class);

  @Setter
  @Getter
  private URI url;
  @Setter
  @Getter
  private String fieldsTerminatedBy = "\t";
  @Setter
  @Getter
  private String fieldsEnclosedBy;
  private int ignoreHeaderLines = 0;
  // the copy of the downloaded file that earlier IPT versions kept in the resource's sources, null if none. Deleted
  // when the source is analysed again or deleted, as the file is now analysed where it's downloaded
  @Setter
  @Getter
  private File file;
  @Setter
  @Getter
  private long fileSize;
  @Setter
  @Getter
  private int rows;
  @Getter
  protected Date lastModified;
  // problems found in the downloaded file when the source was last analysed, null if it hasn't been since they were
  // checked for
  @Setter
  @Getter
  private List<SourceFileProblem> problems;
  // the file the source reads when the URL is a zip archive, without the directories it's in. Null if the URL isn't
  // one, or the source was added before it was kept: then the first file in the archive is read
  @Setter
  @Getter
  private String archiveFile;

  public String getFieldsEnclosedByEscaped() {
    return escape(fieldsEnclosedBy);
  }

  public String getFieldsTerminatedByEscaped() {
    return escape(fieldsTerminatedBy);
  }

  @Override
  public int getIgnoreHeaderLines() {
    return ignoreHeaderLines;
  }

  public String formattedFileSize(String locale) {
    return IptFileUtils.formatSize(fileSize, 1, locale, false);
  }

  public void setFieldsEnclosedByEscaped(String fieldsEnclosedBy) {
    this.fieldsEnclosedBy = unescape(fieldsEnclosedBy);
  }

  public void setFieldsTerminatedByEscaped(String fieldsTerminatedBy) {
    this.fieldsTerminatedBy = unescape(fieldsTerminatedBy);
  }

  public void setIgnoreHeaderLines(Integer ignoreHeaderLines) {
    this.ignoreHeaderLines = ignoreHeaderLines == null ? 0 : ignoreHeaderLines;
  }

  @Override
  public void setLastModified(Date lastModified) {
    this.lastModified = lastModified;
  }

  @Override
  public SourceType getSourceType() {
    return SourceType.URL;
  }

  public Character getFieldQuoteChar() {
    if (fieldsEnclosedBy == null || fieldsEnclosedBy.isEmpty()) {
      return null;
    }
    return fieldsEnclosedBy.charAt(0);
  }

  @Override
  public ClosableReportingIterator<String[]> rowIterator() {
    try {
      return getReader();
    } catch (IOException e) {
      LOG.warn("Exception caught", e);
    }
    return null;
  }

  private CSVReader getReader() throws IOException {
    URLUtils.requireHttpUrl(Objects.toString(url, null));
    // when the URL is a zip archive, from the file the source reads in it
    InputStream input = IptFileUtils.fileInZipArchive(url.toURL().openStream(), archiveFile);
    try {
      return CSVReaderFactory.build(IptFileUtils.withoutByteOrderMark(input, encoding), encoding,
                                    fieldsTerminatedBy, getFieldQuoteChar(), ignoreHeaderLines);
    } catch (IOException | RuntimeException e) {
      // the reader reads the header lines when it's made, and closes the stream only once it's made
      input.close();
      throw e;
    }
  }

  public List<String> columns() {
    List<String> columns = new ArrayList<>();

    try (CSVReader reader = getReader()) {
      if (ignoreHeaderLines > 0 && reader.header != null) {
        columns = Arrays.asList(reader.header);
      } else {
        // careful - the reader.header can be null. In this case, set the number of columns to 0
        int numColumns = (reader.header == null) ? 0 : reader.header.length;
        for (int x = 1; x <= numColumns; x++) {
          columns.add("Column #" + x);
        }
      }
    } catch (IOException e) {
      LOG.error("Can't read source {}", getName(), e);
    }

    return columns;
  }
}
