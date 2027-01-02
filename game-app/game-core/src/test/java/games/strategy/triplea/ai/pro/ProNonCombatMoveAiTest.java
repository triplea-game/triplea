package games.strategy.triplea.ai.pro;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.americans;
import static games.strategy.triplea.delegate.GameDataTestUtil.armour;
import static games.strategy.triplea.delegate.GameDataTestUtil.artillery;
import static games.strategy.triplea.delegate.GameDataTestUtil.battleship;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.carrier;
import static games.strategy.triplea.delegate.GameDataTestUtil.destroyer;
import static games.strategy.triplea.delegate.GameDataTestUtil.factory;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.japanese;
import static games.strategy.triplea.delegate.GameDataTestUtil.makeGameLowLuck;
import static games.strategy.triplea.delegate.GameDataTestUtil.removeFrom;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.GameDataTestUtil.transport;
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
import games.strategy.triplea.ai.pro.data.ProPurchaseTerritory;
import games.strategy.triplea.ai.pro.data.ProTerritory;
import games.strategy.triplea.attachments.TerritoryAttachment;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.xml.TestMapGameData;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.sonatype.goodies.prefs.memory.MemoryPreferences;
import org.triplea.java.collections.CollectionUtils;

class ProNonCombatMoveAiTest {
  private final GameData gameData = TestMapGameData.LHTR.getGameData();
  private final IMoveDelegate moveDelegate = mock(IMoveDelegate.class);
  private final Territory japaneseFleetZone = territory("60 Sea Zone", gameData);
  private final Territory germanFleetZone = territory("45 Sea Zone", gameData);
  private final Territory loneShipZone = territory("8 Sea Zone", gameData);
  private final Territory unitedKingdom = territory("United Kingdom", gameData);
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
    moveNonCombat(player, plannedFactoryMoves, Map.of());
  }

  private void moveNonCombat(
      final GamePlayer player,
      final @Nullable Map<Territory, ProTerritory> plannedFactoryMoves,
      final Map<Territory, ProPurchaseTerritory> purchases) {
    gameData.getSequence().setRoundAndStep(1, "Non Combat Move", player);
    ai.prepareData(gameData);
    ai.getProData().initializeSimulation(ai, gameData, player);
    new ProNonCombatMoveAi(ai).doNonCombatMove(plannedFactoryMoves, purchases, moveDelegate);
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

  /// The Russian factory next to Eastern Europe draws all Germans east.
  @ParameterizedTest
  @CsvSource({"true, 6, 1", "true, 2, 0", "false, 6, 0"})
  void oneUnitStaysOnACoastOnlyIfALandingCanReachItAndItsIncomePaysForTheUnit(
      final boolean britishCanLand, final int income, final int staying) throws Exception {
    final Territory westernEurope = territory("Western Europe", gameData);
    TerritoryAttachment.getOrThrow(westernEurope).getPropertyOrThrow("production").setValue(income);
    final List<Unit> garrison = new ArrayList<>(infantry(gameData).create(4, germans(gameData)));
    addTo(westernEurope, garrison);
    addTo(territory("Belorussia", gameData), factory(gameData).create(1, russians(gameData)));
    if (britishCanLand) {
      addTo(territory("United Kingdom", gameData), infantry(gameData).create(2, british(gameData)));
      addTo(territory("7 Sea Zone", gameData), transport(gameData).create(1, british(gameData)));
    }

    moveNonCombat(germans(gameData));

    final ArgumentCaptor<MoveDescription> moves = ArgumentCaptor.forClass(MoveDescription.class);
    verify(moveDelegate, atLeast(0)).performMove(moves.capture());
    moves.getAllValues().forEach(move -> garrison.removeAll(move.getUnits()));
    assertThat(garrison).hasSize(staying);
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

  @Test
  void outmatchedFleetLeavesTogetherTowardTheStrongestFriendlyNavy() {
    setUpJapaneseFleetNearAmericanBattleships(8);

    moveNonCombat(japanese(gameData));

    assertThat(zonesAfterTheMovesOf(u -> true)).containsExactly(germanFleetZone);
  }

  @Test
  void fleetThatBeatsTheEnemyDoesNotRun() {
    setUpJapaneseFleetNearAmericanBattleships(1);

    moveNonCombat(japanese(gameData));

    assertThat(zonesAfterTheMovesOf(Matches.unitIsNotSeaTransport().and(Matches.unitIsSea())))
        .doesNotContain(germanFleetZone);
  }

  /// The Japanese income of the start position buys enough ships to make the fight about even. With
  /// Japan alone it doesn't.
  @Test
  void fleetStaysOnlyIfItsNextBuildMakesTheFightAboutEven() {
    setUpJapaneseFleetNearAmericanBattleships(4);
    moveNonCombat(japanese(gameData));
    assertThat(zonesAfterTheMovesOf(Matches.unitIsNotSeaTransport().and(Matches.unitIsSea())))
        .containsExactly(japaneseFleetZone);

    gameData.getMap().getTerritoriesOwnedBy(japanese(gameData)).stream()
        .filter(t -> !t.equals(territory("Japan", gameData)))
        .forEach(t -> t.setOwner(germans(gameData)));
    moveNonCombat(japanese(gameData));
    assertThat(zonesAfterTheMovesOf(u -> true)).containsExactly(germanFleetZone);
  }

  @Test
  void outmatchedFleetOfPlainHardDoesNotRun() {
    ai.stopGame();
    ai = new ProAi("Test Name", "Test Player Label", false);
    setUpJapaneseFleetNearAmericanBattleships(8);

    moveNonCombat(japanese(gameData));

    assertThat(zonesAfterTheMovesOf(Matches.unitIsNotSeaTransport().and(Matches.unitIsSea())))
        .isNotEqualTo(Set.of(germanFleetZone));
  }

  @Test
  void outmatchedFleetStaysWhereALandingWouldTakeTheCapital() {
    setUpJapaneseFleetNearAmericanBattleships(8);
    addAmericanLandingForce();
    addTo(territory("Japan", gameData), infantry(gameData).create(1, japanese(gameData)));

    moveNonCombat(japanese(gameData));

    assertThat(zonesAfterTheMovesOf(Matches.unitIsNotSeaTransport().and(Matches.unitIsSea())))
        .containsExactly(japaneseFleetZone);
  }

  @Test
  void carrierPlanesStayBehindToHoldAThreatenedCapital() {
    setUpJapaneseFleetNearAmericanBattleships(8);
    addAmericanLandingForce();
    addTo(territory("Japan", gameData), infantry(gameData).create(12, japanese(gameData)));

    moveNonCombat(japanese(gameData));

    assertThat(zonesAfterTheMovesOf(Matches.unitIsSea())).containsExactly(germanFleetZone);
    assertThat(zonesAfterTheMovesOf(Matches.unitIsAir()))
        .containsExactly(territory("Japan", gameData));
  }

  private void addAmericanLandingForce() {
    addTo(territory("62 Sea Zone", gameData), transport(gameData).create(3, americans(gameData)));
    addTo(
        territory("Soviet Far East", gameData), infantry(gameData).create(6, americans(gameData)));
  }

  /// The carrier holds two planes, and the German one can't leave it.
  @Test
  void alliedPlaneAboardTakesTheDeckSpaceOfAnOwnPlane() {
    setUpJapaneseFleetNearAmericanBattleships(8);
    addTo(japaneseFleetZone, fighter(gameData).create(1, germans(gameData)));

    moveNonCombat(japanese(gameData));

    assertThat(zonesAfterTheMovesOf(Matches.unitIsSea())).containsExactly(germanFleetZone);
    assertThat(unitsMovedTo(germanFleetZone))
        .filteredOn(Matches.unitIsAir().and(Matches.unitIsOwnedBy(japanese(gameData))))
        .hasSize(1);
  }

  /// The fighters could hold Manchuria, but the fleet is worth more and loses without them.
  @Test
  void planesLeaveCheapLandToFillTheDecksOfAFleetInReach() {
    final GamePlayer japanese = japanese(gameData);
    final Territory manchuria = territory("Manchuria", gameData);
    final List<Unit> planes = fighter(gameData).create(2, japanese);
    addTo(manchuria, planes);
    addTo(manchuria, infantry(gameData).create(1, japanese));
    addTo(territory("Buryatia S.S.R.", gameData), armour(gameData).create(2, russians(gameData)));
    addTo(japaneseFleetZone, battleship(gameData).create(2, japanese));
    addTo(japaneseFleetZone, carrier(gameData).create(1, japanese));
    addTo(territory("62 Sea Zone", gameData), battleship(gameData).create(4, americans(gameData)));

    moveNonCombat(japanese);

    final Set<Territory> fleetZones = zonesAfterTheMovesOf(Matches.unitIsSea());
    assertThat(fleetZones).hasSize(1);
    assertThat(unitsMovedTo(CollectionUtils.getAny(fleetZones))).containsAll(planes);
  }

  /// The fighter would make a bad attack on the fleet even worse, but the tanks take Manchuria
  /// without it.
  @Test
  void planeStaysOnLandThatNeedsItWhenTheFleetIsSafeWithoutIt() {
    final GamePlayer japanese = japanese(gameData);
    final Territory manchuria = territory("Manchuria", gameData);
    final Unit plane = fighter(gameData).create(japanese);
    addTo(manchuria, List.of(plane));
    addTo(manchuria, infantry(gameData).create(3, japanese));
    addTo(territory("Buryatia S.S.R.", gameData), armour(gameData).create(3, russians(gameData)));
    addTo(japaneseFleetZone, battleship(gameData).create(3, japanese));
    addTo(japaneseFleetZone, carrier(gameData).create(1, japanese));
    addTo(territory("62 Sea Zone", gameData), battleship(gameData).create(3, americans(gameData)));

    moveNonCombat(japanese);

    assertThat(zonesAfterTheMovesOf(Matches.unitIsSea())).hasSize(1);
    assertThat(zonesAfterTheMovesOf(plane::equals)).isEmpty();
  }

  /// The fighter could make the fleet safe near the Americans, but the factory needs it. They don't
  /// reach the coast of China.
  @Test
  void fleetLeavesAZoneWhereTheEnemyGainsForOneOutOfReach() {
    final GamePlayer japanese = japanese(gameData);
    final Territory manchuria = territory("Manchuria", gameData);
    addTo(manchuria, factory(gameData).create(1, japanese));
    addTo(manchuria, infantry(gameData).create(1, japanese));
    addTo(manchuria, fighter(gameData).create(1, japanese));
    addTo(territory("Buryatia S.S.R.", gameData), armour(gameData).create(1, russians(gameData)));
    addTo(japaneseFleetZone, battleship(gameData).create(3, japanese));
    addTo(japaneseFleetZone, carrier(gameData).create(2, japanese));
    final Territory americanZone = territory("62 Sea Zone", gameData);
    addTo(americanZone, battleship(gameData).create(2, americans(gameData)));
    addTo(americanZone, destroyer(gameData).create(4, americans(gameData)));

    moveNonCombat(japanese);

    assertThat(zonesAfterTheMovesOf(Matches.unitIsSea()))
        .containsExactly(territory("36 Sea Zone", gameData));
  }

  /// The Americans sink the battleship that has moved, with or without the others.
  @Test
  void shipsDoNotJoinAFleetThatIsLostEvenWithThem() {
    final GamePlayer japanese = japanese(gameData);
    final Unit movedShip = battleship(gameData).create(japanese);
    movedShip.setAlreadyMoved(BigDecimal.TWO);
    addTo(territory("57 Sea Zone", gameData), List.of(movedShip));
    addTo(japaneseFleetZone, battleship(gameData).create(1, japanese));
    addTo(japaneseFleetZone, carrier(gameData).create(1, japanese));
    addTo(japaneseFleetZone, destroyer(gameData).create(3, japanese));
    final Territory americanZone = territory("62 Sea Zone", gameData);
    addTo(americanZone, battleship(gameData).create(6, americans(gameData)));
    addTo(americanZone, destroyer(gameData).create(1, americans(gameData)));

    moveNonCombat(japanese);

    assertThat(zonesAfterTheMovesOf(Matches.unitIsSea()))
        .containsExactly(territory("36 Sea Zone", gameData));
  }

  /// The fighters fought in 62 Sea Zone and can go one zone further. The transports beside the
  /// carrier can't leave, and it would guard them.
  @Test
  void carrierGoesToCatchPlanesThatCanLandNowhereElse() {
    final GamePlayer japanese = japanese(gameData);
    final Territory battleZone = territory("62 Sea Zone", gameData);
    final List<Unit> planes = fighter(gameData).create(2, japanese);
    planes.forEach(plane -> plane.setAlreadyMoved(BigDecimal.valueOf(3)));
    addTo(battleZone, planes);
    final Territory carrierZone = territory("36 Sea Zone", gameData);
    addTo(carrierZone, carrier(gameData).create(1, japanese));
    final List<Unit> transports = transport(gameData).create(3, japanese);
    transports.forEach(transport -> transport.setAlreadyMoved(BigDecimal.TWO));
    addTo(territory("48 Sea Zone", gameData), transports);
    addTo(territory("47 Sea Zone", gameData), destroyer(gameData).create(1, americans(gameData)));

    moveNonCombat(japanese);

    assertThat(unitsMovedTo(japaneseFleetZone))
        .containsAll(planes)
        .containsAll(carrierZone.getUnits());
  }

  /// One fighter isn't enough to hold the zone, so both have to land there.
  @Test
  void idlePlanesLandOnTheCarrierOfAnAllyThatHoldsWithThem() {
    final GamePlayer germans = germans(gameData);
    final Territory alliedZone = territory("16 Sea Zone", gameData);
    addTo(alliedZone, battleship(gameData).create(1, japanese(gameData)));
    addTo(alliedZone, carrier(gameData).create(1, japanese(gameData)));
    addTo(territory("Caucasus", gameData), fighter(gameData).create(4, british(gameData)));
    final Territory southernEurope = territory("Southern Europe", gameData);
    final List<Unit> fighters = fighter(gameData).create(2, germans);
    addTo(southernEurope, fighters);
    addTo(southernEurope, infantry(gameData).create(8, germans));

    moveNonCombat(germans);

    assertThat(unitsMovedTo(alliedZone)).containsAll(fighters);
  }

  /// The nearest zone next to the infantry holds an enemy unit, so nothing can load there.
  @Test
  void transportLoadsInAZoneWithoutEnemyUnits() {
    final GamePlayer british = british(gameData);
    addTo(territory("Germany", gameData), factory(gameData).create(1, germans(gameData)));
    addTo(territory("9 Sea Zone", gameData), transport(gameData).create(1, germans(gameData)));
    addTo(territory("12 Sea Zone", gameData), transport(gameData).create(1, british));
    final List<Unit> cargo = infantry(gameData).create(2, british);
    addTo(territory("Eastern Canada", gameData), cargo);

    moveNonCombat(british);

    assertThat(unitsMovedTo(territory("1 Sea Zone", gameData))).containsAll(cargo);
  }

  /// The fighters have one move left, so they can only land in Western Europe.
  @Test
  void infantryProtectsPlanesThatHaveOneLandingPlaceLeft() {
    final GamePlayer germans = germans(gameData);
    territory("Algeria", gameData).setOwner(british(gameData));
    final List<Unit> fighters = fighter(gameData).create(2, germans);
    fighters.forEach(u -> u.setAlreadyMoved(BigDecimal.valueOf(3)));
    addTo(territory("13 Sea Zone", gameData), fighters);
    addTo(territory("Germany", gameData), infantry(gameData).create(10, germans));
    addTo(unitedKingdom, infantry(gameData).create(8, british(gameData)));
    addTo(loneShipZone, transport(gameData).create(4, british(gameData)));

    moveNonCombat(germans);

    assertThat(unitsMovedTo(territory("Western Europe", gameData)))
        .containsAll(fighters)
        .hasSizeGreaterThan(fighters.size() + 1);
  }

  @Test
  void planesDoNotDefendAFactoryThatFallsEvenWithThem() {
    assertThat(planesSentToDefendAFactoryAgainst(19)).isEmpty();
  }

  @Test
  void planesDefendAFactoryThatTheyHelpToHold() {
    assertThat(planesSentToDefendAFactoryAgainst(17)).isNotEmpty();
  }

  /// Eight infantry that can't move guard the factory, and two fighters can reach it.
  private List<Unit> planesSentToDefendAFactoryAgainst(final int russianInfantry) {
    final GamePlayer germans = germans(gameData);
    final Territory caucasus = territory("Caucasus", gameData);
    caucasus.setOwner(germans);
    final List<Unit> garrison = infantry(gameData).create(8, germans);
    garrison.forEach(u -> u.setAlreadyMoved(BigDecimal.ONE));
    addTo(caucasus, garrison);
    addTo(caucasus, factory(gameData).create(1, germans));
    addTo(territory("Germany", gameData), fighter(gameData).create(2, germans));
    addTo(
        territory("Russia", gameData),
        infantry(gameData).create(russianInfantry, russians(gameData)));

    moveNonCombat(germans);

    return unitsMovedTo(caucasus);
  }

  @Test
  void infantryStaysOutOfATerritoryThatFallsEvenWithIt() {
    assertThat(infantrySentToEasternEuropeAgainst(13)).isEmpty();
  }

  @Test
  void infantryReinforcesATerritoryThatItHelpsToHold() {
    assertThat(infantrySentToEasternEuropeAgainst(4)).isNotEmpty();
  }

  /// Two infantry that can't move guard Eastern Europe. The ten in the Balkans can join them.
  private List<Unit> infantrySentToEasternEuropeAgainst(final int russianTanks) {
    final GamePlayer germans = germans(gameData);
    final Territory easternEurope = territory("Eastern Europe", gameData);
    final Territory germany = territory("Germany", gameData);
    addTo(easternEurope, infantry(gameData).create(2, germans));
    addTo(germany, infantry(gameData).create(10, germans));
    easternEurope.getUnits().forEach(u -> u.setAlreadyMoved(BigDecimal.ONE));
    germany.getUnits().forEach(u -> u.setAlreadyMoved(BigDecimal.ONE));
    addTo(territory("Balkans", gameData), infantry(gameData).create(10, germans));
    addTo(
        territory("Karelia S.S.R.", gameData),
        armour(gameData).create(russianTanks, russians(gameData)));

    moveNonCombat(germans);

    return unitsMovedTo(easternEurope);
  }

  @Test
  void atMostTwoInfantryGuardATerritoryThatFallsAnyway() {
    assertThat(infantrySentToWesternCanadaAgainst(4)).hasSizeLessThanOrEqualTo(2);
  }

  @Test
  void allInfantryMovesToATerritoryThatHolds() {
    assertThat(infantrySentToWesternCanadaAgainst(1)).hasSize(5);
  }

  /// With all five fighters, Western Canada holds against four transports, but none goes first.
  private List<Unit> infantrySentToWesternCanadaAgainst(final int japaneseTransports) {
    final GamePlayer americans = americans(gameData);
    final GamePlayer japanese = japanese(gameData);
    final Territory westernUnitedStates = territory("Western United States", gameData);
    final Territory japan = territory("Japan", gameData);
    addTo(westernUnitedStates, infantry(gameData).create(10, americans));
    westernUnitedStates.getUnits().forEach(u -> u.setAlreadyMoved(BigDecimal.ONE));
    addTo(westernUnitedStates, infantry(gameData).create(5, americans));
    addTo(westernUnitedStates, fighter(gameData).create(5, americans));
    addTo(japan, factory(gameData).create(1, japanese));
    addTo(japan, infantry(gameData).create(japaneseTransports, japanese));
    addTo(japan, armour(gameData).create(japaneseTransports, japanese));
    addTo(japaneseFleetZone, transport(gameData).create(japaneseTransports, japanese));

    moveNonCombat(americans);

    return CollectionUtils.getMatches(
        unitsMovedTo(territory("Western Canada", gameData)), Matches.unitIsLand());
  }

  @Test
  void aFactoryBoughtThisTurnIsGuardedAgainstALanding() {
    final Territory westernCanada = territory("Western Canada", gameData);
    final ProPurchaseTerritory purchase =
        new ProPurchaseTerritory(westernCanada, gameData, british(gameData), 0);
    purchase
        .getCanPlaceTerritories()
        .get(0)
        .getPlaceUnits()
        .addAll(factory(gameData).create(1, british(gameData)));

    assertThat(britishSentToWesternCanadaWith(Map.of(westernCanada, purchase)))
        .hasSizeGreaterThan(2);
  }

  @Test
  void fewGuardLandWithoutAFactoryAgainstALanding() {
    assertThat(britishSentToWesternCanadaWith(Map.of())).hasSizeLessThanOrEqualTo(1);
  }

  /// Six British infantry stand in the Western United States. A Japanese factory in Mexico keeps
  /// them there. Two Japanese transports can land in Western Canada.
  private List<Unit> britishSentToWesternCanadaWith(
      final Map<Territory, ProPurchaseTerritory> purchases) {
    final GamePlayer japanese = japanese(gameData);
    final Territory japan = territory("Japan", gameData);
    addTo(
        territory("Western United States", gameData),
        infantry(gameData).create(6, british(gameData)));
    territory("Mexico", gameData).setOwner(japanese);
    addTo(territory("Mexico", gameData), factory(gameData).create(1, japanese));
    addTo(japan, infantry(gameData).create(2, japanese));
    addTo(japan, armour(gameData).create(2, japanese));
    addTo(japaneseFleetZone, transport(gameData).create(2, japanese));

    moveNonCombat(british(gameData), null, purchases);

    return unitsMovedTo(territory("Western Canada", gameData));
  }

  /// One or two tanks more would hold both factories for sure.
  @Test
  void anotherFactoryGetsWhatTheCapitalDoesNotNeed() {
    assertThat(tanksSentToEasternEurope(17, 3)).hasSizeGreaterThan(2);
  }

  /// The tanks stand in the Balkans, next to Germany and Eastern Europe, which both have a factory.
  private List<Unit> tanksSentToEasternEurope(final int tanks, final int russians) {
    final GamePlayer germans = germans(gameData);
    final Territory easternEurope = territory("Eastern Europe", gameData);
    final Territory westernEurope = territory("Western Europe", gameData);
    final Territory karelia = territory("Karelia S.S.R.", gameData);
    addTo(territory("Germany", gameData), factory(gameData).create(1, germans));
    addTo(easternEurope, factory(gameData).create(1, germans));
    addTo(territory("Balkans", gameData), armour(gameData).create(tanks, germans));
    westernEurope.setOwner(british(gameData));
    addTo(westernEurope, infantry(gameData).create(5, british(gameData)));
    addTo(westernEurope, armour(gameData).create(5, british(gameData)));
    territory("Belorussia", gameData).setOwner(russians(gameData));
    addTo(karelia, infantry(gameData).create(russians, russians(gameData)));
    addTo(karelia, armour(gameData).create(russians, russians(gameData)));

    moveNonCombat(germans);

    return unitsMovedTo(easternEurope);
  }

  @Test
  void landUnitsStayWithAlliedPlanesThatTheyKeepAlive() {
    assertThat(britishLeavingAmericanFightersAgainst(3)).hasSizeLessThanOrEqualTo(1);
  }

  @Test
  void landUnitsLeaveAlliedPlanesThatAreLostAnyway() {
    assertThat(britishLeavingAmericanFightersAgainst(5)).hasSizeGreaterThan(1);
  }

  /// Four British infantry and two American fighters stand in Western Canada. A Japanese factory
  /// in Mexico draws the infantry south. Three are enough against three transports.
  private List<Unit> britishLeavingAmericanFightersAgainst(final int japaneseTransports) {
    final GamePlayer americans = americans(gameData);
    final GamePlayer japanese = japanese(gameData);
    final Territory westernCanada = territory("Western Canada", gameData);
    final Territory japan = territory("Japan", gameData);
    final List<Unit> britishInfantry = infantry(gameData).create(4, british(gameData));
    addTo(westernCanada, britishInfantry);
    addTo(westernCanada, fighter(gameData).create(2, americans));
    addTo(territory("Western United States", gameData), infantry(gameData).create(9, americans));
    addTo(territory("Central United States", gameData), infantry(gameData).create(9, americans));
    territory("Mexico", gameData).setOwner(japanese);
    addTo(territory("Mexico", gameData), factory(gameData).create(1, japanese));
    addTo(japan, infantry(gameData).create(japaneseTransports, japanese));
    addTo(japan, armour(gameData).create(japaneseTransports, japanese));
    addTo(japaneseFleetZone, transport(gameData).create(japaneseTransports, japanese));

    moveNonCombat(british(gameData));

    final ArgumentCaptor<MoveDescription> moves = ArgumentCaptor.forClass(MoveDescription.class);
    verify(moveDelegate, atLeast(0)).performMove(moves.capture());
    return moves.getAllValues().stream()
        .flatMap(move -> move.getUnits().stream())
        .filter(britishInfantry::contains)
        .toList();
  }

  /// The fighters have two moves left. Only Japanese fighters reach Yakut, and shooting some down
  /// makes up for a part of the loss. In Western Canada ten tanks can land.
  @Test
  void planesWithoutASafePlaceLandWhereTheEnemyGainsLeast() {
    final GamePlayer americans = americans(gameData);
    final GamePlayer japanese = japanese(gameData);
    final List<Unit> fighters = fighter(gameData).create(2, americans);
    fighters.forEach(u -> u.setAlreadyMoved(BigDecimal.valueOf(2)));
    addTo(territory("62 Sea Zone", gameData), fighters);
    List.of("Alaska", "Buryatia S.S.R.", "Soviet Far East")
        .forEach(name -> territory(name, gameData).setOwner(japanese));
    addTo(territory("Western Canada", gameData), infantry(gameData).create(1, british(gameData)));
    addTo(territory("Japan", gameData), armour(gameData).create(10, japanese));
    addTo(japaneseFleetZone, transport(gameData).create(5, japanese));
    addTo(territory("Manchuria", gameData), fighter(gameData).create(6, japanese));

    moveNonCombat(americans);

    assertThat(unitsMovedTo(territory("Yakut S.S.R.", gameData))).containsAll(fighters);
  }

  private List<Unit> unitsMovedTo(final Territory zone) {
    final ArgumentCaptor<MoveDescription> moves = ArgumentCaptor.forClass(MoveDescription.class);
    verify(moveDelegate, atLeast(0)).performMove(moves.capture());
    return moves.getAllValues().stream()
        .filter(move -> move.getRoute().getEnd().equals(zone))
        .flatMap(move -> move.getUnits().stream())
        .toList();
  }

  /// Two battleships, a carrier with two fighters, and a transport with an infantry aboard.
  private void setUpJapaneseFleetNearAmericanBattleships(final int battleships) {
    final GamePlayer japanese = japanese(gameData);
    addTo(territory("Japan", gameData), factory(gameData).create(1, japanese));
    final Unit loadedTransport = transport(gameData).create(japanese);
    final Unit cargo = infantry(gameData).create(japanese);
    cargo.setTransportedBy(loadedTransport);
    addTo(japaneseFleetZone, List.of(loadedTransport, cargo));
    addTo(japaneseFleetZone, battleship(gameData).create(2, japanese));
    addTo(japaneseFleetZone, carrier(gameData).create(1, japanese));
    addTo(japaneseFleetZone, fighter(gameData).create(2, japanese));
    addTo(
        territory("62 Sea Zone", gameData),
        battleship(gameData).create(battleships, americans(gameData)));
    addTo(territory("45 Sea Zone", gameData), battleship(gameData).create(4, germans(gameData)));
  }

  private Set<Territory> zonesAfterTheMovesOf(final Predicate<Unit> condition) {
    final Map<Unit, Territory> positions = new HashMap<>();
    japaneseFleetZone.getMatches(condition).forEach(u -> positions.put(u, japaneseFleetZone));
    final ArgumentCaptor<MoveDescription> moves = ArgumentCaptor.forClass(MoveDescription.class);
    verify(moveDelegate, atLeast(0)).performMove(moves.capture());
    moves
        .getAllValues()
        .forEach(
            move ->
                move.getUnits().stream()
                    .filter(condition)
                    .forEach(u -> positions.put(u, move.getRoute().getEnd())));
    return Set.copyOf(positions.values());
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
