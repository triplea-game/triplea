package org.triplea.debug;

import com.google.common.base.Strings;
import com.google.common.html.HtmlEscapers;
import games.strategy.engine.framework.I18n;
import games.strategy.triplea.UrlConstants;
import java.util.Optional;
import java.util.function.Function;
import org.triplea.swing.JEditorPaneWithClickableLinks;

/** Converts a 'LogRecord' to the text that we display to a user in an alert pop-up. */
class ErrorMessageFormatter implements Function<LoggerRecord, String> {
  @Override
  public String apply(final LoggerRecord logRecord) {
    final String result =
        "<html>"
            + KnownCause.find(logRecord)
                .map(cause -> format(cause, logRecord))
                .orElseGet(() -> format(logRecord))
            + (!KnownCause.canBeUploaded(logRecord)
                ? "<br><br>"
                    + I18n.text(
                        "lobby.ErrorMessageFormatter.frequentProblem",
                        JEditorPaneWithClickableLinks.toLink(
                            I18n.text("lobby.ErrorMessageFormatter.reportLink") + " ",
                            UrlConstants.GITHUB_ISSUES))
                : "")
            + "</html>";

    return result.replaceAll("\n", "<br/>");
  }

  /**
   * Says what is wrong, what failed because of it, and how to fix it. The message of the exception
   * is included because it may be the only text that names the file or the server.
   */
  private static String format(final KnownCause knownCause, final LoggerRecord logRecord) {
    final String logMessage = Strings.nullToEmpty(logRecord.getLogMessage());
    final String exceptionMessage =
        logRecord.getExceptions().stream()
            .filter(knownCause::matches)
            .map(ExceptionDetails::getExceptionMessage)
            .filter(message -> message != null && !logMessage.contains(message))
            .findFirst()
            .orElse("");
    return "<b>"
        + escape(knownCause.getTitle())
        + "</b>"
        + (logMessage.isEmpty() ? "" : "\n\n" + escape(logMessage))
        + (exceptionMessage.isEmpty() ? "" : "\n\n" + escape(exceptionMessage))
        + "\n\n"
        + escape(I18n.text("lobby.ErrorMessageFormatter.toFix", knownCause.getHowToFix()));
  }

  /**
   * Creates a message based on a log record with this format:
   *
   * <pre>
   *   {log message}
   *   {exception 1 class name}: {exception 1 message}
   *   {exception 2 class name}: {exception 2 message}
   *   {exception 3 class name}: {exception 3 message}
   * </pre>
   *
   * We will not print an exception message line if the message is the same as the logger message.
   * We will also only print up to 3 additional exception messages. The messages are plain text, in
   * which a line break is the only formatting.
   *
   * <p>There are five ways we will hit our logging handler:
   *
   * <pre>
   * (1) uncaught exception with no message, eg: {@code throw new NullPointerException()}
   * (2) uncaught exception with a message, eg:  {@code throw new NullPointerException("message")}
   * (3) logging an error message, eg: {@code log.error("message")}
   * (4) logging an error message with exception that has no message, eg:
   * {@code log.error("message", new NullPointerException())}
   * (5) logging an error message with exception that has a message, eg:
   * {@code log.error("log-message", new NullPointerException("exception message"))}
   * </pre>
   */
  private static String format(final LoggerRecord logRecord) {
    StringBuilder errorMessage = new StringBuilder();

    // If there is no log message, or if the log message matches the error message
    // of the first exception, then our error message header will be 'unexpected error'.
    // Otherwise the error header is the (unique and non-null) log message.
    if (logRecord.getLogMessage() == null
        || (!logRecord.getExceptions().isEmpty()
            && logRecord
                .getLogMessage()
                .equals(logRecord.getExceptions().get(0).getExceptionMessage()))) {
      errorMessage
          .append("<b>")
          .append(I18n.text("lobby.ErrorMessageFormatter.unexpectedError"))
          .append("</b>");
    } else {
      errorMessage.append("<b>").append(escape(logRecord.getLogMessage())).append("</b>");
    }

    // Print nested exceptions
    for (int i = 0; i < logRecord.getExceptions().size() && i < 3; i++) {
      ExceptionDetails exceptionDetails = logRecord.getExceptions().get(i);

      errorMessage
          .append("\n\n")
          .append(escape(formatExceptionClassName(exceptionDetails.getExceptionClassName())));

      Optional.ofNullable(exceptionDetails.getExceptionMessage())
          .ifPresent(
              exceptionMessage -> errorMessage.append(": ").append(escape(exceptionMessage)));
    }

    return errorMessage.toString();
  }

  private static String escape(final String text) {
    return HtmlEscapers.htmlEscaper().escape(text);
  }

  /**
   * Remove package names from a class name, eg: 'java.lang.RuntimeExcception' -> 'RuntimeException'
   */
  private static String formatExceptionClassName(String className) {
    return className.contains(".")
        ? className.substring(className.lastIndexOf('.') + 1)
        : className;
  }
}
