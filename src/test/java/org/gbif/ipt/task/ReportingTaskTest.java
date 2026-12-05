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
package org.gbif.ipt.task;

import org.gbif.ipt.config.DataDir;

import java.io.File;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class ReportingTaskTest {

  @TempDir
  File tmpDir;

  /**
   * A task that's done reports completed, unless it was cancelled meanwhile: then it reports the cancellation, as its
   * publication is cancelled all the same.
   */
  @Test
  public void testCompletedAfterCancelReportsCancelled() {
    AtomicReference<StatusReport> reported = new AtomicReference<>();
    DataDir dataDir = mock(DataDir.class);
    when(dataDir.resourcePublicationLogFile("res")).thenReturn(new File(tmpDir, "publication.log"));
    ReportingTask task = new ReportingTask(1000, "res", (shortname, report) -> reported.set(report), dataDir) {
      @Override
      protected boolean completed() {
        return true;
      }

      @Override
      protected Exception currentException() {
        return null;
      }

      @Override
      protected String currentState() {
        return "Archive generated!";
      }
    };

    task.report();
    assertTrue(reported.get().isCompleted());
    assertFalse(reported.get().hasException());

    task.cancel();
    task.report();
    assertTrue(reported.get().isCompleted());
    assertTrue(reported.get().isCancelled());

    task.closePublicationLogWriter();
  }
}
