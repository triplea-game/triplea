package games.strategy.triplea.ui;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.battleDelegate;
import static games.strategy.triplea.delegate.GameDataTestUtil.battleship;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.italians;
import static games.strategy.triplea.delegate.GameDataTestUtil.load;
import static games.strategy.triplea.delegate.GameDataTestUtil.move;
import static games.strategy.triplea.delegate.GameDataTestUtil.moveDelegate;
import static games.strategy.triplea.delegate.GameDataTestUtil.removeFrom;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.GameDataTestUtil.transport;
import static games.strategy.triplea.delegate.GameDataTestUtil.unitType;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.Change;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.display.IDisplay;
import games.strategy.engine.history.DelegateHistoryWriter;
import games.strategy.engine.player.Player;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.battle.BattleDelegate;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.triplea.sound.ISound;

class BombardmentPlanTest extends AbstractClientSettingTestCase {
  private final GameData gameData = TestMapGameData.WW2V3_1941.getGameData();
  private final Territory seaZone = territory("15 Sea Zone", gameData);
  private final Territory egypt = territory("Egypt", gameData);
  private final Territory transJordan = territory("Trans-Jordan", gameData);

  @Test
  void asksOnceForAllShipsAndAnswersEachFromThatChoice() {
    final List<Unit> ships = battleship(gameData).create(3, italians(gameData));
    final List<Collection<Unit>> shipsAskedAbout = new ArrayList<>();
    final var plan =
        new BombardmentPlan(
            (zone, shipsToPlace, targets, chosen) -> {
              shipsAskedAbout.add(shipsToPlace);
              return Map.of(ships.get(0), egypt, ships.get(1), transJordan);
            });

    final List<Territory> targets = List.of(egypt, transJordan);
    assertThat(plan.getTarget(ships.get(0), seaZone, ships, targets)).contains(egypt);
    assertThat(plan.getTarget(ships.get(1), seaZone, ships, targets)).contains(transJordan);
    assertThat(plan.getTarget(ships.get(2), seaZone, ships, targets)).isEmpty();
    assertThat(shipsAskedAbout).isEqualTo(List.of(ships));
  }

  @Test
  void asksAgainForTheRemainingShipsWhenTheChosenTargetIsNoLongerOffered() {
    final List<Unit> ships = battleship(gameData).create(3, italians(gameData));
    final List<Collection<Unit>> shipsAskedAbout = new ArrayList<>();
    final var plan =
        new BombardmentPlan(
            (zone, shipsToPlace, targets, chosen) -> {
              shipsAskedAbout.add(shipsToPlace);
              return targets.contains(egypt)
                  ? Map.of(ships.get(0), egypt, ships.get(1), egypt, ships.get(2), egypt)
                  : Map.of(ships.get(2), transJordan);
            });

    assertThat(plan.getTarget(ships.get(0), seaZone, ships, List.of(egypt, transJordan)))
        .contains(egypt);
    assertThat(plan.getTarget(ships.get(1), seaZone, ships, List.of(transJordan))).isEmpty();
    assertThat(plan.getTarget(ships.get(2), seaZone, ships, List.of(transJordan)))
        .contains(transJordan);
    assertThat(shipsAskedAbout).isEqualTo(List.of(ships, ships.subList(1, 3)));
  }

  @Test
  void asksAgainWithTheChosenTargetsThatStillStand() {
    final List<Unit> ships = battleship(gameData).create(4, italians(gameData));
    final Map<Unit, Territory> firstChoice =
        Map.of(
            ships.get(0), transJordan,
            ships.get(1), egypt,
            ships.get(2), transJordan,
            ships.get(3), egypt);
    final List<Map<Unit, Territory>> chosenTargets = new ArrayList<>();
    final var plan =
        new BombardmentPlan(
            (zone, shipsToPlace, targets, chosen) -> {
              chosenTargets.add(chosen);
              return chosenTargets.size() == 1 ? firstChoice : chosen;
            });
    plan.getTarget(ships.get(0), seaZone, ships, List.of(egypt, transJordan));

    plan.getTarget(ships.get(1), seaZone, ships, List.of(transJordan));

    assertThat(chosenTargets)
        .isEqualTo(List.of(Map.of(), Map.of(ships.get(0), transJordan, ships.get(2), transJordan)));
  }

  @Test
  void asksAnewAfterClear() {
    final List<Unit> ships = battleship(gameData).create(1, italians(gameData));
    final List<Territory> choices = new ArrayList<>(List.of(egypt, transJordan));
    final var plan =
        new BombardmentPlan(
            (zone, shipsToPlace, targets, chosen) -> Map.of(ships.get(0), choices.remove(0)));
    final List<Territory> targets = List.of(egypt, transJordan);
    plan.getTarget(ships.get(0), seaZone, ships, targets);

    plan.clear();

    assertThat(plan.getTarget(ships.get(0), seaZone, ships, targets)).contains(transJordan);
  }

  /**
   * Runs the real {@link BattleDelegate} against a plan: the plan is only correct if the delegate
   * keeps asking ship by ship, about the ships it finds in the sea zone.
   *
   * <pre>
   * (1) Italy lands a transport of infantry in each of Egypt and Trans-Jordan from 15 Sea Zone,
   *     with two battleships and a cruiser alongside
   * (2) the player picks a battleship for Egypt and the cruiser for Trans-Jordan
   * (3) each battle has exactly the ship picked for it, after a single question that could offer
   *     each territory one ship per landed infantry
   * </pre>
   */
  @Test
  void battleDelegateGivesEachBattleTheChosenShips() {
    final GamePlayer italians = italians(gameData);
    final Player player = mock(Player.class);
    final IDelegateBridge bridge = mock(IDelegateBridge.class);
    when(bridge.getData()).thenReturn(gameData);
    when(bridge.getGamePlayer()).thenReturn(italians);
    when(bridge.getRemotePlayer()).thenReturn(player);
    when(bridge.getRemotePlayer(any())).thenReturn(player);
    when(bridge.getDisplayChannelBroadcaster()).thenReturn(mock(IDisplay.class));
    when(bridge.getSoundChannelBroadcaster()).thenReturn(mock(ISound.class));
    when(bridge.getHistoryWriter()).thenReturn(DelegateHistoryWriter.createNoOpImplementation());
    doAnswer(
            invocation -> {
              gameData.performChange(invocation.<Change>getArgument(0));
              return null;
            })
        .when(bridge)
        .addChange(any());
    while (!gameData.getSequence().getStep().getName().equals("italianCombatMove")) {
      gameData.getSequence().next();
    }
    moveDelegate(gameData).setDelegateBridgeAndPlayer(bridge);
    moveDelegate(gameData).start();
    final Territory start = territory("14 Sea Zone", gameData);
    final Territory balkans = territory("Balkans", gameData);
    for (final Territory territory : List.of(start, seaZone, balkans, egypt, transJordan)) {
      removeFrom(territory, territory.getUnits());
    }
    addTo(egypt, infantry(gameData).create(1, british(gameData)));
    addTo(transJordan, infantry(gameData).create(1, british(gameData)));
    addTo(balkans, infantry(gameData).create(4, italians));
    final List<Unit> transports = transport(gameData).create(2, italians);
    addTo(start, transports);
    final List<Unit> battleships = battleship(gameData).create(2, italians);
    final List<Unit> cruisers = unitType("cruiser", gameData).create(1, italians);
    addTo(start, battleships);
    addTo(start, cruisers);
    load(balkans.getUnitCollection().getMatches(Matches.unitIsLand()), new Route(balkans, start));
    move(start.getUnits(), new Route(start, seaZone));
    move(transports.get(0).getTransporting(), new Route(seaZone, egypt));
    move(transports.get(1).getTransporting(), new Route(seaZone, transJordan));
    moveDelegate(gameData).end();

    final List<Collection<Unit>> shipsAskedAbout = new ArrayList<>();
    final Map<Territory, Integer> shipLimits = new HashMap<>();
    final var plan =
        new BombardmentPlan(
            (zone, ships, targets, chosen) -> {
              shipsAskedAbout.add(ships);
              shipLimits.putAll(
                  BombardmentAllocation.getOneShipPerLandedUnitLimits(
                      italians, ships, targets, chosen));
              return Map.of(battleships.get(1), egypt, cruisers.get(0), transJordan);
            });
    when(player.selectShoreBombard(any())).thenReturn(true);
    when(player.selectBombardingTerritory(any(), any(), any(), anyBoolean()))
        .thenAnswer(
            question -> {
              final Territory zone = question.getArgument(1);
              return plan.getTarget(
                      question.getArgument(0),
                      zone,
                      BattleDelegate.getShipsThatCanBombard(zone, italians),
                      question.getArgument(2))
                  .orElse(null);
            });
    final BattleDelegate battleDelegate = battleDelegate(gameData);
    battleDelegate.setDelegateBridgeAndPlayer(bridge);
    BattleDelegate.doInitialize(battleDelegate.getBattleTracker(), bridge);

    battleDelegate.addBombardmentSources();

    assertThat(
            battleDelegate
                .getBattleTracker()
                .getPendingNonBombingBattle(egypt)
                .getBombardingUnits())
        .containsExactly(battleships.get(1));
    assertThat(
            battleDelegate
                .getBattleTracker()
                .getPendingNonBombingBattle(transJordan)
                .getBombardingUnits())
        .containsExactly(cruisers.get(0));
    assertThat(shipsAskedAbout).hasSize(1);
    assertThat(shipLimits).isEqualTo(Map.of(egypt, 2, transJordan, 2));
  }
}
