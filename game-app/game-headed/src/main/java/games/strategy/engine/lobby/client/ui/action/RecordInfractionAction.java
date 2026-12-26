package games.strategy.engine.lobby.client.ui.action;

import feign.FeignException;
import javax.annotation.Nonnull;
import javax.swing.Action;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import lombok.Builder;
import lombok.extern.slf4j.Slf4j;
import org.triplea.domain.data.PlayerChatId;
import org.triplea.http.client.lobby.moderator.PlayerSummary;
import org.triplea.http.client.lobby.moderator.RecordInfractionRequest;
import org.triplea.http.client.web.socket.client.connections.PlayerToLobbyConnection;
import org.triplea.java.concurrency.AsyncRunner;
import org.triplea.swing.SwingAction;
import org.triplea.swing.SwingComponents;

/**
 * Lets a moderator say what a player did and how bad it was. The lobby server decides the penalty,
 * the moderator sees it before confirming.
 */
@Builder
@Slf4j
public class RecordInfractionAction {
  @Nonnull private final JFrame parent;
  @Nonnull private final PlayerToLobbyConnection playerToLobbyConnection;
  @Nonnull private final PlayerChatId playerChatId;
  @Nonnull private final String playerName;

  public Action toSwingAction() {
    return SwingAction.of("Record Infraction", () -> showDialog(""));
  }

  private void showDialog(final String reason) {
    AsyncRunner.runAsync(
            () -> {
              final PlayerSummary player =
                  playerToLobbyConnection.fetchPlayerInformation(playerChatId);
              SwingUtilities.invokeLater(
                  () ->
                      new RecordInfractionDialog(playerName, player, reason, this::record)
                          .show(parent));
            })
        .exceptionally(
            e -> log.error("Could not load the earlier infractions of " + playerName, e));
  }

  private void record(final RecordInfractionDialog.Choice choice) {
    AsyncRunner.runAsync(
            () -> {
              try {
                playerToLobbyConnection.recordInfraction(
                    RecordInfractionRequest.builder()
                        .playerChatId(playerChatId.getValue())
                        .level(choice.level())
                        .reason(choice.reason())
                        .knownInfractionCount(choice.knownInfractionCount())
                        .build());
                SwingComponents.showDialog(
                    parent, "Infraction Recorded", playerName + ": " + choice.penalty());
              } catch (final FeignException.Conflict e) {
                log.info("Infractions of {} have changed", playerName, e);
                SwingComponents.showDialog(
                    parent,
                    "Infraction Not Recorded",
                    "Another moderator has just changed the record of "
                        + playerName
                        + ".\nPlease check whether yours is still needed.");
                showDialog(choice.reason());
              }
            })
        .exceptionally(e -> log.error("Could not record an infraction of " + playerName, e));
  }
}
