package games.strategy.triplea.ai.pro;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.artillery;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.factory;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.makeGameLowLuck;
import static games.strategy.triplea.delegate.GameDataTestUtil.removeFrom;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.xml.TestMapGameData;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.sonatype.goodies.prefs.memory.MemoryPreferences;

class ProNonCombatMoveAiTest {
  private final GameData gameData = TestMapGameData.LHTR.getGameData();
  private final IMoveDelegate moveDelegate = mock(IMoveDelegate.class);
  private ProAi ai;

  @BeforeEach
  void clearTheBoard() {
    ClientSetting.setPreferences(new MemoryPreferences());
    makeGameLowLuck(gameData);
    for (final Territory t : gameData.getMap().getTerritories()) {
      removeFrom(t, t.getUnits());
    }
    when(moveDelegate.performMove(any())).thenReturn(Optional.empty());
    ai = new ProAi("Test Name", "Test Player Label", true);
  }

  @AfterEach
  void releaseTheSharedCalculator() {
    ai.stopGame();
  }

  private void moveNonCombat(final GamePlayer player) {
    gameData.getSequence().setRoundAndStep(1, "Non Combat Move", player);
    ai.prepareData(gameData);
    ai.getProData().initializeSimulation(ai, gameData, player);
    new ProNonCombatMoveAi(ai).doNonCombatMove(null, Map.of(), moveDelegate);
  }

  /// Eight infantry that can't move hold Germany against the Russians or the British but not
  /// against both in turn. The other eight can move, and the factory in Belorussia draws them to
  /// Eastern Europe.
  @Test
  void hardBetaKeepsUnitsInACapitalThatFallsToCombinedAttacks() {
    final GamePlayer germans = germans(gameData);
    final Territory germany = territory("Germany", gameData);
    final Territory westernEurope = territory("Western Europe", gameData);
    westernEurope.setOwner(british(gameData));
    addTo(westernEurope, artillery(gameData).create(6, russians(gameData)));
    addTo(westernEurope, artillery(gameData).create(5, british(gameData)));
    addTo(territory("Belorussia", gameData), factory(gameData).create(1, russians(gameData)));
    addTo(germany, factory(gameData).create(1, germans));
    final List<Unit> garrison = infantry(gameData).create(8, germans);
    garrison.forEach(u -> u.setAlreadyMoved(BigDecimal.ONE));
    addTo(germany, garrison);
    addTo(germany, infantry(gameData).create(8, germans));

    moveNonCombat(germans);

    final List<Unit> left = germany.getMatches(Matches.unitIsNotInfrastructure());
    final ArgumentCaptor<MoveDescription> moves = ArgumentCaptor.forClass(MoveDescription.class);
    verify(moveDelegate, atLeast(0)).performMove(moves.capture());
    moves.getAllValues().forEach(move -> left.removeAll(move.getUnits()));
    assertThat(left).hasSizeGreaterThan(garrison.size());
  }
}
