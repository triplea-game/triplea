package org.triplea.report;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.io.IOException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

class ReportTest {
  /** Only gets what is logged in the name of this class. */
  private final Logger logger = (Logger) LoggerFactory.getLogger(ReportTest.class);

  private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

  @BeforeEach
  void startAppender() {
    appender.start();
    logger.addAppender(appender);
  }

  @AfterEach
  void removeAppender() {
    logger.detachAppender(appender);
  }

  @Test
  void failedIsAnErrorWithItsCause() {
    Report.failed("save the game", new IOException("disk"));

    assertLogged(Level.ERROR, "Failed to save the game");
    assertThat(appender.list.getFirst().getThrowableProxy().getMessage()).isEqualTo("disk");
  }

  @Test
  void bugIsAnError() {
    Report.bug("No step node found");

    assertLogged(Level.ERROR, "No step node found");
  }

  @Test
  void tellPlayerIsAWarningThatSaysHowToFixIt() {
    Report.tellPlayer("Port 3300 is in use.", "Close other TripleA games.");

    assertLogged(Level.WARN, "Port 3300 is in use.\n\nClose other TripleA games.");
  }

  @Test
  void logIsNotShownToThePlayer() {
    Report.log("Extracting {} to {}", "map.zip", "maps");

    assertLogged(Level.INFO, "Extracting map.zip to maps");
  }

  private void assertLogged(final Level level, final String message) {
    assertThat(appender.list).hasSize(1);
    assertThat(appender.list.getFirst().getLevel()).isEqualTo(level);
    assertThat(appender.list.getFirst().getFormattedMessage()).isEqualTo(message);
  }
}
