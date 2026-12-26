package games.strategy.triplea.delegate.battle;

import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.MockDelegateBridge.whenGetRandom;
import static games.strategy.triplea.delegate.MockDelegateBridge.withDiceValues;
import static games.strategy.triplea.delegate.battle.BattleSaves.loadSave;
import static games.strategy.triplea.delegate.battle.BattleSaves.newRecordingBridge;
import static games.strategy.triplea.delegate.battle.BattleSaves.readFromText;
import static games.strategy.triplea.delegate.battle.BattleSaves.readStepsFromText;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.battle.BattleSaves.Steps;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.Parameter;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Plays on from saves made during an air battle of two rounds: a Russian bomber that can choose
 * between two factories, escorted by two fighters, against two Italian fighters.
 *
 * <p>Two pairs of the anonymous steps of an air battle have equal {@code serialVersionUID}s. If the
 * steps of such a pair change places in the source, the save still opens, but each runs in place of
 * the other (see AGENTS.md next to the battle classes):
 *
 * <ul>
 *   <li>The step that lets the attacker retreat and the one that starts the next round. This shows
 *       in a save from the first round.
 *   <li>The step that sets up the raid and the one that ends the air battle. This shows only in a
 *       save from the last round, and only in the order of the events. That is why they include the
 *       questions to the players.
 * </ul>
 */
@ParameterizedClass
@EnumSource
class AirBattleSaveTest extends AbstractClientSettingTestCase {
  @Parameter private Steps steps;
  private final List<String> events = new ArrayList<>();

  @Test
  void playsOnFromSelectingTheInterceptors() throws Exception {
    final GameData gameData = loadSave("2026-12_minimap_air_battle_selecting_interceptors.tsvg");
    final IDelegateBridge bridge = newRecordingBridge(russians(gameData), events);
    whenGetRandom(bridge)
        .thenAnswer(withDiceValues(1, 6))
        .thenAnswer(withDiceValues(2, 6))
        .thenAnswer(withDiceValues(6))
        .thenAnswer(withDiceValues(6));

    fightAirBattle(gameData, bridge);

    assertThat(events)
        .containsExactly(
            "Select Air to Intercept?",
            "Russians attacks with 3 units heading to blue capitol",
            "Italians launches 2 interceptors out of blue capitol",
            "Attackers Fire,  : 1,6",
            "Shows casualties: Attackers Fire",
            "Defenders Fire,  : 2,6",
            "Russians: pick 1 of 3?",
            "Shows casualties: Defenders Fire",
            "1 fighter owned by the Russians lost in blue capitol",
            "1 fighter owned by the Italians lost in blue capitol",
            "Russians retreat?",
            "Italians retreat?",
            "Attackers Fire,  : 6",
            "Shows casualties: Attackers Fire",
            "Defenders Fire,  : 6",
            "Shows casualties: Defenders Fire",
            "What should the bomber bomb?",
            "Air Battle is over, the remaining bombers go on to their targets");
    assertBomberGoesOnToBombAndEachSideHasOneFighterLeft(gameData);
  }

  @Test
  void playsOnFromTheAttackersRollInTheFirstRound() throws Exception {
    final GameData gameData = loadSave("2026-12_minimap_air_battle_before_attackers_roll.tsvg");
    final IDelegateBridge bridge = newRecordingBridge(russians(gameData), events);
    whenGetRandom(bridge)
        .thenAnswer(withDiceValues(1, 6))
        .thenAnswer(withDiceValues(2, 6))
        .thenAnswer(withDiceValues(6))
        .thenAnswer(withDiceValues(6));

    fightAirBattle(gameData, bridge);

    assertThat(events)
        .containsExactly(
            "Attackers Fire,  : 1,6",
            "Shows casualties: Attackers Fire",
            "Defenders Fire,  : 2,6",
            "Russians: pick 1 of 3?",
            "Shows casualties: Defenders Fire",
            "1 fighter owned by the Russians lost in blue capitol",
            "1 fighter owned by the Italians lost in blue capitol",
            "Russians retreat?",
            "Italians retreat?",
            "Attackers Fire,  : 6",
            "Shows casualties: Attackers Fire",
            "Defenders Fire,  : 6",
            "Shows casualties: Defenders Fire",
            "What should the bomber bomb?",
            "Air Battle is over, the remaining bombers go on to their targets");
    assertBomberGoesOnToBombAndEachSideHasOneFighterLeft(gameData);
  }

  @Test
  void playsOnFromTheDefendersRollInTheLastRound() throws Exception {
    final GameData gameData = loadSave("2026-12_minimap_air_battle_before_defenders_roll.tsvg");
    final IDelegateBridge bridge = newRecordingBridge(russians(gameData), events);
    whenGetRandom(bridge).thenAnswer(withDiceValues(6));

    fightAirBattle(gameData, bridge);

    assertThat(events)
        .containsExactly(
            "Defenders Fire,  : 6",
            "Shows casualties: Defenders Fire",
            "What should the bomber bomb?",
            "Air Battle is over, the remaining bombers go on to their targets");
    assertBomberGoesOnToBombAndEachSideHasOneFighterLeft(gameData);
  }

  private void fightAirBattle(final GameData gameData, final IDelegateBridge bridge) {
    final BattleDelegate battleDelegate = gameData.getBattleDelegate();
    if (steps == Steps.FROM_TEXT) {
      readFromText(gameData);
    }
    battleDelegate.setDelegateBridgeAndPlayer(bridge);
    final Territory site = territory("blue capitol", gameData);
    if (steps == Steps.CREATED_AGAIN) {
      final AirBattle battle =
          (AirBattle) battleDelegate.getBattleTracker().getPendingBattle(site, BattleType.AIR_RAID);
      readStepsFromText(battle, battle.getStack(), battle::createStep);
    }
    battleDelegate.fightBattle(site, true, BattleType.AIR_RAID);
  }

  private static void assertBomberGoesOnToBombAndEachSideHasOneFighterLeft(
      final GameData gameData) {
    final Territory site = territory("blue capitol", gameData);
    assertThat(site.getMatches(Matches.unitIsOfType(fighter(gameData))))
        .extracting(fighter -> fighter.getOwner().getName())
        .containsExactlyInAnyOrder("Russians", "Italians");
    final BattleTracker battleTracker = gameData.getBattleDelegate().getBattleTracker();
    assertThat(battleTracker.getPendingBattle(site, BattleType.AIR_RAID)).isNull();
    assertThat(battleTracker.getPendingBattle(site, BattleType.BOMBING_RAID).getAttackingUnits())
        .extracting(unit -> unit.getType().getName())
        .containsExactly("bomber");
  }
}
