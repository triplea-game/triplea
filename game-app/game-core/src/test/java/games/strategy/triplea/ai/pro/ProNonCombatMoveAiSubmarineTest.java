package games.strategy.triplea.ai.pro;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.battleship;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.destroyer;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.italians;
import static games.strategy.triplea.delegate.GameDataTestUtil.removeFrom;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static games.strategy.triplea.delegate.GameDataTestUtil.submarine;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.player.PlayerBridge;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.sonatype.goodies.prefs.memory.MemoryPreferences;

class ProNonCombatMoveAiSubmarineTest {
  private final GameData data = TestMapGameData.WW2V3_1941.getGameData();
  private final Territory baltic = territory("5 Sea Zone", data);
  private final Territory fleetZone = territory("6 Sea Zone", data);
  private final Unit sub = submarine(data).create(russians(data));

  @Test
  void betaSubJoinsAnAlliedFleetNoEnemyDestroyerCanReach() {
    setUpBritishFleetThatGermanBattleshipsCanSink();

    assertThat(zonesTheSubMovesTo()).contains(fleetZone);
  }

  @Test
  void betaSubStaysAwayFromAnAlliedFleetAWeakerEnemysDestroyerCanReach() {
    setUpBritishFleetThatGermanBattleshipsCanSink();
    addTo(baltic, destroyer(data).create(1, italians(data)));

    assertThat(zonesTheSubMovesTo()).doesNotContain(fleetZone);
  }

  private void setUpBritishFleetThatGermanBattleshipsCanSink() {
    for (final Territory t : data.getMap().getTerritories()) {
      removeFrom(t, t.getMatches(Matches.unitIsSea().or(Matches.unitIsAir())));
    }
    addTo(territory("4 Sea Zone", data), List.of(sub));
    addTo(fleetZone, battleship(data).create(2, british(data)));
    addTo(baltic, battleship(data).create(8, germans(data)));
  }

  private List<Territory> zonesTheSubMovesTo() {
    data.getSequence().setRoundAndStep(1, "Non Combat Move", russians(data));
    ClientSetting.setPreferences(new MemoryPreferences());
    ClientSetting.aiMovePauseDuration.setValue(0);
    final PlayerBridge playerBridge = mock(PlayerBridge.class);
    when(playerBridge.getGameData()).thenReturn(data);
    final List<MoveDescription> moves = new ArrayList<>();
    final IMoveDelegate moveDelegate = mock(IMoveDelegate.class);
    when(moveDelegate.performMove(any()))
        .thenAnswer(
            invocation -> {
              moves.add(invocation.getArgument(0));
              return Optional.empty();
            });
    final ProAi beta = new ProAi("Test Name", "Test Player Label", true);
    beta.initialize(playerBridge, russians(data));

    try {
      beta.move(true, moveDelegate, data, russians(data));
    } finally {
      // The battle calculator is shared by every ProAi; leave no game data behind for other tests.
      beta.stopGame();
    }
    return moves.stream()
        .filter(move -> move.getUnits().contains(sub))
        .map(move -> move.getRoute().getEnd())
        .toList();
  }
}
