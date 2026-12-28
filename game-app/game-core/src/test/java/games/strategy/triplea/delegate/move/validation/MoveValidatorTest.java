package games.strategy.triplea.delegate.move.validation;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.Constants;
import games.strategy.triplea.delegate.AbstractDelegateTestCase;
import games.strategy.triplea.delegate.GameDataTestUtil;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.data.MoveValidationResult;
import games.strategy.triplea.util.TransportUtils;
import games.strategy.triplea.xml.TestMapGameData;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class MoveValidatorTest extends AbstractDelegateTestCase {

  @Test
  void testHasUnitsThatCantGoOnWater() {
    final Collection<Unit> units = new ArrayList<>();
    units.addAll(infantry.create(1, british));
    units.addAll(armour.create(1, british));
    units.addAll(transport.create(1, british));
    units.addAll(fighter.create(1, british));
    assertFalse(MoveValidator.hasUnitsThatCantGoOnWater(units));
    assertTrue(MoveValidator.hasUnitsThatCantGoOnWater(factory.create(1, british)));
  }

  @Test
  void testCarrierCapacity() {
    final Collection<Unit> units = carrier.create(5, british);
    Assertions.assertEquals(
        10,
        AirMovementValidator.carrierCapacity(
            units, new Territory("TestTerritory", true, gameData)));
  }

  @Test
  void testCarrierCost() {
    final Collection<Unit> units = fighter.create(5, british);
    assertEquals(5, AirMovementValidator.carrierCost(units));
  }

  @Test
  void testGetLeastMovement() {
    final Collection<Unit> collection = bomber.create(1, british);
    assertEquals(new BigDecimal(6), MoveValidator.getLeastMovement(collection));
    collection.iterator().next().setAlreadyMoved(BigDecimal.ONE);
    assertEquals(new BigDecimal(5), MoveValidator.getLeastMovement(collection));
    collection.addAll(factory.create(2, british));
    assertEquals(BigDecimal.ZERO, MoveValidator.getLeastMovement(collection));
  }

  @Test
  void bestRouteAcrossNeutralPlayersLandAvoidsImpassableTerritories() {
    // Japan is neutral to Russia, so its units may not cross Russian land in any route
    final GameData pactOfSteel = TestMapGameData.PACT_OF_STEEL_2.getGameData();
    final GamePlayer japanese = GameDataTestUtil.japanese(pactOfSteel);
    final Territory manchuria = territory("Manchuria", pactOfSteel);
    final Territory buryatia = territory("Burytia S.S.R.", pactOfSteel);
    final Territory yakut = territory("Yakut S.S.R.", pactOfSteel);
    final Collection<Unit> units = GameDataTestUtil.infantry(pactOfSteel).create(1, japanese);
    assertThat(territory("Mongolia", pactOfSteel))
        .as("The other route of two steps")
        .matches(Matches.territoryIsImpassable());

    assertThat(MoveValidator.getBestRoute(manchuria, yakut, pactOfSteel, japanese, units, true))
        .contains(new Route(manchuria, buryatia, yakut));
  }

  @Test
  void testCanLand() {
    final Collection<Unit> units = fighter.create(4, british);
    // 2 carriers in red sea
    assertTrue(AirMovementValidator.canLand(units, redSea, british, gameData));
    // britain owns egypt
    assertTrue(AirMovementValidator.canLand(units, egypt, british, gameData));
    // only 2 carriers
    final Collection<Unit> tooMany = fighter.create(6, british);
    assertFalse(AirMovementValidator.canLand(tooMany, redSea, british, gameData));
    // nowhere to land
    assertFalse(AirMovementValidator.canLand(units, japanSeaZone, british, gameData));
    // neutral
    assertFalse(AirMovementValidator.canLand(units, westAfrica, british, gameData));
  }

  @Test
  void testCanLandInfantry() {
    try {
      final Collection<Unit> units = infantry.create(1, british);
      AirMovementValidator.canLand(units, redSea, british, gameData);
    } catch (final IllegalArgumentException e) {
      return;
    }
    fail("No exception thrown");
  }

  @Test
  void testCanLandBomber() {
    final Collection<Unit> units = bomber.create(1, british);
    assertFalse(AirMovementValidator.canLand(units, redSea, british, gameData));
  }

  @Test
  void testHasSomeLand() {
    final Collection<Unit> units = transport.create(3, british);
    assertTrue(units.stream().noneMatch(Matches.unitIsLand()));
    units.addAll(infantry.create(2, british));
    assertTrue(units.stream().anyMatch(Matches.unitIsLand()));
  }

  @Test
  void testValidateMoveForRequiresUnitsToMove() {
    final GameData twwGameData = TestMapGameData.TWW.getGameData();

    // Move regular units
    final GamePlayer germans = GameDataTestUtil.germany(twwGameData);
    final Territory berlin = territory("Berlin", twwGameData);
    final Territory easternGermany = territory("Eastern Germany", twwGameData);
    final Route r = new Route(berlin, easternGermany);
    List<Unit> toMove = berlin.getUnitCollection().getMatches(Matches.unitCanMove());

    MoveValidator moveValidator = new MoveValidator(twwGameData, false);
    MoveValidationResult results =
        moveValidator.validateMove(new MoveDescription(toMove, r), germans);
    assertTrue(results.isMoveValid());

    // Add germanTrain to units which fails since it requires germainRail
    addTo(berlin, GameDataTestUtil.germanTrain(twwGameData).create(1, germans));
    toMove = berlin.getUnitCollection().getMatches(Matches.unitCanMove());
    results = moveValidator.validateMove(new MoveDescription(toMove, r), germans);
    assertFalse(results.isMoveValid());

    // Add germanRail to only destination so it fails
    final Collection<Unit> germanRail = GameDataTestUtil.germanRail(twwGameData).create(1, germans);
    addTo(easternGermany, germanRail);
    results = moveValidator.validateMove(new MoveDescription(toMove, r), germans);
    assertFalse(results.isMoveValid());

    // Add germanRail to start so move succeeds
    addTo(berlin, GameDataTestUtil.germanRail(twwGameData).create(1, germans));
    results = moveValidator.validateMove(new MoveDescription(toMove, r), germans);
    assertTrue(results.isMoveValid());

    // Remove germanRail from destination so move fails
    GameDataTestUtil.removeFrom(easternGermany, germanRail);
    results = moveValidator.validateMove(new MoveDescription(toMove, r), germans);
    assertFalse(results.isMoveValid());

    // Add allied owned germanRail to destination so move succeeds
    final GamePlayer japan = GameDataTestUtil.japan(twwGameData);
    addTo(easternGermany, GameDataTestUtil.germanRail(twwGameData).create(1, japan));
    results = moveValidator.validateMove(new MoveDescription(toMove, r), germans);
    assertTrue(results.isMoveValid());
  }

  @Test
  void testValidateMoveForLandTransports() {
    final GameData twwGameData = TestMapGameData.TWW.getGameData();

    // Move truck 2 territories
    final GamePlayer germans = GameDataTestUtil.germany(twwGameData);
    final Territory berlin = territory("Berlin", twwGameData);
    final Territory easternGermany = territory("Eastern Germany", twwGameData);
    final Territory poland = territory("Poland", twwGameData);
    final Route r = new Route(berlin, easternGermany, poland);
    berlin.getUnitCollection().clear();
    GameDataTestUtil.truck(twwGameData).create(1, germans);
    addTo(berlin, GameDataTestUtil.truck(twwGameData).create(1, germans));

    MoveValidator moveValidator = new MoveValidator(twwGameData, true);
    MoveValidationResult results =
        moveValidator.validateMove(new MoveDescription(berlin.getUnitCollection(), r), germans);
    assertTrue(results.isMoveValid());

    // Add an infantry for truck to transport
    addTo(berlin, GameDataTestUtil.germanInfantry(twwGameData).create(1, germans));
    results =
        moveValidator.validateMove(new MoveDescription(berlin.getUnitCollection(), r), germans);
    assertTrue(results.isMoveValid());

    // Add an infantry and the truck can't transport both
    addTo(berlin, GameDataTestUtil.germanInfantry(twwGameData).create(1, germans));
    results =
        moveValidator.validateMove(new MoveDescription(berlin.getUnitCollection(), r), germans);
    assertFalse(results.isMoveValid());

    // Add a large truck (has capacity for 2 infantry) to transport second infantry
    addTo(berlin, GameDataTestUtil.largeTruck(twwGameData).create(1, germans));
    results =
        moveValidator.validateMove(new MoveDescription(berlin.getUnitCollection(), r), germans);
    assertTrue(results.isMoveValid());

    // Add an infantry that the large truck can also transport
    addTo(berlin, GameDataTestUtil.germanInfantry(twwGameData).create(1, germans));
    results =
        moveValidator.validateMove(new MoveDescription(berlin.getUnitCollection(), r), germans);
    assertTrue(results.isMoveValid());

    // Add an infantry that can't be transported
    addTo(berlin, GameDataTestUtil.germanInfantry(twwGameData).create(1, germans));
    results =
        moveValidator.validateMove(new MoveDescription(berlin.getUnitCollection(), r), germans);
    assertFalse(results.isMoveValid());
  }

  @Test
  void testValidateUnitsCanLoadInHostileSeaZones() {
    final GameData twwGameData = TestMapGameData.TWW.getGameData();

    // Load german unit in sea zone with no enemy ships
    final GamePlayer germans = GameDataTestUtil.germany(twwGameData);
    final Territory northernGermany = territory("Northern Germany", twwGameData);
    final Territory sz27 = territory("27 Sea Zone", twwGameData);
    final Route r = new Route(northernGermany, sz27);
    northernGermany.getUnitCollection().clear();
    addTo(northernGermany, GameDataTestUtil.germanInfantry(twwGameData).create(1, germans));
    final List<Unit> transport = sz27.getUnitCollection().getMatches(Matches.unitIsSeaTransport());
    Map<Unit, Unit> unitsToTransports =
        TransportUtils.mapTransports(r, northernGermany.getUnitCollection(), transport);

    MoveValidator moveValidator = new MoveValidator(twwGameData, false);
    MoveValidationResult results =
        moveValidator.validateMove(
            new MoveDescription(northernGermany.getUnitCollection(), r, unitsToTransports),
            germans);
    assertTrue(results.isMoveValid());

    // Add USA ship to transport sea zone
    final GamePlayer usa = GameDataTestUtil.usa(twwGameData);
    addTo(sz27, GameDataTestUtil.americanCruiser(twwGameData).create(1, usa));
    unitsToTransports =
        TransportUtils.mapTransports(r, northernGermany.getUnitCollection(), transport);
    results =
        moveValidator.validateMove(
            new MoveDescription(northernGermany.getUnitCollection(), r, unitsToTransports),
            germans);
    assertFalse(results.isMoveValid());

    // Set 'Units Can Load In Hostile Sea Zones' to true
    twwGameData.getProperties().set(Constants.UNITS_CAN_LOAD_IN_HOSTILE_SEA_ZONES, true);
    unitsToTransports =
        TransportUtils.mapTransports(r, northernGermany.getUnitCollection(), transport);
    results =
        moveValidator.validateMove(
            new MoveDescription(northernGermany.getUnitCollection(), r, unitsToTransports),
            germans);
    assertTrue(results.isMoveValid());
  }

  @Test
  void testGetBestRouteDoesNotThrowOnNonMoveStep() {
    // Regression for #11319: a mouse-hover during a battle step would call
    // getBestRoute, which in turn called isCombatMove(data) (throwing variant)
    // and crashed with "Cannot determine combat or not: <stepName>Battle".
    while (!gameData.getSequence().getStep().getName().equals("britishBattle")) {
      gameData.getSequence().next();
    }
    final Collection<Unit> units = infantry.create(1, british);
    westCanada.getUnitCollection().addAll(units);
    assertDoesNotThrow(
        () -> MoveValidator.getBestRoute(westCanada, eastCanada, gameData, british, units, false));
  }

  @Test
  void bestRouteForSeaUnitsStaysOnWaterWhenCanalIsClosed() {
    final GameData bigWorldGameData = TestMapGameData.BIG_WORLD_1942.getGameData();
    final Territory easternMediterranean =
        territory("SZ 28 Eastern Mediterranean", bigWorldGameData);
    final Territory aegeanSea = territory("SZ 27 Aegean Sea", bigWorldGameData);
    final Territory blackSea = territory("SZ 29 Black Sea", bigWorldGameData);
    final GamePlayer bigWorldBritish = GameDataTestUtil.british(bigWorldGameData);
    final Collection<Unit> submarines =
        GameDataTestUtil.submarine(bigWorldGameData).create(1, bigWorldBritish);
    addTo(easternMediterranean, submarines);

    final Optional<Route> route =
        MoveValidator.getBestRoute(
            easternMediterranean, blackSea, bigWorldGameData, bigWorldBritish, submarines, true);

    assertThat(route).contains(new Route(easternMediterranean, aegeanSea, blackSea));
  }

  @Test
  void bestRouteForSeaUnitsStaysOnWaterWhenLandIsBlockedToo() {
    // With this property the Chinese may only enter Yunnan, Manchuria and Kwangtung
    gameData.getProperties().set(Constants.MOVEMENT_BY_TERRITORY_RESTRICTED, true);
    final GamePlayer chinese = GameDataTestUtil.chinese(gameData);
    final Collection<Unit> transports = transport.create(1, chinese);
    addTo(balticSeaZone, transports);

    // The shortest route of all is Baltic Sea Zone, East Europe, Black Sea Zone
    assertThat(
            MoveValidator.getBestRoute(
                balticSeaZone, blackSea, gameData, chinese, transports, true))
        .contains(
            new Route(
                balticSeaZone,
                northSea,
                territory("West Spain Sea Zone", gameData),
                territory("West Mediteranean Sea Zone", gameData),
                territory("Central Mediteranean Sea Zone", gameData),
                blackSea));
  }

  @Test
  void testStackingLimitOnMove() {
    MoveValidator moveValidator = new MoveValidator(gameData, true);
    Route r = new Route(westCanada, eastCanada);

    // 7 infantry can move, no problem.
    Collection<Unit> units = infantry.create(7, british);
    westCanada.getUnitCollection().addAll(units);
    assertThat(units).allMatch(westCanada.getUnitCollection()::contains);
    var result = moveValidator.validateMove(new MoveDescription(units, r), british);
    assertTrue(result.isMoveValid());

    // But 8 infantry is not allowed due to a movementLimit on the PlayerAttachment.
    Collection<Unit> unit = infantry.create(1, british);
    units.addAll(unit);
    westCanada.getUnitCollection().addAll(unit);
    result = moveValidator.validateMove(new MoveDescription(units, r), british);
    assertFalse(result.isMoveValid());
  }

  @Nested
  class SeaTransportLoad {
    private final Route route = new Route(westCanada, westCanadaSeaZone);
    private final MoveValidator moveValidator = new MoveValidator(gameData, false);

    // A transport of this map has room for 2 infantry or 1 armour.
    private Unit addTransport(final GamePlayer owner) {
      final Unit added = transport.create(owner);
      addTo(westCanadaSeaZone, List.of(added));
      return added;
    }

    @Test
    void unitsThatDoNotFitCannotLoad() {
      final Unit ship = addTransport(british);
      final List<Unit> units = infantry.create(3, british);
      addTo(westCanada, units);

      final var move =
          new MoveDescription(
              units, route, Map.of(units.get(0), ship, units.get(1), ship, units.get(2), ship));

      assertThat(moveValidator.validateMove(move, british).isMoveValid()).isFalse();
    }

    @Test
    void partlyFullTransportCanTakeOneMore() {
      final Unit ship = addTransport(british);
      final Unit aboard = infantry.create(british);
      addTo(westCanadaSeaZone, List.of(aboard));
      aboard.setTransportedBy(ship);
      final Unit unit = infantry.create(british);
      addTo(westCanada, List.of(unit));

      final var move = new MoveDescription(List.of(unit), route, Map.of(unit, ship));

      assertThat(moveValidator.validateMove(move, british).isMoveValid()).isTrue();
    }

    @Test
    void unitsAboardTakeUpRoom() {
      final Unit ship = addTransport(british);
      final Unit aboard = infantry.create(british);
      addTo(westCanadaSeaZone, List.of(aboard));
      aboard.setTransportedBy(ship);
      final List<Unit> units = infantry.create(2, british);
      addTo(westCanada, units);

      final var move =
          new MoveDescription(units, route, Map.of(units.get(0), ship, units.get(1), ship));

      assertThat(moveValidator.validateMove(move, british).isMoveValid()).isFalse();
    }

    @Test
    void unitsUnloadedThisTurnTakeUpRoom() throws Exception {
      gameData.getSequence().setRoundAndStep(1, "britishNonCombatMove", "", british);
      final Unit ship = addTransport(british);
      final Unit unloaded = infantry.create(british);
      addTo(eastCanada, List.of(unloaded));
      unloaded.getProperty(Unit.PropertyName.UNLOADED_TO).orElseThrow().setValue(eastCanada);
      ship.setUnloaded(List.of(unloaded));
      final List<Unit> units = infantry.create(2, british);
      addTo(westCanada, units);

      final var oneUnit =
          new MoveDescription(units.subList(0, 1), route, Map.of(units.get(0), ship));
      final var twoUnits =
          new MoveDescription(units, route, Map.of(units.get(0), ship, units.get(1), ship));

      final MoveValidator nonCombatValidator = new MoveValidator(gameData, true);
      assertThat(nonCombatValidator.validateMove(oneUnit, british).isMoveValid()).isTrue();
      assertThat(nonCombatValidator.validateMove(twoUnits, british).isMoveValid()).isFalse();
    }

    @Test
    void severalTransportsCanBeLoadedInOneMove() {
      final Unit ship1 = addTransport(british);
      final Unit ship2 = addTransport(british);
      final List<Unit> units = new ArrayList<>(infantry.create(2, british));
      units.addAll(armour.create(1, british));
      addTo(westCanada, units);

      final var move =
          new MoveDescription(
              units, route, Map.of(units.get(0), ship1, units.get(1), ship1, units.get(2), ship2));

      assertThat(moveValidator.validateMove(move, british).isMoveValid()).isTrue();
    }

    @Test
    void alliedTransportCanBeLoaded() {
      final Unit ship = addTransport(russians);
      final Unit unit = infantry.create(british);
      addTo(westCanada, List.of(unit));

      final var move = new MoveDescription(List.of(unit), route, Map.of(unit, ship));

      assertThat(moveValidator.validateMove(move, british).isMoveValid()).isTrue();
    }

    @Test
    void enemyTransportCannotBeLoaded() {
      gameData.getProperties().set(Constants.UNITS_CAN_LOAD_IN_HOSTILE_SEA_ZONES, true);
      final Unit ship = addTransport(germans);
      final Unit unit = infantry.create(british);
      addTo(westCanada, List.of(unit));

      final var move = new MoveDescription(List.of(unit), route, Map.of(unit, ship));

      assertThat(moveValidator.validateMove(move, british).isMoveValid()).isFalse();
    }

    @Test
    void truckAboardShipCannotBeLoaded() {
      final GameData twwGameData = TestMapGameData.TWW.getGameData();
      final GamePlayer germany = GameDataTestUtil.germany(twwGameData);
      final Territory northernGermany = territory("Northern Germany", twwGameData);
      final Territory sz27 = territory("27 Sea Zone", twwGameData);
      final Unit truck = GameDataTestUtil.truck(twwGameData).create(germany);
      addTo(sz27, List.of(truck));
      final Unit unit = GameDataTestUtil.germanInfantry(twwGameData).create(germany);
      addTo(northernGermany, List.of(unit));

      final var move =
          new MoveDescription(List.of(unit), new Route(northernGermany, sz27), Map.of(unit, truck));

      assertThat(new MoveValidator(twwGameData, false).validateMove(move, germany).isMoveValid())
          .isFalse();
    }

    @Test
    void unitThatDoesNotMoveCannotLoad() {
      final Unit ship = addTransport(british);
      final List<Unit> units = infantry.create(2, british);
      addTo(westCanada, units);

      final var move =
          new MoveDescription(
              units.subList(0, 1), route, Map.of(units.get(0), ship, units.get(1), ship));

      assertThat(moveValidator.validateMove(move, british).isMoveValid()).isFalse();
    }

    @Test
    void unitThatDoesNotMoveCannotLoadWhileOnlyAirMoves() {
      addTo(westCanadaSeaZone, carrier.create(1, british));
      final Unit ship = addTransport(british);
      final Unit staying = infantry.create(british);
      final List<Unit> fighters = fighter.create(1, british);
      addTo(westCanada, List.of(staying));
      addTo(westCanada, fighters);

      final var flight = new MoveDescription(fighters, route);
      final var flightThatLoads = new MoveDescription(fighters, route, Map.of(staying, ship));

      assertThat(moveValidator.validateMove(flight, british).isMoveValid()).isTrue();
      assertThat(moveValidator.validateMove(flightThatLoads, british).isMoveValid()).isFalse();
    }

    @Test
    void unitThatCannotBeTransportedDoesNotAddRoom() {
      addTo(westCanadaSeaZone, carrier.create(1, british));
      final Unit ship = addTransport(british);
      final List<Unit> units = new ArrayList<>(infantry.create(3, british));
      units.addAll(fighter.create(1, british));
      addTo(westCanada, units);

      final var move =
          new MoveDescription(
              units,
              route,
              Map.of(
                  units.get(0), ship, units.get(1), ship, units.get(2), ship, units.get(3), ship));

      assertThat(moveValidator.validateMove(move, british).isMoveValid()).isFalse();
    }

    @Test
    void editModeDoesNotLimitTheLoad() {
      gameData.getProperties().set(Constants.EDIT_MODE, true);
      final Unit ship = addTransport(british);
      final List<Unit> units = infantry.create(3, british);
      addTo(westCanada, units);

      final var move =
          new MoveDescription(
              units, route, Map.of(units.get(0), ship, units.get(1), ship, units.get(2), ship));

      assertThat(moveValidator.validateMove(move, british).isMoveValid()).isTrue();
    }
  }
}
