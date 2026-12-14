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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.gbif.ipt.service.admin.LoginThrottle.FIRST_PAUSE_MS;
import static org.gbif.ipt.service.admin.LoginThrottle.FORGET_AFTER_MS;
import static org.gbif.ipt.service.admin.LoginThrottle.FREE_ATTEMPTS;
import static org.gbif.ipt.service.admin.LoginThrottle.MAX_PAUSE_MS;
import static org.gbif.ipt.service.admin.LoginThrottle.MAX_ENTRIES;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class LoginThrottleTest {

  private static final String EMAIL = "admin@example.org";

  private final AtomicLong now = new AtomicLong(1_000_000L);
  private LoginThrottle throttle;

  @BeforeEach
  public void setUp() {
    throttle = new LoginThrottle();
    throttle.clock = now::get;
  }

  private void fail(int times) {
    for (int i = 0; i < times; i++) {
      assertTrue(throttle.tryAttempt(EMAIL));
    }
  }

  @Test
  public void pausesAfterTheFreeAttempts() {
    fail(FREE_ATTEMPTS - 1);
    assertEquals(0, throttle.remainingPause(EMAIL));

    fail(1);
    assertEquals(FIRST_PAUSE_MS, throttle.remainingPause(EMAIL));

    now.addAndGet(FIRST_PAUSE_MS);
    assertEquals(0, throttle.remainingPause(EMAIL));
  }

  @Test
  public void pauseDoublesUpToTheMaximum() {
    fail(FREE_ATTEMPTS);
    now.addAndGet(FIRST_PAUSE_MS);
    fail(1);
    assertEquals(2 * FIRST_PAUSE_MS, throttle.remainingPause(EMAIL));

    for (int i = 0; i < 20; i++) {
      now.addAndGet(MAX_PAUSE_MS);
      fail(1);
    }
    assertEquals(MAX_PAUSE_MS, throttle.remainingPause(EMAIL));
  }

  @Test
  public void successResetsTheAccount() {
    fail(FREE_ATTEMPTS - 1);
    throttle.recordSuccess(EMAIL);
    fail(FREE_ATTEMPTS - 1);
    assertEquals(0, throttle.remainingPause(EMAIL));
  }

  @Test
  public void oldFailuresAreForgotten() {
    fail(FREE_ATTEMPTS - 1);
    now.addAndGet(FORGET_AFTER_MS);
    fail(FREE_ATTEMPTS - 1);
    assertEquals(0, throttle.remainingPause(EMAIL));
  }

  @Test
  public void emailCaseAndSpacesDontMatter() {
    fail(FREE_ATTEMPTS - 1);
    assertTrue(throttle.tryAttempt(" Admin@Example.ORG "));
    assertEquals(FIRST_PAUSE_MS, throttle.remainingPause(EMAIL));
  }

  @Test
  public void otherAccountsAreNotPaused() {
    fail(FREE_ATTEMPTS);
    assertEquals(0, throttle.remainingPause("other@example.org"));
  }

  /**
   * Attempts during a pause are refused and don't make it longer.
   */
  @Test
  public void attemptsDuringAPauseAreRefused() {
    fail(FREE_ATTEMPTS);
    assertFalse(throttle.tryAttempt(EMAIL));
    assertFalse(throttle.tryAttempt(EMAIL));
    assertEquals(FIRST_PAUSE_MS, throttle.remainingPause(EMAIL));
  }

  /**
   * A full map makes room for new emails, and a paused account isn't the one pushed out.
   */
  @Test
  public void fullMapKeepsPausedAccounts() {
    fail(FREE_ATTEMPTS);
    for (int i = 0; i < MAX_ENTRIES + 10; i++) {
      now.incrementAndGet();
      assertTrue(throttle.tryAttempt("user" + i + "@example.org"));
    }
    assertFalse(throttle.tryAttempt(EMAIL));
    assertEquals(0, throttle.remainingPause("user" + (MAX_ENTRIES + 9) + "@example.org"));
    // the newest email was tracked: it counts towards a pause
    for (int i = 1; i < FREE_ATTEMPTS; i++) {
      throttle.tryAttempt("user" + (MAX_ENTRIES + 9) + "@example.org");
    }
    assertEquals(FIRST_PAUSE_MS, throttle.remainingPause("user" + (MAX_ENTRIES + 9) + "@example.org"));
  }

  /**
   * Input longer than an email address is cut, so it can't take much memory.
   */
  @Test
  public void longInputIsCut() {
    String longEmail = "a".repeat(10_000);
    for (int i = 0; i < FREE_ATTEMPTS; i++) {
      throttle.tryAttempt(longEmail);
    }
    assertEquals(FIRST_PAUSE_MS, throttle.remainingPause("a".repeat(LoginThrottle.MAX_KEY_LENGTH)));
  }

  /**
   * Requests sent at the same time can't slip past the pause: only the free attempts go ahead.
   */
  @Test
  public void parallelAttemptsAreCountedOneByOne() throws Exception {
    int threads = 50;
    CountDownLatch start = new CountDownLatch(1);
    AtomicInteger allowed = new AtomicInteger();
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    try {
      List<Future<?>> futures = new ArrayList<>();
      for (int i = 0; i < threads; i++) {
        futures.add(pool.submit(() -> {
          start.await();
          if (throttle.tryAttempt(EMAIL)) {
            allowed.incrementAndGet();
          }
          return null;
        }));
      }
      start.countDown();
      for (Future<?> f : futures) {
        f.get();
      }
    } finally {
      pool.shutdownNow();
    }
    assertEquals(FREE_ATTEMPTS, allowed.get());
  }
}
