package games.strategy.engine.chat;

import com.google.common.annotations.VisibleForTesting;
import feign.FeignException;
import games.strategy.net.IServerMessenger;
import games.strategy.triplea.settings.ClientSetting;
import java.awt.Component;
import java.util.List;
import java.util.stream.Collectors;
import javax.swing.Action;
import javax.swing.JOptionPane;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.triplea.http.client.lobby.report.PlayerReportClient;
import org.triplea.http.client.lobby.report.ReportPlayerRequest;
import org.triplea.java.StringUtils;
import org.triplea.java.concurrency.AsyncRunner;
import org.triplea.swing.SwingAction;
import org.triplea.swing.SwingComponents;

/** Sends the moderators of the lobby a reason and the last lines of the chat. */
@AllArgsConstructor
@Slf4j
class ReportPlayerAction {
  private static final int CHAT_LINES = 20;

  private final Component parent;
  private final Chat chat;
  private final String playerName;

  Action toSwingAction() {
    return SwingAction.of("Report " + playerName + "...", e -> askForReason());
  }

  private void askForReason() {
    final String reason =
        JOptionPane.showInputDialog(
            JOptionPane.getFrameForComponent(parent),
            "What did "
                + playerName
                + " do? The moderators of the lobby get this\n"
                + "and the last "
                + CHAT_LINES
                + " lines of this chat.",
            "Report " + playerName,
            JOptionPane.PLAIN_MESSAGE);
    if (reason != null && !reason.isBlank()) {
      AsyncRunner.runAsync(() -> send(buildReport(chat, playerName, reason.strip())))
          .exceptionally(e -> log.error("Could not report " + playerName, e));
    }
  }

  private void send(final ReportPlayerRequest report) {
    try {
      PlayerReportClient.newClient(ClientSetting.lobbyUri.getValueOrThrow()).reportPlayer(report);
      SwingComponents.showDialog(
          parent, "Report Sent", "Thank you. A moderator will look at your report.");
    } catch (final FeignException.TooManyRequests e) {
      log.info("Report refused", e);
      SwingComponents.showDialog(
          parent, "Report Not Sent", "You have sent too many reports today. Try again tomorrow.");
    }
  }

  @VisibleForTesting
  static ReportPlayerRequest buildReport(
      final Chat chat, final String playerName, final String reason) {
    final List<ChatMessage> messages = List.copyOf(chat.getChatHistory());
    return ReportPlayerRequest.builder()
        .reporterName(IServerMessenger.getRealName(chat.getLocalUserName().getValue()))
        .reportedName(IServerMessenger.getRealName(playerName))
        .reason(StringUtils.truncate(reason, ReportPlayerRequest.MAX_REASON_LENGTH))
        .chat(
            messages.stream()
                .skip(Math.max(0, messages.size() - CHAT_LINES))
                .map(message -> message.getFrom() + ": " + truncate(message.getMessage()))
                .collect(Collectors.joining("\n")))
        .build();
  }

  /** As long as the chat window shows it. */
  private static String truncate(final String message) {
    return StringUtils.truncate(message, 200);
  }
}
