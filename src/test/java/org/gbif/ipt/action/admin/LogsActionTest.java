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

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class LogsActionTest {

  private static final String LOG = "WARN  01-Dec-2026 10:00:00 [a.B] - first\n"
      + "ERROR 01-Dec-2026 10:00:01 [a.C] - second\n"
      + "java.lang.Exception: boom\n"
      + "WARN  01-Dec-2026 10:00:02 [a.B] - third\n";

  @TempDir
  Path dir;

  private File write(String text) throws IOException {
    File file = dir.resolve("admin.log").toFile();
    Files.writeString(file.toPath(), text, StandardCharsets.UTF_8);
    return file;
  }

  @Test
  public void wholeFileWhenSmall() throws IOException {
    LogsAction.LogTail tail = LogsAction.readTail(write(LOG), -1, 1000);
    assertEquals(0, tail.getFrom());
    assertEquals(LOG.length(), tail.getTo());
    assertEquals(LOG.length(), tail.getSize());
    assertEquals(LOG, tail.getText());
  }

  @Test
  public void chunksStartAtALineAndJoinUp() throws IOException {
    File file = write(LOG);
    // the last 50 bytes start inside a line: that line is left to the chunk before
    LogsAction.LogTail last = LogsAction.readTail(file, -1, 50);
    assertEquals("WARN  01-Dec-2026 10:00:02 [a.B] - third\n", last.getText());

    LogsAction.LogTail before = LogsAction.readTail(file, last.getFrom(), 1000);
    assertEquals(0, before.getFrom());
    assertEquals(LOG, before.getText() + last.getText());
  }

  @Test
  public void chunkEndingAtALineBreakKeepsTheNextLine() throws IOException {
    File file = write(LOG);
    String firstLine = "WARN  01-Dec-2026 10:00:00 [a.B] - first\n";
    // starts exactly after the first line's break: nothing is skipped
    LogsAction.LogTail tail = LogsAction.readTail(file, -1, LOG.length() - firstLine.length());
    assertEquals(firstLine.length(), tail.getFrom());
    assertEquals(LOG.substring(firstLine.length()), tail.getText());
  }

  @Test
  public void lineLongerThanAChunkStillMovesBack() throws IOException {
    String longLine = "x".repeat(300) + "\n";
    String text = "WARN  01-Dec-2026 10:00:00 [a.B] - first\n" + longLine;
    File file = write(text);
    // 100 bytes in the middle of the long line: kept as they are, not skipped
    LogsAction.LogTail middle = LogsAction.readTail(file, text.length() - 101, 100);
    assertEquals(text.length() - 201, middle.getFrom());
    assertEquals("x".repeat(100), middle.getText());

    // the last 100 bytes end with the long line's break, its only one: kept, not skipped to an empty part
    LogsAction.LogTail last = LogsAction.readTail(file, -1, 100);
    assertEquals(text.length() - 100, last.getFrom());
    assertEquals("x".repeat(99) + "\n", last.getText());

    // reading back from the end joins up to the whole text, each part moving back
    StringBuilder all = new StringBuilder();
    long end = -1;
    int parts = 0;
    do {
      LogsAction.LogTail part = LogsAction.readTail(file, end, 100);
      assertTrue(end < 0 || part.getFrom() < end, "no progress at " + end);
      assertTrue(++parts < 20);
      all.insert(0, part.getText());
      end = part.getFrom();
    } while (end > 0);
    assertEquals(text, all.toString());
  }

  @Test
  public void endPastTheFileIsTheFileEnd() throws IOException {
    LogsAction.LogTail tail = LogsAction.readTail(write(LOG), LOG.length() + 100, 1000);
    assertEquals(LOG.length(), tail.getTo());
    assertEquals(LOG, tail.getText());
  }

  @Test
  public void missingFileIsEmpty() throws IOException {
    LogsAction.LogTail tail = LogsAction.readTail(dir.resolve("none.log").toFile(), -1, 1000);
    assertEquals(0, tail.getSize());
    assertEquals("", tail.getText());
  }

  @Test
  public void countsEntriesNotTheirDetails() throws IOException {
    File file = write("WARN  01-Dec-2026 10:00:00 [a.B] - one\n"
        + "ERROR 01-Dec-2026 10:00:01 [a.B] - two\n"
        + "java.lang.IllegalStateException: WARN in a detail line\n"
        + "\tat a.B.c(B.java:1)\n"
        + "FATAL 01-Dec-2026 10:00:02 [a.B] - three\n"
        + "INFO  01-Dec-2026 10:00:03 [a.B] - four\n"
        + "WARN  01-Dec-2026 10:00:04 [a.B] - five\n");
    LogsAction.LevelCounts counts = LogsAction.countLevels(file);
    assertEquals(2, counts.getErrors());
    assertEquals(2, counts.getWarnings());

    LogsAction.LevelCounts none = LogsAction.countLevels(dir.resolve("none.log").toFile());
    assertEquals(0, none.getErrors());
    assertEquals(0, none.getWarnings());
  }
}
