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

import org.gbif.ipt.model.Extension;
import org.gbif.ipt.service.admin.ExtensionManager;
import org.gbif.ipt.service.registry.RegistryManager;

import jakarta.inject.Inject;
import java.util.Date;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Makes sure IPT is aware of any recent updates to the extensions.
 */
public class ExtensionMonitor {

  // 24h interval
  public static final int MONITOR_INTERVAL_MS = 86_400_000;
  private static final Logger LOG = LogManager.getLogger(ExtensionMonitor.class);
  private final AtomicBoolean running = new AtomicBoolean();
  // released by stop(), ends the wait between checks
  private CountDownLatch stopSignal = new CountDownLatch(1);
  private Thread monitorThread;
  private final ExtensionManager extensionManager;
  private final RegistryManager registryManager;

  @Inject
  public ExtensionMonitor(ExtensionManager extensionManager, RegistryManager registryManager) {
    this.extensionManager = extensionManager;
    this.registryManager = registryManager;
  }

  class QueueMonitor implements Runnable {

    private final CountDownLatch stop;

    QueueMonitor(CountDownLatch stop) {
      this.stop = stop;
    }

    @Override
    public void run() {
      while (running.get()) {
        checkSafely();
        try {
          // poll once every 'interval' millisecond, or end at once when stop() is called
          if (stop.await(MONITOR_INTERVAL_MS, TimeUnit.MILLISECONDS)) {
            break;
          }
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          break;
        }
      }
      LOG.debug("The extension monitor has stopped.");
    }
  }

  /**
   * Runs one check. Errors (e.g. the GBIF Registry can't be reached) are logged, so the monitor keeps running and
   * checks again after the interval.
   */
  void checkSafely() {
    try {
      checkOnce();
    } catch (Exception e) {
      LOG.warn("Checking for newer versions of the installed extensions failed, trying again in 24 hours: {}",
          e.getMessage(), e);
    }
  }

  /**
   * Marks installed extensions that have a newer version in the GBIF Registry as not latest.
   */
  void checkOnce() {
    List<Extension> installedExtensions = extensionManager.list();
    List<Extension> registeredExtensions = registryManager.getLatestExtensions();

    for (Extension extension : installedExtensions) {
      for (Extension rExtension : registeredExtensions) {
        // check if registered extension is latest, and if it is, try to use it in comparison
        if (extension.getRowType().equalsIgnoreCase(rExtension.getRowType())) {
          Date installedExtensionIssuedDate = extension.getIssued();
          Date latestExtensionIssuedDate = rExtension.getIssued();
          if (installedExtensionIssuedDate == null && latestExtensionIssuedDate != null) {
            extension.setLatest(false);
          } else if (latestExtensionIssuedDate != null && latestExtensionIssuedDate.compareTo(installedExtensionIssuedDate) > 0) {
            extension.setLatest(false);
          }
          break;
        }
      }
    }
  }

  /**
   * Starts the extension monitor, unless it is already running: the configuration is loaded again after setup.
   */
  public synchronized void start() {
    if (monitorThread != null && monitorThread.isAlive()) {
      return;
    }
    running.set(true);
    stopSignal = new CountDownLatch(1);
    monitorThread = new Thread(new QueueMonitor(stopSignal), "extension-monitor");
    // never keeps the IPT from shutting down
    monitorThread.setDaemon(true);
    monitorThread.start();
    LOG.debug("The extension monitor has started.");
  }

  /**
   * Stops the extension monitor. Called when the IPT shuts down or is redeployed.
   */
  public synchronized void stop() {
    running.set(false);
    stopSignal.countDown();
    monitorThread = null;
  }
}
