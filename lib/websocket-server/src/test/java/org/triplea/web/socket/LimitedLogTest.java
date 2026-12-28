package org.triplea.web.socket;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

class LimitedLogTest {
  private final Logger logger = (Logger) LoggerFactory.getLogger(LimitedLogTest.class);
  private final ListAppender<ILoggingEvent> logged = new ListAppender<>();
  private final AtomicLong nanoTime = new AtomicLong();
  private final LimitedLog log = new LimitedLog(logger, nanoTime::get);

  @BeforeEach
  void setUp() {
    logged.start();
    logger.addAppender(logged);
  }

  @AfterEach
  void tearDown() {
    logger.detachAppender(logged);
  }

  @Test
  @DisplayName("Logs 60 lines a minute, and then says how many it left out")
  void limit() {
    for (int i = 1; i <= 1000; i++) {
      log.info("Line {}", i);
    }
    assertThat(logged.list).hasSize(60);
    assertThat(logged.list.get(59).getFormattedMessage()).isEqualTo("Line 60");

    nanoTime.addAndGet(Duration.ofMinutes(1).toNanos());
    log.info("Line {}", 1001);
    log.info("Line {}", 1002);

    assertThat(logged.list.subList(60, logged.list.size()))
        .extracting(ILoggingEvent::getFormattedMessage)
        .containsExactly("Left out 940 lines about clients", "Line 1001", "Line 1002");
  }

  @Test
  @DisplayName("Errors are limited too, because each can have a long stack trace")
  void errors() {
    for (int i = 1; i <= 1000; i++) {
      log.error("Failed", new IllegalStateException());
    }

    assertThat(logged.list).hasSize(60);
    assertThat(logged.list.getFirst().getLevel()).isEqualTo(Level.ERROR);
    assertThat(logged.list.getFirst().getThrowableProxy()).isNotNull();
  }

  @Test
  @DisplayName("A client's text is cut short, and stays on one line")
  void longText() {
    log.info("Got: {}", "a\nb".repeat(1_000_000));

    assertThat(logged.list.getFirst().getFormattedMessage())
        .startsWith("Got: a ba ba b")
        .doesNotContain("\n")
        .hasSizeLessThan(600);
  }
}
