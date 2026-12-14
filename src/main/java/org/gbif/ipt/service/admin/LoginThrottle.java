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
package org.gbif.ipt.service.admin;

import java.util.Comparator;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Slows down repeated failed logins for one account: after {@link #FREE_ATTEMPTS} attempts in a row without a
 * successful login, logging in to that account is paused for a minute, and each further attempt doubles the pause up to
 * {@link #MAX_PAUSE_MS}. A successful login resets the account. Accounts are never locked permanently.
 * <p>
 * Attempts are counted per email as typed, whether the account exists or not, so the answer is the same for both. They
 * are counted before the password is checked, in one atomic step with the pause check, so requests sent in parallel
 * can't slip past a pause. The state lives in memory only: a restart clears it.
 */
public class LoginThrottle {

  private static final Logger LOG = LogManager.getLogger(LoginThrottle.class);

  /** Attempts allowed before the first pause. */
  static final int FREE_ATTEMPTS = 5;
  static final long FIRST_PAUSE_MS = 60_000L;
  static final long MAX_PAUSE_MS = 15 * 60_000L;
  /** Attempts are forgotten this long after the last one, unless a pause is still running. */
  static final long FORGET_AFTER_MS = 60 * 60_000L;
  /** Stale entries are removed once the map holds this many. */
  static final int CLEAN_UP_SIZE = 1_000;
  /** When full, the oldest entry makes room, preferably one that isn't paused. */
  static final int MAX_ENTRIES = 10_000;
  /** The longest valid email address; longer input is cut, so it can't fill the memory. */
  static final int MAX_KEY_LENGTH = 254;

  private final Map<String, Attempts> attempts = new ConcurrentHashMap<>();
  /** Replaced in tests. */
  LongSupplier clock = System::currentTimeMillis;

  /**
   * Counts a login attempt for the account, unless logging in to it is paused. Call it before checking the password.
   *
   * @return true if the attempt may go ahead, false if the account is paused
   */
  public boolean tryAttempt(String email) {
    String key = key(email);
    long now = clock.getAsLong();
    if (attempts.size() >= CLEAN_UP_SIZE) {
      attempts.entrySet().removeIf(e -> e.getValue().isStale(now));
    }
    if (!attempts.containsKey(key) && attempts.size() >= MAX_ENTRIES) {
      makeRoom(now);
    }
    boolean[] allowed = new boolean[1];
    // compute runs atomically per key: parallel requests for one account are checked and counted one after another
    Attempts a = attempts.compute(key, (k, old) -> {
      if (old != null && now < old.pausedUntil) {
        return old;
      }
      allowed[0] = true;
      int count = old == null || old.isStale(now) ? 1 : old.count + 1;
      long pausedUntil = 0;
      if (count >= FREE_ATTEMPTS) {
        int doublings = Math.min(count - FREE_ATTEMPTS, 10);
        pausedUntil = now + Math.min(FIRST_PAUSE_MS << doublings, MAX_PAUSE_MS);
      }
      return new Attempts(count, now, pausedUntil);
    });
    if (allowed[0] && a.pausedUntil > now) {
      LOG.warn("Logging in as {} is paused for {} s after {} attempts in a row without success",
          key.replaceAll("\\p{Cntrl}", "?"), (a.pausedUntil - now) / 1000, a.count);
    }
    return allowed[0];
  }

  /**
   * @return milliseconds until the account can try again, or 0 if logging in to it isn't paused
   */
  long remainingPause(String email) {
    Attempts a = attempts.get(key(email));
    return a == null ? 0 : Math.max(0, a.pausedUntil - clock.getAsLong());
  }

  /**
   * Forgets the attempts of an account after a successful login.
   */
  public void recordSuccess(String email) {
    attempts.remove(key(email));
  }

  /**
   * Removes the entry with the oldest attempt, preferring one that isn't paused, so a paused account can only be
   * pushed out by filling the whole map with paused ones.
   */
  private void makeRoom(long now) {
    attempts.entrySet().stream()
        .min(Comparator.<Map.Entry<String, Attempts>, Boolean>comparing(e -> now < e.getValue().pausedUntil)
            .thenComparingLong(e -> e.getValue().lastAttempt))
        .ifPresent(e -> attempts.remove(e.getKey(), e.getValue()));
  }

  private static String key(String email) {
    return StringUtils.left(StringUtils.trimToEmpty(email).toLowerCase(Locale.ROOT), MAX_KEY_LENGTH);
  }

  /**
   * Immutable: an attempt replaces the entry, so readers never see a half-updated one.
   */
  private record Attempts(int count, long lastAttempt, long pausedUntil) {

    private boolean isStale(long now) {
      return now >= pausedUntil && now - lastAttempt >= FORGET_AFTER_MS;
    }
  }
}
