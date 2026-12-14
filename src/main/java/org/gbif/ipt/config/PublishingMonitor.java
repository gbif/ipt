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
package org.gbif.ipt.config;

import org.gbif.ipt.action.BaseAction;
import org.gbif.ipt.model.PublicationOptions;
import org.gbif.ipt.model.Resource;
import org.gbif.ipt.model.voc.PublicationStatus;
import org.gbif.ipt.service.InvalidConfigException;
import org.gbif.ipt.service.PublicationException;
import org.gbif.ipt.service.admin.RegistrationManager;
import org.gbif.ipt.service.manage.PublishingCheck;
import org.gbif.ipt.service.manage.PublishingCheckService;
import org.gbif.ipt.service.manage.ResourceManager;
import org.gbif.ipt.service.manage.ResourcePublicationManager;
import org.gbif.ipt.struts2.SimpleTextProvider;
import org.gbif.ipt.utils.PublicationFailureEmailUtils;

import jakarta.inject.Inject;
import jakarta.mail.MessagingException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Class used to start a monitor thread which is responsible for auto-publishing resources when they are due
 * and which ensures publication always finishes entirely.
 */
public class PublishingMonitor {

  // 10-seconds interval
  public static final int MONITOR_INTERVAL_MS = 10000;
  // wait at least this long after a failed auto-publication before retrying, to avoid re-attempting
  // publication on every monitor cycle right after a failure
  public static final int RETRY_DELAY_MS = 3 * 60 * 1000;
  // how long stop() waits for a running monitor cycle (e.g. finishing a publication) to end
  private static final int STOP_WAIT_MS = 30_000;
  private static final Logger LOG = LogManager.getLogger(PublishingMonitor.class);
  private final AtomicBoolean running = new AtomicBoolean();
  // released by stop(), ends the wait between cycles
  private CountDownLatch stopSignal = new CountDownLatch(1);
  private Thread monitorThread;
  private final ResourceManager resourceManager;
  private final ResourcePublicationManager resourcePublicationManager;
  private final AppConfig cfg;
  private final BaseAction baseAction;
  private final PublishingCheckService publishingCheckService;
  private final Map<String, LocalDate> lastLoggedSkips = new ConcurrentHashMap<>();

  @Inject
  public PublishingMonitor(
      SimpleTextProvider textProvider,
      AppConfig cfg,
      RegistrationManager registrationManager,
      ResourceManager resourceManager,
      ResourcePublicationManager resourcePublicationManager,
      PublishingCheckService publishingCheckService) {
    this.resourceManager = resourceManager;
    this.resourcePublicationManager = resourcePublicationManager;
    this.cfg = cfg;
    this.baseAction = new BaseAction(textProvider, cfg, registrationManager);
    this.publishingCheckService = publishingCheckService;
  }

  /**
   * Polls the queue and launches threads if possible.
   */
  class QueueMonitor implements Runnable {

    private final CountDownLatch stop;

    QueueMonitor(CountDownLatch stop) {
      this.stop = stop;
    }

    @Override
    public void run() {
      while (running.get()) {
        monitorSafely();
        try {
          // poll once every 'interval' millisecond, or end at once when stop() is called. Not an interrupt, which
          // could break a cycle that is finishing a publication
          if (stop.await(MONITOR_INTERVAL_MS, TimeUnit.MILLISECONDS)) {
            break;
          }
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          break;
        }
      }
      LOG.debug("The publishing monitor has stopped.");
    }
  }

  /**
   * Runs one monitor cycle. Unexpected errors are logged, so the monitor thread keeps running and the next cycle
   * still finishes and auto-publishes resources.
   */
  void monitorSafely() {
    try {
      monitorOnce();
    } catch (Exception e) {
      LOG.error("Publishing monitor cycle failed", e);
    }
  }

  void monitorOnce() {
    // monitor resources that are currently being published or have finished
    Map<String, Future<Map<String, Long>>> processFutures = resourcePublicationManager.getProcessFutures();
    Set<String> shortNames = new HashSet<>();
    if (!processFutures.isEmpty()) {
      // copy futures into the new set, to avoid concurrent modification exception
      shortNames.addAll(processFutures.keySet());
      // in order for publishing to finish entirely, resourceManager.isLocked() must be called
      for (String shortName : shortNames) {
        try {
          resourcePublicationManager.isLocked(shortName, baseAction);
        } catch (Exception e) {
          LOG.error("Monitor: failed to finish the publication of {}", shortName, e);
        }
      }
    }

    // might as well check if we can handle more publishing jobs
    ThreadPoolExecutor executor = resourcePublicationManager.getExecutor();
    int availableSlots = executor.getMaximumPoolSize() - executor.getActiveCount();
    if (availableSlots > 0) {
      Date now = new Date();
      LocalDate today = LocalDate.now();
      List<Resource> resources = resourceManager.list();

      // before the resource loop, read once per cycle
      boolean autoPublishingEnabled = cfg.isAutoPublishingEnabled();

      for (Resource resource : resources) {
        try {
          monitorResource(resource, shortNames, autoPublishingEnabled, now, today);
        } catch (Exception e) {
          LOG.error("Monitor: failed to process resource {}", resource.getShortname(), e);
        }
      }
    }
  }

  /**
   * Makes the resource public if its make public date has passed, and auto-publishes it if it is due. A resource made
   * public is published at once, so the change takes effect on that date (#3409), with or without a schedule.
   */
  private void monitorResource(Resource resource, Set<String> shortNames, boolean autoPublishingEnabled, Date now,
                               LocalDate today) {
    // the publication on a make public date is auto-publishing too: not while it is off for the whole IPT, the date
    // waits until it is back on
    boolean madePublic = autoPublishingEnabled && makePublicIfDue(resource, shortNames, now);
    boolean autoPublished = autoPublishIfDue(resource, shortNames, autoPublishingEnabled, now, today);
    if (madePublic && !autoPublished) {
      BigDecimal nextVersion = new BigDecimal(resource.getNextVersion().toPlainString());
      // the visibility change counts as a change, so it is published even if nothing else changed
      PublicationOptions options = PublicationOptions.builder()
          .notifyPublicationFailure(resource.isNotifyPublicationFailure())
          .build();
      LOG.debug("Monitor: {} v#{} published to become public", resource.getTitleAndShortname(),
          nextVersion.toPlainString());
      publishSafely(resource, nextVersion, options);
    }
  }

  /**
   * Sets a private resource whose make public date has passed to become public with its next version. Not while it is
   * being published: that publication was started as private, so the change waits for the next cycle.
   *
   * @return true if the resource is now to become public
   */
  private boolean makePublicIfDue(Resource resource, Set<String> shortNames, Date now) {
    if (!resource.hasPublicDate() || !resource.getMakePublicDate().before(now)
        || shortNames.contains(resource.getShortname())) {
      return false;
    }
    try {
      resourcePublicationManager.visibilityToPublic(resource, null);
      return true;
    } catch (Exception e) {
      LOG.error("Resource {} failed to go public automatically", resource.getShortname(), e);
      return false;
    }
  }

  /**
   * Auto-publishes the resource if it is due.
   *
   * @return true if a publication was attempted
   */
  private boolean autoPublishIfDue(Resource resource, Set<String> shortNames, boolean autoPublishingEnabled, Date now,
                                   LocalDate today) {
    if (!autoPublishingEnabled || !resource.usesAutoPublishing()) {
      return false;
    }
    Date next = resource.getNextPublished();
    // ensure resource is due to auto-publication
    if (next == null || !next.before(now)) {
      return false;
    }
    // ensure resource isn't already being published
    if (shortNames.contains(resource.getShortname())) {
      LOG.debug("Skipping auto-publication for [{}] since it is already in progress",
          resource.getTitleAndShortname());
      return false;
    }
    // ensure resource has not exceeded the maximum number of publication failures
    if (resourcePublicationManager.hasMaxProcessFailures(resource)) {
      // once the limit is reached, only log once per day to avoid flooding the logs every interval
      if (shouldSkipExcessiveLogging(resource.getShortname(), today)) {
        LOG.debug("Skipping auto-publication for [{}] since it has exceeded the maximum number of failed publish attempts. " +
            "Please try to publish this resource individually to fix the problem(s)",
            resource.getTitleAndShortname());
        lastLoggedSkips.put(resource.getShortname(), today);
      }
      return false;
    }
    if (isWithinRetryCooldown(resource, now)) {
      // avoid logging every time for the duration of the cooldown
      if (shouldSkipExcessiveLogging(resource.getShortname(), today)) {
        // recently failed - wait before retrying instead of re-attempting on the next monitor cycle
        LOG.debug("Skipping auto-publication for [{}] since it failed recently; waiting before retrying",
            resource.getTitleAndShortname());
      }
      return false;
    }
    if (resource.getStatus() == PublicationStatus.DELETED) {
      LOG.debug("Skipping auto-publication for [{}] since it is deleted", resource.getTitleAndShortname());
      return false;
    }

    BigDecimal nextVersion = new BigDecimal(resource.getNextVersion().toPlainString());
    PublicationOptions options = PublicationOptions.builder()
        .skipPublicationIfNotChanged(resource.isSkipPublicationIfNotChanged())
        .skipPublicationIfRecordsDrop(resource.isSkipPublicationIfRecordsDrop())
        .notifyPublicationFailure(resource.isNotifyPublicationFailure())
        .recordsDropThreshold(resource.getRecordsDropThreshold())
        .build();
    LOG.debug("Monitor: {} v#{} due to be auto-published: {}",
        resource.getTitleAndShortname(), nextVersion.toPlainString(), next);
    publishSafely(resource, nextVersion, options);
    return true;
  }

  /**
   * Publishes the resource unattended, after the overview's rules. A refused or failed publication is counted,
   * the previous version is restored and the publisher is notified.
   */
  private void publishSafely(Resource resource, BigDecimal version, PublicationOptions options) {
    if (refusedByPublishingRules(resource, version)) {
      return;
    }
    try {
      // reset version change summary
      resource.setChangeSummary(null);
      resourcePublicationManager.publish(resource, version, null, options);
    } catch (PublicationException e) {
      if (PublicationException.TYPE.LOCKED == e.getType()) {
        LOG.error("Monitor: {} cannot be auto-published, because it is currently being published",
            resource.getTitleAndShortname());
      } else {
        // alert user publication failed
        LOG.error("Publishing version #{} of resource {} failed: {}",
            version.toPlainString(), resource.getTitleAndShortname(), e.getMessage());
        handleAutoPublicationFailure(resource, version, e.getMessage());
      }
    } catch (InvalidConfigException e) {
      // with this type of error, the version cannot be rolled back - just alert user it failed
      LOG.error("Publishing version #{} of resource {} failed: {}",
          version.toPlainString(), resource.getShortname(), e.getMessage(), e);
      sendPublicationFailureEmail(resource, version, e.getMessage());
    } catch (Exception e) {
      // counted as a failure, so it is retried after the retry delay rather than on every cycle
      LOG.error("Publishing version #{} of resource {} failed unexpectedly",
          version.toPlainString(), resource.getTitleAndShortname(), e);
      handleAutoPublicationFailure(resource, version,
          StringUtils.defaultIfBlank(e.getMessage(), e.getClass().getSimpleName()));
    }
  }

  /**
   * The overview's rules: what the overview wouldn't publish isn't auto-published either. A refused auto-publication
   * counts as a failed one and is notified about, so the publisher hears of it and it stops after the maximum number
   * of failures. Nothing was published, so nothing is restored.
   *
   * @return true if the resource can't be published
   */
  private boolean refusedByPublishingRules(Resource resource, BigDecimal version) {
    PublishingCheck check = publishingCheckService.check(resource, null);
    if (check.isCanPublish()) {
      return false;
    }
    // the overview's "Needs attention" lines
    String reason = check.getBlockers().stream()
        .map(blocker -> baseAction.getText(blocker.getShortKey()))
        .collect(Collectors.joining("; "));
    LOG.error("Publishing version #{} of resource {} refused: {}",
        version.toPlainString(), resource.getTitleAndShortname(), check.getBlockers());
    resourcePublicationManager.getProcessFailures()
        .computeIfAbsent(resource.getShortname(), k -> new CopyOnWriteArrayList<>())
        .add(new Date());
    resourcePublicationManager.recordFailedAttempt(resource.getShortname(), reason);
    sendPublicationFailureEmail(resource, version, reason);
    return true;
  }

  /**
   * Restores the previous version of a resource whose auto-publication failed, counts the failure and notifies about
   * it.
   */
  private void handleAutoPublicationFailure(Resource resource, BigDecimal version, String reason) {
    // keep track of how many failures on auto publication have happened, first, so the retry delay applies even if
    // restoring fails
    resourcePublicationManager.getProcessFailures()
        .computeIfAbsent(resource.getShortname(), k -> new CopyOnWriteArrayList<>())
        .add(new Date());
    // restore the previous version since publication was unsuccessful
    resourcePublicationManager.restoreVersion(resource, version, null);
    sendPublicationFailureEmail(resource, version, reason);
  }

  /**
   * Determines whether a resource failed to auto-publish too recently to be retried yet. This prevents the monitor
   * from re-attempting publication on every cycle right after a failure, since a failed auto-publication does not
   * always push the next publication date into the future.
   *
   * @param resource resource to check
   * @param now current time
   * @return true if the resource's most recent failure happened within the retry delay window
   */
  private boolean isWithinRetryCooldown(Resource resource, Date now) {
    Map<String, List<Date>> processFailures = resourcePublicationManager.getProcessFailures();
    if (processFailures.containsKey(resource.getShortname())) {
      List<Date> failures = processFailures.get(resource.getShortname());
      if (!failures.isEmpty()) {
        Date lastFailure = failures.get(failures.size() - 1);
        return now.getTime() - lastFailure.getTime() < RETRY_DELAY_MS;
      }
    }
    return false;
  }

  private boolean shouldSkipExcessiveLogging(String shortname, LocalDate today) {
    LocalDate last = lastLoggedSkips.put(shortname, today);
    return last == null || !last.equals(today);
  }

  private void sendPublicationFailureEmail(Resource resource, BigDecimal version, String reason) {
    if (resource.isNotifyPublicationFailure() && PublicationFailureEmailUtils.isConfigured(cfg)) {
      try {
        PublicationFailureEmailUtils.send(cfg, resource, version, reason);
      } catch (MessagingException e) {
        LOG.error("Failed to send publication failure email for resource {}", resource.getShortname(), e);
      }
    }
  }

  /**
   * Starts the publishing monitor, unless it is already running: the configuration is loaded again after setup.
   */
  public synchronized void start() {
    if (monitorThread != null && monitorThread.isAlive()) {
      return;
    }
    running.set(true);
    stopSignal = new CountDownLatch(1);
    monitorThread = new Thread(new QueueMonitor(stopSignal), "publishing-monitor");
    // never keeps the IPT from shutting down
    monitorThread.setDaemon(true);
    monitorThread.start();
    LOG.debug("The publishing monitor has started.");
  }

  /**
   * Stops the publishing monitor. Called when the IPT shuts down or is redeployed, before the publishing threads are
   * stopped: a cycle that is running (e.g. finishing or starting a publication) ends first.
   */
  public synchronized void stop() {
    running.set(false);
    stopSignal.countDown();
    if (monitorThread != null) {
      try {
        monitorThread.join(STOP_WAIT_MS);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      if (monitorThread.isAlive()) {
        LOG.warn("The publishing monitor is still running {} seconds after being stopped", STOP_WAIT_MS / 1000);
      }
      monitorThread = null;
    }
  }
}
