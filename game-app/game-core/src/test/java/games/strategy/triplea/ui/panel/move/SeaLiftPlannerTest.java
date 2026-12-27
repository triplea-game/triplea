package games.strategy.triplea.ui.panel.move;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.armour;
import static games.strategy.triplea.delegate.GameDataTestUtil.destroyer;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.moveDelegate;
import static games.strategy.triplea.delegate.GameDataTestUtil.removeFrom;
import static games.strategy.triplea.delegate.GameDataTestUtil.submarine;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.GameDataTestUtil.transport;
import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.triplea.Constants;
import games.strategy.triplea.attachments.TerritoryAttachment;
import games.strategy.triplea.attachments.UnitAttachment;
import games.strategy.triplea.delegate.MoveDelegate;
import games.strategy.triplea.ui.panel.move.SeaLiftPlanner.SeaLift;
import games.strategy.triplea.xml.TestMapGameData;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SeaLiftPlannerTest {
  private final GameData gameData = TestMapGameData.REVISED.getGameData();
  private final GamePlayer germans = germans(gameData);
  private final Territory germany = territory("Germany", gameData);
  private final Territory norway = territory("Norway", gameData);
  private final Territory unitedKingdom = territory("United Kingdom", gameData);
  private final Territory sz5 = territory("5 Sea Zone", gameData);
  private final Territory sz6 = territory("6 Sea Zone", gameData);
  private final Territory sz3 = territory("3 Sea Zone", gameData);
  private final MoveDelegate moveDelegate = moveDelegate(gameData);

  @BeforeEach
  void startCombatMove() {
    for (final Territory seaZone : List.of(sz3, sz5, sz6)) {
      removeFrom(seaZone, List.copyOf(seaZone.getUnits()));
    }
    startStep("CombatMove");
  }

  private void startStep(final String step) {
    final IDelegateBridge bridge = newDelegateBridge(germans);
    advanceToStep(bridge, step);
    moveDelegate.setDelegateBridgeAndPlayer(bridge);
    moveDelegate.start();
  }

  private List<Unit> addInfantry(final int count) {
    final List<Unit> infantry = infantry(gameData).create(count, germans);
    addTo(germany, infantry);
    return infantry;
  }

  private List<Unit> addTransports(final int count) {
    final List<Unit> transports = transport(gameData).create(count, germans);
    addTo(sz5, transports);
    return transports;
  }

  private void addCargo(final Unit transport, final Unit cargo) {
    addTo(sz5, List.of(cargo));
    cargo.setTransportedBy(transport);
  }

  private Optional<SeaLift> plan(final Territory end, final Collection<Unit> units) {
    return plan(List.of(), end, units, List.of());
  }

  private Optional<SeaLift> plan(
      final List<Territory> waypoints,
      final Territory end,
      final Collection<Unit> units,
      final Collection<Unit> pickedTransports) {
    return new SeaLiftPlanner(gameData, germans, false, moveDelegate.getMovesMade())
        .plan(germany, waypoints, end, units, pickedTransports);
  }

  private static Collection<Unit> usedTransports(final Optional<SeaLift> lift) {
    return lift.orElseThrow().moves().getFirst().getUnitsToSeaTransports().values();
  }

  private void perform(final Optional<SeaLift> lift) {
    for (final MoveDescription move : lift.orElseThrow().moves()) {
      assertThat(moveDelegate.performMove(move)).as("%s", move).isEmpty();
    }
  }

  @Test
  void tenInfantryLoadFiveTransportsAndInvadeAcrossTheSea() {
    final List<Unit> infantry = addInfantry(10);
    final List<Unit> transports = addTransports(5);

    final Optional<SeaLift> lift = plan(unitedKingdom, infantry);

    assertThat(lift.orElseThrow().route()).isEqualTo(new Route(germany, sz5, sz6, unitedKingdom));
    perform(lift);
    assertThat(unitedKingdom.getUnits()).containsAll(infantry);
    assertThat(sz6.getUnits()).containsExactlyInAnyOrderElementsOf(transports);
  }

  @Test
  void unitsStayAboardWhenTheMoveEndsAtSea() {
    final List<Unit> infantry = addInfantry(2);
    final List<Unit> transports = addTransports(1);

    final Optional<SeaLift> lift = plan(sz3, infantry);

    perform(lift);
    assertThat(sz3.getUnits()).containsAll(infantry).containsAll(transports);
  }

  @Test
  void transportsStayWhenTheirSeaZoneTouchesBothShores() {
    final List<Unit> infantry = addInfantry(2);
    final List<Unit> transports = addTransports(1);

    final Optional<SeaLift> lift = plan(norway, infantry);

    assertThat(lift.orElseThrow().route()).isEqualTo(new Route(germany, sz5, norway));
    perform(lift);
    assertThat(norway.getUnits()).containsAll(infantry);
    assertThat(sz5.getUnits()).containsExactlyElementsOf(transports);
  }

  @Test
  void unitsWithoutRoomStayBehind() {
    final List<Unit> infantry = addInfantry(5);
    addTransports(2);

    assertThat(plan(unitedKingdom, infantry).orElseThrow().units()).hasSize(4);
  }

  @Test
  void nothingCrossesWithoutTransports() {
    assertThat(plan(unitedKingdom, addInfantry(1))).isEmpty();
  }

  @Test
  void nothingCrossesFartherThanTheTransportsCanSail() {
    final List<Unit> infantry = addInfantry(1);
    final Unit transport = addTransports(1).getFirst();
    transport.setAlreadyMoved(new BigDecimal(2));

    assertThat(plan(unitedKingdom, infantry)).isEmpty();
    assertThat(plan(norway, infantry)).isPresent();
  }

  @Test
  void aircraftDoNotCross() {
    addTransports(1);
    final List<Unit> fighters = fighter(gameData).create(1, germans);
    addTo(germany, fighters);

    assertThat(plan(unitedKingdom, fighters)).isEmpty();
  }

  @Test
  void nonCombatMoveDoesNotUnloadInEnemyLand() {
    startStep("NonCombatMove");
    final List<Unit> infantry = addInfantry(1);
    addTransports(1);

    final Optional<SeaLift> lift =
        new SeaLiftPlanner(gameData, germans, true, List.of())
            .plan(germany, List.of(), unitedKingdom, infantry, List.of());

    assertThat(lift).isEmpty();
  }

  @Test
  void emptyTransportGoesBeforeLoadedOne() {
    final List<Unit> infantry = addInfantry(1);
    final List<Unit> transports = addTransports(2);
    addCargo(transports.getFirst(), infantry(gameData).create(germans));

    assertThat(usedTransports(plan(unitedKingdom, infantry))).containsOnly(transports.getLast());
  }

  @Test
  void cargoThatWasAboardSailsAlongAndStaysAboard() {
    final List<Unit> infantry = addInfantry(1);
    final Unit transport = addTransports(1).getFirst();
    final Unit cargo = infantry(gameData).create(germans);
    addCargo(transport, cargo);

    final Optional<SeaLift> lift = plan(unitedKingdom, infantry);

    perform(lift);
    assertThat(unitedKingdom.getUnits()).containsAll(infantry).doesNotContain(cargo);
    assertThat(sz6.getUnits()).containsExactlyInAnyOrder(transport, cargo);
  }

  @Test
  void slowerTransportGoesFirst() {
    final List<Unit> infantry = addInfantry(1);
    final List<Unit> transports = addTransports(2);
    transports.getLast().setAlreadyMoved(BigDecimal.ONE);

    assertThat(usedTransports(plan(unitedKingdom, infantry))).containsOnly(transports.getLast());
  }

  @Test
  void transportWithLessRoomGoesFirstUnlessItBombards() throws Exception {
    final List<Unit> infantry = addInfantry(1);
    final Unit transport = addTransports(1).getFirst();
    final Unit smallShip = armedTransport("submarine", 2, false);

    assertThat(usedTransports(plan(unitedKingdom, infantry))).containsOnly(smallShip);

    removeFrom(sz5, List.of(smallShip));
    armedTransport("battleship", 2, true);
    assertThat(usedTransports(plan(unitedKingdom, infantry))).containsOnly(transport);
  }

  /** Makes warships of a type carry land units, as they do on some maps, and adds one. */
  private Unit armedTransport(final String type, final int capacity, final boolean bombards)
      throws Exception {
    final var unitType = gameData.getUnitTypeList().getUnitTypeOrThrow(type);
    final UnitAttachment attachment = unitType.getUnitAttachment();
    attachment.getPropertyOrThrow("transportCapacity").setValue(capacity);
    attachment.getPropertyOrThrow("canBombard").setValue(bombards);
    final Unit ship = unitType.create(germans);
    addTo(sz5, List.of(ship));
    return ship;
  }

  @Test
  void pickedTransportIsUsedInsteadOfTheOthers() {
    final List<Unit> infantry = addInfantry(3);
    final List<Unit> transports = addTransports(3);
    final Unit picked = transports.get(1);

    final Optional<SeaLift> lift = plan(List.of(sz5), unitedKingdom, infantry, List.of(picked));

    assertThat(usedTransports(lift)).containsOnly(picked);
    assertThat(lift.orElseThrow().units()).hasSize(2);
  }

  @Test
  void pickedTransportLoadsWithoutSailingWhenTheMoveEndsInItsSeaZone() {
    final List<Unit> infantry = addInfantry(1);
    final Unit picked = addTransports(2).getLast();

    final Optional<SeaLift> lift = plan(List.of(sz5), sz5, infantry, List.of(picked));

    assertThat(lift.orElseThrow().moves()).hasSize(1);
    assertThat(usedTransports(lift)).containsOnly(picked);
  }

  @Test
  void waypointsChooseWhereToUnload() {
    final List<Unit> infantry = addInfantry(1);
    addTransports(1);

    final Optional<SeaLift> lift = plan(List.of(sz5, sz6, sz3), unitedKingdom, infantry, List.of());

    assertThat(lift.orElseThrow().route())
        .isEqualTo(new Route(germany, sz5, sz6, sz3, unitedKingdom));
  }

  @Test
  void unloadsFromSeaZoneWithoutEnemiesWhenItIsAsClose() {
    final Territory easternCanada = territory("Eastern Canada", gameData);
    final Territory sz1 = territory("1 Sea Zone", gameData);
    final Territory sz2 = territory("2 Sea Zone", gameData);
    final Territory sz8 = territory("8 Sea Zone", gameData);
    removeFrom(sz1, List.copyOf(sz1.getUnits()));
    removeFrom(easternCanada, List.copyOf(easternCanada.getUnits()));
    easternCanada.setOwner(germans);
    assertThat(sz2.getUnits()).isNotEmpty().noneMatch(it -> it.isOwnedBy(germans));
    final List<Unit> infantry = infantry(gameData).create(1, germans);
    addTo(easternCanada, infantry);
    addTo(sz1, transport(gameData).create(1, germans));

    final Optional<SeaLift> lift =
        new SeaLiftPlanner(gameData, germans, false, List.of())
            .plan(easternCanada, List.of(), unitedKingdom, infantry, List.of());

    assertThat(lift.orElseThrow().route())
        .isEqualTo(new Route(easternCanada, sz1, sz8, unitedKingdom));
  }

  @Test
  void combatMoveDoesNotUnloadInFriendlyLandWhenScramblingIsPossible() {
    final List<Unit> infantry = addInfantry(1);
    addTransports(1);
    assertThat(plan(norway, infantry)).isPresent();

    gameData.getProperties().set(Constants.SCRAMBLE_RULES_IN_EFFECT, true);

    assertThat(plan(norway, infantry)).isEmpty();
    assertThat(plan(unitedKingdom, infantry)).isPresent();
  }

  @Test
  void assaultWithoutWarshipDoesNotLandFromSeaZoneWithEnemySub() {
    gameData.getProperties().set(Constants.SUBMARINES_PREVENT_UNESCORTED_AMPHIBIOUS_ASSAULTS, true);
    gameData.getProperties().set(Constants.IGNORE_SUB_IN_MOVEMENT, true);
    final List<Unit> infantry = addInfantry(1);
    final Unit transport = addTransports(1).getFirst();
    addTo(sz6, submarine(gameData).create(1, unitedKingdom.getOwner()));
    final Route detour = new Route(germany, sz5, sz6, sz3, unitedKingdom);
    assertThat(plan(unitedKingdom, infantry).orElseThrow().route()).isEqualTo(detour);

    // Too little to sail past the sub.
    transport.setAlreadyMoved(BigDecimal.ONE);
    assertThat(plan(unitedKingdom, infantry)).isEmpty();

    addTo(sz6, destroyer(gameData).create(1, germans));
    assertThat(plan(unitedKingdom, infantry)).isPresent();
  }

  @Test
  void unitsThatCannotInvadeLeaveTheirPlaceToOthers() throws Exception {
    final List<Unit> infantry = addInfantry(1);
    final List<Unit> tanks = armour(gameData).create(1, germans);
    addTo(germany, tanks);
    addTransports(1);
    armour(gameData)
        .getUnitAttachment()
        .getPropertyOrThrow("canInvadeOnlyFrom")
        .setValue(new String[] {"none"});
    infantry(gameData).getUnitAttachment().getPropertyOrThrow("transportCost").setValue(3);

    final List<Unit> both = List.of(tanks.getFirst(), infantry.getFirst());

    assertThat(plan(unitedKingdom, both).orElseThrow().units()).isEqualTo(infantry);
  }

  @Test
  void navalBasesLetTransportsSailFartherInNonCombat() throws Exception {
    startStep("NonCombatMove");
    final List<Unit> infantry = addInfantry(1);
    addTransports(1).getFirst().setAlreadyMoved(new BigDecimal(2));
    final SeaLiftPlanner planner = new SeaLiftPlanner(gameData, germans, true, List.of());
    assertThat(planner.plan(germany, List.of(), sz6, infantry, List.of())).isEmpty();

    for (final Territory base : List.of(germany, norway)) {
      TerritoryAttachment.get(base).orElseThrow().getPropertyOrThrow("navalBase").setValue(true);
    }

    assertThat(planner.plan(germany, List.of(), sz6, infantry, List.of())).isPresent();
  }

  @Test
  void unitsThatNeedOthersToEnterStayBehind() throws Exception {
    final List<Unit> infantry = addInfantry(1);
    final List<Unit> tanks = armour(gameData).create(1, germans);
    addTo(germany, tanks);
    addTransports(2);
    armour(gameData)
        .getUnitAttachment()
        .getPropertyOrThrow("requiresUnitsToMove")
        .setValue(List.<String[]>of(new String[] {"factory"}));
    removeFrom(norway, List.copyOf(norway.getUnits()));
    final List<Unit> both = List.of(tanks.getFirst(), infantry.getFirst());

    assertThat(plan(norway, both).orElseThrow().units()).isEqualTo(infantry);
  }
}
