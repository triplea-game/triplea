package org.triplea.debug;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;

import games.strategy.triplea.UrlConstants;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.triplea.swing.JEditorPaneWithClickableLinks;

@ExtendWith(MockitoExtension.class)
class ErrorMessageFormatterTest {

  private static final String LOG_MESSAGE = "Pants travel with power at the stormy madagascar!";

  @Mock private LoggerRecord logRecord;

  private final Function<LoggerRecord, String> errorMessageFormatter = new ErrorMessageFormatter();

  @Test
  void logMessageOnly() {
    lenient().when(logRecord.getLogMessage()).thenReturn(LOG_MESSAGE);
    lenient().when(logRecord.isError()).thenReturn(true);
    lenient().when(logRecord.getExceptions()).thenReturn(List.of());

    final String result = errorMessageFormatter.apply(logRecord);

    assertThat(result).isEqualTo("<html><b>" + LOG_MESSAGE + "</b></html>");
  }

  @Test
  void exceptionOnlyWithNoMessage() {
    lenient().when(logRecord.getLogMessage()).thenReturn(null);
    lenient().when(logRecord.isError()).thenReturn(true);
    lenient()
        .when(logRecord.getExceptions())
        .thenReturn(
            List.of(
                ExceptionDetails.builder()
                    .exceptionClassName("java.lang.NullPointerException")
                    .exceptionMessage(null)
                    .build()));

    final String result = errorMessageFormatter.apply(logRecord);

    assertThat(result)
        .isEqualTo(
            "<html><b>"
                + ErrorMessageFormatter.UNEXPECTED_ERROR_TEXT
                + "</b><br/><br/>NullPointerException</html>");
  }

  @Test
  void bothMessageAndExceptionWithExceptionMessage() {
    lenient().when(logRecord.getLogMessage()).thenReturn(LOG_MESSAGE);
    lenient().when(logRecord.isError()).thenReturn(true);
    lenient()
        .when(logRecord.getExceptions())
        .thenReturn(
            List.of(
                ExceptionDetails.builder()
                    .exceptionMessage("message from exception222")
                    .exceptionClassName("NullPointerException222")
                    .build()));

    final String result = errorMessageFormatter.apply(logRecord);

    assertThat(result)
        .isEqualTo(
            "<html><b>"
                + LOG_MESSAGE
                + "</b><br/><br/>NullPointerException222: message from exception222</html>");
  }

  @Test
  void duplicatLogMessageIsHandledAsUnknownError() {
    lenient().when(logRecord.getLogMessage()).thenReturn(LOG_MESSAGE);
    lenient().when(logRecord.isError()).thenReturn(true);
    lenient()
        .when(logRecord.getExceptions())
        .thenReturn(
            List.of(
                ExceptionDetails.builder()
                    .exceptionClassName("java.lang.exceptionClass")
                    .exceptionMessage(LOG_MESSAGE)
                    .build()));

    final String result = errorMessageFormatter.apply(logRecord);

    assertThat(result)
        .as(
            "exception has a duplicate message as the log statement, this indicates the"
                + "log message was derived from the exception and we are looking "
                + "at an uncaught exception.")
        .isEqualTo(
            "<html><b>"
                + ErrorMessageFormatter.UNEXPECTED_ERROR_TEXT
                + "</b><br/><br/>exceptionClass: "
                + LOG_MESSAGE
                + "</html>");
  }

  @Test
  void messageAndExceptionWithoutExceptionMessage() {
    lenient().when(logRecord.getLogMessage()).thenReturn(LOG_MESSAGE);
    lenient().when(logRecord.isError()).thenReturn(true);
    lenient()
        .when(logRecord.getExceptions())
        .thenReturn(
            List.of(
                ExceptionDetails.builder().exceptionClassName("NullPointerException4444").build()));

    final String result = errorMessageFormatter.apply(logRecord);

    assertThat(result)
        .isEqualTo("<html><b>" + LOG_MESSAGE + "</b><br/><br/>NullPointerException4444</html>");
  }

  @Test
  void textsAreShownAsTheyAre() throws Exception {
    lenient().when(logRecord.getLogMessage()).thenReturn("Expected <b> & found nothing");
    lenient().when(logRecord.isError()).thenReturn(true);
    lenient()
        .when(logRecord.getExceptions())
        .thenReturn(
            List.of(
                ExceptionDetails.builder()
                    .exceptionClassName("java.io.IOException")
                    .exceptionMessage("No such file: <map>.zip")
                    .build()));

    final var errorMessagePane =
        new JEditorPaneWithClickableLinks(errorMessageFormatter.apply(logRecord));

    assertThat(
            errorMessagePane.getDocument().getText(0, errorMessagePane.getDocument().getLength()))
        .contains("Expected <b> & found nothing")
        .contains("IOException: No such file: <map>.zip");
  }

  @Test
  void warningLevelAppendsBugReportLink() {
    lenient().when(logRecord.getLogMessage()).thenReturn(LOG_MESSAGE);
    lenient().when(logRecord.isError()).thenReturn(false);
    lenient().when(logRecord.isWarning()).thenReturn(true);
    lenient()
        .when(logRecord.getExceptions())
        .thenReturn(
            List.of(
                ExceptionDetails.builder().exceptionClassName("NullPointerException6").build()));

    final String result = errorMessageFormatter.apply(logRecord);

    assertThat(result).contains(UrlConstants.GITHUB_ISSUES);
  }

  @Test
  void knownCauseShowsHowToFixIt() {
    givenError(LOG_MESSAGE, "java.io.IOException", "No space left on device");

    final String result = errorMessageFormatter.apply(logRecord);

    assertThat(result)
        .startsWith(
            "<html><b>Your disk is full</b><br/><br/>"
                + LOG_MESSAGE
                + "<br/><br/>No space left on device<br/><br/>To fix it: ")
        .contains(UrlConstants.GITHUB_ISSUES)
        .doesNotContain("IOException");
  }

  @Test
  void knownCauseOfUncaughtExceptionShowsItsMessageOnce() {
    givenError("/maps/map.yml", "java.nio.file.AccessDeniedException", "/maps/map.yml");

    final String result = errorMessageFormatter.apply(logRecord);

    assertThat(result).containsOnlyOnce("<br/><br/>/maps/map.yml<br/><br/>To fix it: ");
  }

  @Test
  void knownCauseThatMayBeBugIsReportedWithTheButtonInsteadOfTheLink() {
    givenError(LOG_MESSAGE, "java.lang.OutOfMemoryError", "Java heap space");

    final String result = errorMessageFormatter.apply(logRecord);

    assertThat(KnownCause.canBeUploaded(logRecord)).isTrue();
    assertThat(result).contains("To fix it: ").doesNotContain(UrlConstants.GITHUB_ISSUES);
  }

  @Test
  void warningIsNotExplainedAgain() {
    lenient().when(logRecord.getLogMessage()).thenReturn("Check your internet connection.");
    lenient().when(logRecord.isWarning()).thenReturn(true);
    lenient()
        .when(logRecord.getExceptions())
        .thenReturn(
            List.of(
                ExceptionDetails.builder()
                    .exceptionClassName("java.net.UnknownHostException")
                    .exceptionMessage("github.com")
                    .build()));

    final String result = errorMessageFormatter.apply(logRecord);

    assertThat(result)
        .startsWith("<html><b>Check your internet connection.</b>")
        .doesNotContain("To fix it: ");
  }

  private void givenError(
      final String logMessage, final String exceptionClassName, final String exceptionMessage) {
    lenient().when(logRecord.getLogMessage()).thenReturn(logMessage);
    lenient().when(logRecord.isError()).thenReturn(true);
    lenient()
        .when(logRecord.getExceptions())
        .thenReturn(
            List.of(
                ExceptionDetails.builder()
                    .exceptionClassName(exceptionClassName)
                    .exceptionMessage(exceptionMessage)
                    .build()));
  }
}
