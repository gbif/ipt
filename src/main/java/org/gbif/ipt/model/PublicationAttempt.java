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

import java.util.Date;

import lombok.Value;

/**
 * How a resource's last publication attempt ended: by hand, bulk or auto-publishing. Kept in memory only, like the
 * failure count, so it covers attempts since the IPT started.
 */
@Value
public class PublicationAttempt {

  public enum Outcome {
    // a new version was published
    PUBLISHED,
    // nothing changed since the last publication, so the previous version was kept
    NOT_CHANGED,
    // the number of records dropped more than the resource allows, so the previous version was kept
    RECORDS_DROPPED,
    // publishing failed or was refused, so the previous version was kept
    FAILED,
    // publishing was cancelled, so the previous version was kept
    CANCELLED
  }

  Date date;
  Outcome outcome;
  /**
   * Why it failed, for FAILED only.
   */
  String reason;

  public static PublicationAttempt of(Outcome outcome) {
    return new PublicationAttempt(new Date(), outcome, null);
  }

  public static PublicationAttempt failed(String reason) {
    return new PublicationAttempt(new Date(), Outcome.FAILED, reason);
  }
}
