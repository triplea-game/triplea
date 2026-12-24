package games.strategy.triplea.ui.history;

import static games.strategy.triplea.ui.history.HistoryLog.parseHitDifferentialKeyFromDiceRollMessage;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.history.EventChild;
import games.strategy.engine.history.HistoryNode;
import games.strategy.engine.history.HistoryWriter;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

final class HistoryLogTest {
  @Nested
  final class ParseHitDifferentialKeyFromDiceRollMessageTest {
    @Test
    void shouldReturnPlayerNameAndRegularDiceTypeWhenMessageContainsRegularDiceRoll() {
      assertThat(
              parseHitDifferentialKeyFromDiceRollMessage(
                  "Russians roll dice for 1 fighter in Karelia S.S.R., round 3 :"))
          .as("player name with only word characters")
          .isEqualTo("Russians regular");
      assertThat(
              parseHitDifferentialKeyFromDiceRollMessage(
                  "West Germans roll dice for 1 fighter in Germany, round 2 :"))
          .as("player name with spaces")
          .isEqualTo("West Germans regular");
    }

    @Test
    void shouldReturnPlayerNameAndAaDiceTypeWhenMessageContainsAaDiceRoll() {
      assertThat(
              parseHitDifferentialKeyFromDiceRollMessage(
                  "Russians roll AA dice in Karelia S.S.R. :"))
          .as("player name and dice type with only word characters")
          .isEqualTo("Russians AA");
      assertThat(
              parseHitDifferentialKeyFromDiceRollMessage("West Germans roll AA dice in Germany :"))
          .as("player name with spaces")
          .isEqualTo("West Germans AA");
      assertThat(
              parseHitDifferentialKeyFromDiceRollMessage(
                  "West Germans roll A.A. dice in Germany :"))
          .as("dice type with non-word characters")
          .isEqualTo("West Germans A.A.");
    }

    @Test
    void shouldReturnMessageWithoutTrailingColonWhenMessageDoesNotContainDiceRoll() {
      assertThat(parseHitDifferentialKeyFromDiceRollMessage("AA fire in Karelia S.S.R."))
          .as("message without trailing colon")
          .isEqualTo("AA fire in Karelia S.S.R.");
      assertThat(parseHitDifferentialKeyFromDiceRollMessage("AA fire in Karelia S.S.R. :"))
          .as("message with trailing colon")
          .isEqualTo("AA fire in Karelia S.S.R.");
    }
  }

  @Nested
  final class GetPlayerIdTest {
    private final GameData gameData = new GameData();
    private final GamePlayer germans = new GamePlayer("Germans", gameData);
    private final GamePlayer russians = new GamePlayer("Russians", gameData);
    private final HistoryWriter historyWriter = gameData.getHistory().getHistoryWriter();

    @Test
    void lineInsideBattleBelongsToPlayerOfEnclosingStep() {
      // Round 1 > Russians' Combat > Battle in Belorussia > 1 infantry lost
      historyWriter.startNextRound(1);
      historyWriter.startNextStep("russiansBattle", "battle", russians, "Combat");
      historyWriter.startEvent("Battle in Belorussia");
      historyWriter.addChildToEvent(new EventChild("1 infantry lost in Belorussia", null));
      final HistoryNode battleLine = gameData.getHistory().getLastNode();

      assertThat(HistoryLog.getPlayerId(battleLine)).contains(russians);
    }

    @Test
    void stepWithoutPlayerHasNoPlayerInsteadOfFailing() {
      // Round 1 > Initializing Delegates (no player) > Germans' Purchase Units
      historyWriter.startNextRound(1);
      historyWriter.startNextStep("initDelegates", "initDelegate", null, "Initializing Delegates");
      final HistoryNode initializingDelegates = gameData.getHistory().getLastNode();
      historyWriter.startEvent("Delegates initialized");
      historyWriter.startNextStep("germansPurchase", "purchase", germans, "Purchase Units");
      historyWriter.startEvent("Germans buy 1 infantry");

      assertThat(HistoryLog.getPlayerId(initializingDelegates)).isEmpty();
    }

    @Test
    void stepWithPlayerBelongsToThatPlayer() {
      historyWriter.startNextRound(1);
      historyWriter.startNextStep("germansPurchase", "purchase", germans, "Purchase Units");
      final HistoryNode germanPurchase = gameData.getHistory().getLastNode();
      historyWriter.startEvent("Germans buy 1 infantry");

      assertThat(HistoryLog.getPlayerId(germanPurchase)).contains(germans);
    }
  }
}
