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

import org.gbif.ipt.model.Resource;
import org.gbif.ipt.model.voc.PublicationMode;
import org.gbif.ipt.model.voc.PublicationStatus;

import java.util.Date;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * A make public date is one auto-publication on that date (#3409): listed alone or besides the schedule.
 */
class ScheduledPublicationsActionTest {

  private static final Map<String, String> FREQUENCIES = Map.of("weekly", "Weekly");
  private static final Date NOW = new Date();
  private static final Date SOON = new Date(NOW.getTime() + 3_600_000);
  private static final Date LATER = new Date(NOW.getTime() + 86_400_000);

  @Test
  void makePublicDateAlone() {
    Resource r = resource();
    r.setMakePublicDate(SOON);

    ScheduledPublicationsAction.ScheduledPublicationView v =
        ScheduledPublicationsAction.toView(r, FREQUENCIES, "Once", false, NOW);

    assertEquals("Once", v.getFrequency());
    assertEquals(SOON, v.getNextPublished());
    assertFalse(v.isOverdue());
  }

  @Test
  void makePublicDateBesidesScheduleShowsTheFirstRun() {
    Resource r = scheduled(LATER);
    r.setMakePublicDate(SOON);

    ScheduledPublicationsAction.ScheduledPublicationView v =
        ScheduledPublicationsAction.toView(r, FREQUENCIES, "Once", false, NOW);

    assertEquals("Weekly + Once", v.getFrequency());
    assertEquals(SOON, v.getNextPublished());
  }

  @Test
  void suspendedScheduleStillRunsTheMakePublicDate() {
    Resource r = scheduled(SOON);
    r.setMakePublicDate(LATER);

    ScheduledPublicationsAction.ScheduledPublicationView v =
        ScheduledPublicationsAction.toView(r, FREQUENCIES, "Once", true, NOW);

    assertFalse(v.isSuspended());
    assertEquals(LATER, v.getNextPublished());
  }

  @Test
  void makePublicDateOfPublicResourceIsNotShown() {
    Resource r = scheduled(LATER);
    r.setStatus(PublicationStatus.PUBLIC);
    r.setMakePublicDate(SOON);

    ScheduledPublicationsAction.ScheduledPublicationView v =
        ScheduledPublicationsAction.toView(r, FREQUENCIES, "Once", false, NOW);

    assertEquals("Weekly", v.getFrequency());
    assertEquals(LATER, v.getNextPublished());
  }

  private static Resource resource() {
    Resource r = new Resource();
    r.setShortname("bees");
    r.setStatus(PublicationStatus.PRIVATE);
    return r;
  }

  private static Resource scheduled(Date next) {
    Resource r = resource();
    r.setPublicationMode(PublicationMode.AUTO_PUBLISH_ON);
    r.setUpdateFrequency("weekly");
    r.setNextPublished(next);
    return r;
  }
}
