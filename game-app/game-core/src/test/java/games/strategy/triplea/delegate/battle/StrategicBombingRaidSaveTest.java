package games.strategy.triplea.delegate.battle;

import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static games.strategy.triplea.delegate.MockDelegateBridge.whenGetRandom;
import static games.strategy.triplea.delegate.MockDelegateBridge.withDiceValues;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.display.IDisplay;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.history.IDelegateHistoryWriter;
import games.strategy.triplea.Constants;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Plays on from saves made in the middle of a raid by three British bombers on Germany.
 *
 * <p>How a save finds the steps still to run is explained in AGENTS.md next to the battle classes.
 * A renamed variable goes unnoticed until the step runs without its value, and then may only change
 * the text that players see. That is why these tests play the raid to its end and compare what it
 * shows.
 */
class StrategicBombingRaidSaveTest extends AbstractClientSettingTestCase {
  private final List<String> events = new ArrayList<>();

  @Test
  void playsOnFromTheAaRoll() throws Exception {
    final GameData gameData = loadSave("2026-12_revised_raid_before_aa_roll.tsvg");
    final IDelegateBridge bridge = newBridge(gameData);
    whenGetRandom(bridge).thenAnswer(withDiceValues(6, 1, 6)).thenAnswer(withDiceValues(4, 5));

    fightRaid(gameData, bridge);

    assertThat(events)
        .containsExactly(
            "Germans roll AA dice in Germany : 6,1,6",
            "Shows dice: select AA casualties",
            "Shows casualties: notify AA casualties",
            "1 bomber owned by the British killed by AA in Germany",
            "Bombing raid in Germany rolls: 4,5 and costs: 9 PUs.",
            "Bombing raid costs 9 PUs");
    verify(bridge.getRemotePlayer()).confirmOwnCasualties(any(), any());
    assertRaidEndedWithTwoBombersLeftAndGermansAt31Pus(gameData);
  }

  @Test
  void playsOnFromConfirmingTheAaCasualties() throws Exception {
    final GameData gameData = loadSave("2026-12_revised_raid_confirming_aa_casualties.tsvg");
    final IDelegateBridge bridge = newBridge(gameData);
    whenGetRandom(bridge).thenAnswer(withDiceValues(4, 5));

    fightRaid(gameData, bridge);

    assertThat(events)
        .containsExactly(
            "Shows casualties: notify AA casualties",
            "1 bomber owned by the British killed by AA in Germany",
            "Bombing raid in Germany rolls: 4,5 and costs: 9 PUs.",
            "Bombing raid costs 9 PUs");
    verify(bridge.getRemotePlayer()).confirmOwnCasualties(any(), any());
    assertRaidEndedWithTwoBombersLeftAndGermansAt31Pus(gameData);
  }

  @Test
  void playsOnFromTheBombingRoll() throws Exception {
    final GameData gameData = loadSave("2026-12_revised_raid_before_bombing_roll.tsvg");
    final IDelegateBridge bridge = newBridge(gameData);
    whenGetRandom(bridge).thenAnswer(withDiceValues(4, 5));

    fightRaid(gameData, bridge);

    assertThat(events)
        .containsExactly(
            "Bombing raid in Germany rolls: 4,5 and costs: 9 PUs.", "Bombing raid costs 9 PUs");
    assertRaidEndedWithTwoBombersLeftAndGermansAt31Pus(gameData);
  }

  private static GameData loadSave(final String fileName) throws IOException {
    try (InputStream save =
        StrategicBombingRaidSaveTest.class.getResourceAsStream("/save-games/" + fileName)) {
      return GameDataManager.loadGame(save).orElseThrow();
    }
  }

  private IDelegateBridge newBridge(final GameData gameData) {
    final IDelegateBridge bridge = newDelegateBridge(british(gameData));
    final IDelegateHistoryWriter historyWriter = mock(IDelegateHistoryWriter.class);
    doAnswer(invocation -> events.add(invocation.getArgument(0)))
        .when(historyWriter)
        .addChildToEvent(any());
    doAnswer(invocation -> events.add(invocation.getArgument(0)))
        .when(historyWriter)
        .addChildToEvent(any(), any());
    when(bridge.getHistoryWriter()).thenReturn(historyWriter);
    final IDisplay display = bridge.getDisplayChannelBroadcaster();
    doAnswer(invocation -> events.add("Shows dice: " + invocation.<String>getArgument(1).strip()))
        .when(display)
        .notifyDice(any(), any());
    doAnswer(
            invocation ->
                events.add("Shows casualties: " + invocation.<String>getArgument(1).strip()))
        .when(display)
        .casualtyNotification(any(), any(), any(), any(), any(), any(), any());
    return bridge;
  }

  private static void fightRaid(final GameData gameData, final IDelegateBridge bridge) {
    final BattleDelegate battleDelegate = gameData.getBattleDelegate();
    battleDelegate.setDelegateBridgeAndPlayer(bridge);
    battleDelegate.fightBattle(territory("Germany", gameData), true, BattleType.BOMBING_RAID);
  }

  private static void assertRaidEndedWithTwoBombersLeftAndGermansAt31Pus(final GameData gameData) {
    final Territory germany = territory("Germany", gameData);
    assertThat(germany.getMatches(Matches.unitIsOwnedBy(british(gameData)))).hasSize(2);
    assertThat(germans(gameData).getResources().getQuantity(Constants.PUS)).isEqualTo(31);
    final BattleTracker battleTracker = gameData.getBattleDelegate().getBattleTracker();
    assertThat(battleTracker.getPendingBattle(germany, BattleType.BOMBING_RAID)).isNull();
  }
}
