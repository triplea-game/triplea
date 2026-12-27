package games.strategy.triplea.ai.pro;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.armour;
import static games.strategy.triplea.delegate.GameDataTestUtil.artillery;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.factory;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.ai.pro.data.ProTerritory;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.xml.TestMapGameData;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.annotation.Nullable;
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
    moveNonCombat(player, null);
  }

  private void moveNonCombat(
      final GamePlayer player, final @Nullable Map<Territory, ProTerritory> plannedFactoryMoves) {
    gameData.getSequence().setRoundAndStep(1, "Non Combat Move", player);
    ai.prepareData(gameData);
    ai.getProData().initializeSimulation(ai, gameData, player);
    new ProNonCombatMoveAi(ai).doNonCombatMove(plannedFactoryMoves, Map.of(), moveDelegate);
  }

  @Test
  void factoryStaysWhenThePlannedDestinationWasNotCaptured() {
    final GamePlayer germans = germans(gameData);
    final Territory germany = territory("Germany", gameData);
    final Territory karelia = territory("Karelia S.S.R.", gameData);
    final Unit factory = factory(gameData).create(1, germans).get(0);
    addTo(germany, List.of(factory));
    final ProTerritory plannedMove = new ProTerritory(karelia, ai.getProData());
    plannedMove.addUnit(factory);

    moveNonCombat(germans, Map.of(karelia, plannedMove));

    verify(moveDelegate, never()).performMove(any());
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

  /// Only the fighter can reach Eastern Europe, so no land unit stops the tanks there.
  @Test
  void factoryIsReinforcedWhenTanksCanReachItThroughAnEmptyTerritory() {
    setUpBalkanFactoryThatNeedsReinforcementsAgainstFourTanks();
    addTo(territory("Karelia S.S.R.", gameData), armour(gameData).create(4, russians(gameData)));
    addTo(territory("Germany", gameData), fighter(gameData).create(1, germans(gameData)));

    moveNonCombat(germans(gameData));

    assertThat(destinationsFrom(territory("Southern Europe", gameData)))
        .contains(territory("Balkans", gameData));
  }

  @Test
  void factoryIsNotReinforcedWhenAGuardStopsTheTanksOnTheWay() {
    setUpBalkanFactoryThatNeedsReinforcementsAgainstFourTanks();
    addTo(territory("Karelia S.S.R.", gameData), armour(gameData).create(4, russians(gameData)));
    addTo(territory("Ukraine S.S.R.", gameData), infantry(gameData).create(1, germans(gameData)));

    moveNonCombat(germans(gameData));

    assertThat(destinationsFrom(territory("Ukraine S.S.R.", gameData)))
        .containsExactly(territory("Eastern Europe", gameData));
    assertThat(destinationsFrom(territory("Southern Europe", gameData)))
        .doesNotContain(territory("Balkans", gameData));
  }

  @Test
  void factoryIsReinforcedAgainstTanksInAContestedTerritoryWithAGuard() {
    setUpBalkanFactoryThatNeedsReinforcementsAgainstFourTanks();
    final Territory easternEurope = territory("Eastern Europe", gameData);
    addTo(territory("Karelia S.S.R.", gameData), infantry(gameData).create(1, russians(gameData)));
    addTo(easternEurope, armour(gameData).create(4, russians(gameData)));
    addTo(easternEurope, infantry(gameData).create(1, germans(gameData)));

    moveNonCombat(germans(gameData));

    assertThat(destinationsFrom(territory("Southern Europe", gameData)))
        .contains(territory("Balkans", gameData));
  }

  /// The garrisons of Germany and the Balkans can't move. The six infantry in Southern Europe can,
  /// and the British factory in Western Europe draws them to Germany unless the Balkans need them.
  private void setUpBalkanFactoryThatNeedsReinforcementsAgainstFourTanks() {
    final GamePlayer germans = germans(gameData);
    final Territory germany = territory("Germany", gameData);
    final Territory balkans = territory("Balkans", gameData);
    final Territory westernEurope = territory("Western Europe", gameData);
    addTo(balkans, factory(gameData).create(1, germans));
    addTo(balkans, infantry(gameData).create(2, germans));
    addTo(germany, infantry(gameData).create(10, germans));
    balkans.getUnits().forEach(u -> u.setAlreadyMoved(BigDecimal.ONE));
    germany.getUnits().forEach(u -> u.setAlreadyMoved(BigDecimal.ONE));
    addTo(territory("Southern Europe", gameData), infantry(gameData).create(6, germans));
    westernEurope.setOwner(british(gameData));
    addTo(westernEurope, factory(gameData).create(1, british(gameData)));
    territory("Belorussia", gameData).setOwner(russians(gameData));
  }

  private List<Territory> destinationsFrom(final Territory start) {
    final ArgumentCaptor<MoveDescription> moves = ArgumentCaptor.forClass(MoveDescription.class);
    verify(moveDelegate, atLeast(0)).performMove(moves.capture());
    return moves.getAllValues().stream()
        .map(MoveDescription::getRoute)
        .filter(route -> route.getStart().equals(start))
        .map(Route::getEnd)
        .toList();
  }
}
