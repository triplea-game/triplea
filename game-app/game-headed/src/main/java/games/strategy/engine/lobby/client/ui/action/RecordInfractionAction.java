package games.strategy.engine.lobby.client.ui.action;

import feign.FeignException;
import games.strategy.engine.framework.I18n;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import javax.annotation.Nonnull;
import javax.swing.Action;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import lombok.Builder;
import lombok.extern.slf4j.Slf4j;
import org.triplea.http.client.lobby.moderator.PlayerSummary;
import org.triplea.http.client.lobby.moderator.RecordInfractionRequest;
import org.triplea.http.client.lobby.moderator.RecordInfractionRequest.RecordInfractionRequestBuilder;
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
  @Nonnull private final String playerName;

  /** Fetches the player's infractions and next penalties. */
  @Nonnull private final Supplier<PlayerSummary> playerLookup;

  /** Fills in who the infraction is about. */
  @Nonnull private final UnaryOperator<RecordInfractionRequestBuilder> playerIdentifier;

  @Nonnull private final Consumer<RecordInfractionRequest> requestSender;

  public Action toSwingAction() {
    return SwingAction.of(I18n.text("lobby.RecordInfractionAction.name"), () -> showDialog(""));
  }

  public void showDialog() {
    showDialog("");
  }

  private void showDialog(final String reason) {
    AsyncRunner.runAsync(
            () -> {
              final PlayerSummary player = playerLookup.get();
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
                requestSender.accept(
                    playerIdentifier
                        .apply(RecordInfractionRequest.builder())
                        .level(choice.level())
                        .reason(choice.reason())
                        .knownInfractionCount(choice.knownInfractionCount())
                        .build());
                SwingComponents.showDialog(
                    parent,
                    I18n.text("lobby.RecordInfractionAction.recorded"),
                    playerName + ": " + choice.penalty());
              } catch (final FeignException.Conflict e) {
                log.info("Infractions of {} have changed", playerName, e);
                SwingComponents.showDialog(
                    parent,
                    I18n.text("lobby.RecordInfractionAction.notRecorded.title"),
                    I18n.text("lobby.RecordInfractionAction.notRecorded.message", playerName));
                showDialog(choice.reason());
              }
            })
        .exceptionally(e -> log.error("Could not record an infraction of " + playerName, e));
  }
}
