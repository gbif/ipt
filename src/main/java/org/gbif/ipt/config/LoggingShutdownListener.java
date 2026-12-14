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

import jakarta.servlet.ServletContextEvent;
import jakarta.servlet.ServletContextListener;

import org.apache.logging.log4j.LogManager;

/**
 * Stops Log4j when the IPT stops, closing the log files.
 * <p>
 * In a web application Log4j doesn't stop itself with the JVM, and the IPT doesn't use log4j-jakarta-web, so without
 * this an undeployed or redeployed IPT leaves its log files open and its classes in memory. First listener in web.xml,
 * so it is called last on shutdown, after Spring has stopped the background work that still logs.
 */
public class LoggingShutdownListener implements ServletContextListener {

  @Override
  public void contextDestroyed(ServletContextEvent sce) {
    LogManager.shutdown();
  }
}
