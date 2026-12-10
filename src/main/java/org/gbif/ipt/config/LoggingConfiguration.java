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

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.Appender;
import org.apache.logging.log4j.core.Layout;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.ConsoleAppender;
import org.apache.logging.log4j.core.appender.RollingFileAppender;
import org.apache.logging.log4j.core.appender.rolling.CompositeTriggeringPolicy;
import org.apache.logging.log4j.core.appender.rolling.DefaultRolloverStrategy;
import org.apache.logging.log4j.core.appender.rolling.OnStartupTriggeringPolicy;
import org.apache.logging.log4j.core.appender.rolling.SizeBasedTriggeringPolicy;
import org.apache.logging.log4j.core.config.ConfigurationSource;
import org.apache.logging.log4j.core.config.xml.XmlConfiguration;
import org.apache.logging.log4j.core.layout.PatternLayout;

/**
 * Set up RollingFileAppenders in the data directory, once it is known (console only before that):
 * <ul>
 *   <li>debug.log: everything the loggers of log4j2.xml or log4j2-production.xml let through</li>
 *   <li>admin.log: warnings and errors only, from the IPT and the libraries it uses alike; the Logs page shows it</li>
 * </ul>
 * With the environment variable IPT_LOG_CONSOLE=true (set in the Docker image) the same messages also go to the
 * console, in production too, so a container runtime collects the log. log4j2.xml has its own console appender already.
 */
public class LoggingConfiguration extends XmlConfiguration {
  public static String logDirectory = "";

  /**
   * Environment variable that, set to true, sends the log to the console (standard output) as well.
   */
  public static final String CONSOLE_ENV_VAR = "IPT_LOG_CONSOLE";

  /**
   * One line per message: "LEVEL yyyy-MM-dd HH:mm:ss [logger] - message", followed by the stack trace, if any.
   * Line breaks in the message are written as \r and \n, so a value from a request can't start a line that looks like
   * another message (the Logs page and js/logs.js split the log at lines that start this way).
   */
  public static final String PATTERN = "%-5p %d{yyyy-MM-dd HH:mm:ss} [%c] - %enc{%m}{CRLF}%n";

  public LoggingConfiguration(final LoggerContext loggerContext, final ConfigurationSource configSource) {
    super(loggerContext, configSource);
  }

  @Override
  protected void doConfigure() {
    super.doConfigure();

    final Layout<?> layout = PatternLayout.newBuilder()
        .setConfiguration(this)
        .setPattern(PATTERN)
        .build();

    if (Boolean.parseBoolean(System.getenv(CONSOLE_ENV_VAR)) && !hasConsoleAppender()) {
      final Appender console = ConsoleAppender.newBuilder()
          .setConfiguration(this)
          .setName("ENVCONSOLE")
          .setLayout(layout)
          .setTarget(ConsoleAppender.Target.SYSTEM_OUT)
          .build();
      console.start();
      addAppender(console);
      getRootLogger().addAppender(console, null, null);
    }

    // no file logs until the data directory is known, otherwise they land in the working directory
    if (logDirectory.isEmpty()) {
      return;
    }

    getRootLogger().addAppender(rollingFile("LOGFILE", "debug.log", layout), null, null);
    getRootLogger().addAppender(rollingFile("ADMINFILE", "admin.log", layout), Level.WARN, null);
  }

  /**
   * Whether the XML configuration (log4j2.xml) has a console appender already.
   */
  private boolean hasConsoleAppender() {
    return getAppenders().values().stream().anyMatch(a -> a instanceof ConsoleAppender);
  }

  /**
   * A started log file in the log directory, that rolls over to name.1, name.2 etc. (the highest is the newest) when
   * the JVM starts, not on a redeploy, and when it reaches 10 MB.
   */
  private Appender rollingFile(String appenderName, String fileName, Layout<?> layout) {
    final Appender appender = RollingFileAppender.newBuilder()
        .setConfiguration(this)
        .setName(appenderName)
        .setLayout(layout)
        .setFileName(logDirectory + fileName)
        .setFilePattern(logDirectory + fileName + ".%i")
        .setPolicy(CompositeTriggeringPolicy.createPolicy(
            OnStartupTriggeringPolicy.createPolicy(1),
            SizeBasedTriggeringPolicy.createPolicy("10MB")))
        .setStrategy(DefaultRolloverStrategy.newBuilder().setConfig(this).build())
        .build();
    appender.start();
    addAppender(appender);
    return appender;
  }
}
