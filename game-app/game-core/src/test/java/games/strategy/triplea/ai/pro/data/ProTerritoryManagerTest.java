package games.strategy.triplea.ai.pro.data;

import static games.strategy.triplea.delegate.GameDataTestUtil.aaGun;
import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.armour;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.factory;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.japanese;
import static games.strategy.triplea.delegate.GameDataTestUtil.removeFrom;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.GameDataTestUtil.transport;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.MutableProperty;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.Constants;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.attachments.TerritoryAttachment;
import games.strategy.triplea.attachments.TerritoryEffectAttachment;
import games.strategy.triplea.delegate.GameDataTestUtil;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.TerritoryEffectHelper;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class ProTerritoryManagerTest {

  @Test
  void airUnitIsNotPlannedIntoTerritoryThatBarsItsType() throws Exception {
    final GameData data = TestMapGameData.DELEGATE_TEST.getGameData();
    final GamePlayer british = british(data);
    final Territory eastCanada = data.getMap().getTerritoryOrThrow("East Canada");
    final Territory westCanada = data.getMap().getTerritoryOrThrow("West Canada");
    final Unit plane = fighter(data).create(1, british).get(0);
    addTo(eastCanada, List.of(plane));
    final var marsh =
        TerritoryEffectAttachment.get(
            TerritoryEffectHelper.getEffects(westCanada).iterator().next());
    marsh.getPropertyOrThrow("unitsNotAllowed").setValue(List.of(fighter(data)));

    final ProTerritoryManager manager = planDefense(data, british);

    assertThat(manager.getDefendOptions().getUnitMoveMap().get(plane)).doesNotContain(westCanada);
    assertThat(manager.getDefendOptions().getUnitMoveMap().get(plane)).contains(eastCanada);
  }

  @Test
  void airUnitIsPlannedIntoTerritoryThatBarsOtherTypes() {
    final GameData data = TestMapGameData.DELEGATE_TEST.getGameData();
    final GamePlayer british = british(data);
    final Territory eastCanada = data.getMap().getTerritoryOrThrow("East Canada");
    final Territory westCanada = data.getMap().getTerritoryOrThrow("West Canada");
    final Unit plane = fighter(data).create(1, british).get(0);
    addTo(eastCanada, List.of(plane));

    final ProTerritoryManager manager = planDefense(data, british);

    assertThat(manager.getDefendOptions().getUnitMoveMap().get(plane)).contains(westCanada);
  }

  @Test
  void loadedTransportIsNotPlannedIntoSeaZoneThatBarsItsType() throws Exception {
    final GameData data = TestMapGameData.DELEGATE_TEST.getGameData();
    final GamePlayer british = british(data);
    final Territory northSea = territory("North Sea Zone", data);
    final Territory eastCanadaSea = territory("East Canada Sea Zone", data);
    final Territory westSpainSea = territory("West Spain Sea Zone", data);
    final Unit loadedTransport = transport(data).create(british);
    final Unit cargo = infantry(data).create(british);
    cargo.setTransportedBy(loadedTransport);
    addTo(northSea, List.of(loadedTransport, cargo));
    barTransportsFrom(eastCanadaSea, data);

    final Set<Territory> seaMoves =
        planDefense(data, british).getDefendOptions().getTransportList().stream()
            .filter(t -> t.getTransport().equals(loadedTransport))
            .flatMap(t -> t.getSeaTransportMap().keySet().stream())
            .collect(Collectors.toSet());

    assertThat(seaMoves).contains(northSea, westSpainSea).doesNotContain(eastCanadaSea);
  }

  @Test
  void transportThatStartsTheTurnLoadedCanAssaultAnEnemyCoast() {
    final GamePlayer british = british(transportData);
    final Territory france = territory("France", transportData);
    final Unit loadedTransport = transport(transportData).create(british);
    final Unit cargo = infantry(transportData).create(british);
    cargo.setTransportedBy(loadedTransport);
    addTo(territory("6 Sea Zone", transportData), List.of(loadedTransport, cargo));
    transportData.getSequence().setRoundAndStep(1, "Combat Move", british);

    final ProData proData = new ProData();
    proData.initializeSimulation(null, transportData, british);
    final ProTerritoryManager manager = new ProTerritoryManager(null, proData);
    manager.populateAttackOptions();

    assertThat(manager.getAttackOptions().getTransportList())
        .filteredOn(t -> t.getTransport().equals(loadedTransport))
        .flatExtracting(t -> t.getTransportMap().keySet())
        .contains(france);
  }

  @Test
  void transportWithAnAaGunAboardCannotAssaultAnEnemyCoast() {
    final GamePlayer british = british(transportData);
    final Unit loadedTransport = transport(transportData).create(british);
    final Unit infantry = infantry(transportData).create(british);
    final Unit aaGun = aaGun(transportData).create(british);
    infantry.setTransportedBy(loadedTransport);
    aaGun.setTransportedBy(loadedTransport);
    addTo(territory("6 Sea Zone", transportData), List.of(loadedTransport, infantry, aaGun));
    transportData.getSequence().setRoundAndStep(1, "Combat Move", british);

    final ProData proData = new ProData();
    proData.initializeSimulation(null, transportData, british);
    final ProTerritoryManager manager = new ProTerritoryManager(null, proData);
    manager.populateAttackOptions();

    assertThat(manager.getAttackOptions().getTransportList())
        .filteredOn(t -> t.getTransport().equals(loadedTransport))
        .flatExtracting(t -> t.getTransportMap().keySet())
        .isEmpty();
  }

  @Test
  void enemyTransportThatIsLoadedThreatensTheCoastItCanReach() {
    final GamePlayer british = british(transportData);
    final Territory france = territory("France", transportData);
    final Unit loadedTransport = transport(transportData).create(british);
    final Unit cargo = infantry(transportData).create(british);
    cargo.setTransportedBy(loadedTransport);
    addTo(territory("6 Sea Zone", transportData), List.of(loadedTransport, cargo));

    final ProData proData = new ProData();
    proData.initializeSimulation(null, transportData, germans(transportData));
    final ProTerritoryManager manager = new ProTerritoryManager(null, proData);
    manager.populateEnemyAttackOptions(List.of(), List.of(france));

    assertThat(manager.getEnemyAttackOptions().getMax(france).getMaxAmphibUnits()).contains(cargo);
  }

  /// The empty transport has to sail home for the infantry. The tank is next to it on its way back.
  @Test
  void enemyTransportFetchesUnitsAshoreRatherThanAnotherTransportsCargo() {
    final GamePlayer british = british(transportData);
    final Territory europe = territory("Northwestern Europe", transportData);
    final Territory britain = territory("United Kingdom", transportData);
    removeFrom(britain, britain.getUnits());
    final List<Unit> ashore = infantry(transportData).create(2, british);
    addTo(britain, ashore);
    final List<Unit> transports = transport(transportData).create(2, british);
    final Unit cargo = armour(transportData).create(british);
    cargo.setTransportedBy(transports.get(0));
    final Territory zone = territory("5 Sea Zone", transportData);
    removeFrom(zone, zone.getUnits());
    addTo(zone, transports);
    addTo(zone, List.of(cargo));

    final ProData proData = new ProData();
    proData.initializeSimulation(null, transportData, germans(transportData));
    final ProTerritoryManager manager = new ProTerritoryManager(null, proData);
    manager.populateEnemyAttackOptions(List.of(), List.of(europe));

    assertThat(manager.getEnemyAttackOptions().getMax(europe).getMaxAmphibUnits())
        .contains(cargo, ashore.get(0), ashore.get(1))
        .doesNotHaveDuplicates();
  }

  private static void barTransportsFrom(final Territory seaZone, final GameData data)
      throws Exception {
    final var marsh = TerritoryEffectHelper.getEffects(territory("West Canada", data));
    TerritoryEffectAttachment.get(marsh.iterator().next())
        .getPropertyOrThrow("unitsNotAllowed")
        .setValue(List.of(transport(data)));
    final var attachment =
        new TerritoryAttachment(Constants.TERRITORY_ATTACHMENT_NAME, seaZone, data);
    attachment.getPropertyOrThrow("territoryEffect").setValue(List.copyOf(marsh));
    seaZone.addAttachment(Constants.TERRITORY_ATTACHMENT_NAME, attachment);
  }

  @Test
  void trainIsNotPlannedAlongTrackThatLacksRail() {
    final GameData tww = TestMapGameData.TWW.getGameData();
    final GamePlayer germans = GameDataTestUtil.germany(tww);
    final Territory berlin = tww.getMap().getTerritoryOrThrow("Berlin");
    final Territory easternGermany = tww.getMap().getTerritoryOrThrow("Eastern Germany");
    final Unit train = GameDataTestUtil.germanTrain(tww).create(1, germans).get(0);
    addTo(berlin, List.of(train));

    final Set<Territory> moves =
        planDefense(tww, germans).getDefendOptions().getUnitMoveMap().get(train);

    assertThat(moves).doesNotContain(easternGermany);
  }

  @Test
  void trainIsPlannedAlongTrackThatHoldsRailAtBothEnds() {
    final GameData tww = TestMapGameData.TWW.getGameData();
    final GamePlayer germans = GameDataTestUtil.germany(tww);
    final Territory berlin = tww.getMap().getTerritoryOrThrow("Berlin");
    final Territory easternGermany = tww.getMap().getTerritoryOrThrow("Eastern Germany");
    final Unit train = GameDataTestUtil.germanTrain(tww).create(1, germans).get(0);
    addTo(berlin, List.of(train));
    addTo(berlin, GameDataTestUtil.germanRail(tww).create(1, germans));
    addTo(easternGermany, GameDataTestUtil.germanRail(tww).create(1, germans));

    final Set<Territory> moves =
        planDefense(tww, germans).getDefendOptions().getUnitMoveMap().get(train);

    assertThat(moves).contains(easternGermany);
  }

  private static ProTerritoryManager planDefense(final GameData data, final GamePlayer player) {
    final ProData proData = new ProData();
    proData.initializeSimulation(null, data, player);
    final ProTerritoryManager manager = new ProTerritoryManager(null, proData);
    manager.populateDefenseOptions(List.of());
    return manager;
  }

  private final GameData transportData = TestMapGameData.WW2V3_1941.getGameData();
  private final Territory baltic = territory("5 Sea Zone", transportData);
  private final Unit transport = transport(transportData).create(germans(transportData));

  private ProTerritoryManager nonCombatDefendOptions() {
    transportData.getSequence().setRoundAndStep(1, "Non Combat Move", germans(transportData));
    addTo(baltic, List.of(transport));
    addTo(
        territory("Germany", transportData),
        infantry(transportData).create(1, germans(transportData)));
    return planDefense(transportData, germans(transportData));
  }

  private boolean plansToLoad(final ProTerritoryManager manager) {
    return manager.getDefendOptions().getTransportList().stream()
        .filter(t -> t.getTransport().equals(transport))
        .anyMatch(t -> !t.getSeaTransportMap().isEmpty());
  }

  @Test
  void transportPlansToLoadAfterCombatWhenNotBarred() {
    assertThat(plansToLoad(nonCombatDefendOptions())).isTrue();
  }

  @Test
  void transportThatFoughtDoesNotPlanToLoadInNonCombat()
      throws MutableProperty.InvalidValueException {
    transport.getProperty(Unit.PropertyName.WAS_IN_COMBAT).orElseThrow().setValue(true);

    assertThat(plansToLoad(nonCombatDefendOptions())).isFalse();
  }

  /**
   * The Japanese (moving after the Germans) have a loaded transport next to the Suez Canal, and the
   * canal's far side borders a target (a factory in Persia). The canal is only open to them if the
   * Germans take Anglo Egypt first.
   */
  private static void setUpJapaneseTransportAtSuez(final GameData data) {
    removeFrom(territory("15 Sea Zone", data), territory("15 Sea Zone", data).getUnits());
    removeFrom(territory("34 Sea Zone", data), territory("34 Sea Zone", data).getUnits());
    addTo(territory("15 Sea Zone", data), transport(data).create(1, japanese(data)));
    addTo(territory("Turkey", data), infantry(data).create(2, japanese(data)));
    addTo(territory("Persia", data), factory(data).create(1, british(data)));
  }

  private static boolean japaneseCanLandAmphibiouslyAtPersia(
      final GameData data, final Territory... clearedTerritories) {
    return !japaneseLandingAt(territory("Persia", data), data, clearedTerritories).isEmpty();
  }

  private static List<Unit> japaneseLandingAt(
      final Territory target, final GameData data, final Territory... clearedTerritories) {
    final ProData proData = new ProData();
    proData.initializeSimulation(null, data, british(data));
    final ProTerritoryManager manager = new ProTerritoryManager(null, proData);
    manager.populateEnemyAttackOptions(List.of(clearedTerritories), List.of(target));
    return manager.getEnemyAttackOptions().getAll(target).stream()
        .flatMap(options -> options.getMaxAmphibUnits().stream())
        .filter(unit -> unit.isOwnedBy(japanese(data)))
        .toList();
  }

  @Test
  void enemyAmphibiousThreatThroughCanalIsMissedWhenNoAllyCanOpenIt() {
    final GameData revised = TestMapGameData.REVISED.getGameData();
    setUpJapaneseTransportAtSuez(revised);
    for (final String borderTerritory : List.of("Anglo Egypt", "Trans-Jordan")) {
      addTo(territory(borderTerritory, revised), infantry(revised).create(40, british(revised)));
    }

    assertThat(japaneseCanLandAmphibiouslyAtPersia(revised)).isFalse();
  }

  @Test
  void ownUnitsInClearedTerritoryKeepCanalClosed() {
    final GameData revised = TestMapGameData.REVISED.getGameData();
    final Territory angloEgypt = territory("Anglo Egypt", revised);
    setUpJapaneseTransportAtSuez(revised);
    addTo(angloEgypt, infantry(revised).create(40, british(revised)));

    assertThat(japaneseCanLandAmphibiouslyAtPersia(revised, angloEgypt)).isFalse();
  }

  @Test
  void clearedUnitsOfAThirdSideDoNotKeepCanalClosed() {
    final GameData revised = TestMapGameData.REVISED.getGameData();
    final GamePlayer russians = russians(revised);
    final Territory angloEgypt = territory("Anglo Egypt", revised);
    setUpJapaneseTransportAtSuez(revised);
    revised
        .getRelationshipTracker()
        .setRelationship(
            british(revised),
            russians,
            revised.getRelationshipTypeList().getDefaultWarRelationship());
    removeFrom(angloEgypt, angloEgypt.getUnits());
    angloEgypt.setOwner(russians);
    addTo(angloEgypt, infantry(revised).create(40, russians));

    assertThat(japaneseCanLandAmphibiouslyAtPersia(revised, angloEgypt)).isTrue();
  }

  @Test
  void enemyAmphibiousThreatThroughCanalIsMissedWhenOnlyAirCanAttackIt() {
    final GameData revised = TestMapGameData.REVISED.getGameData();
    setUpJapaneseTransportAtSuez(revised);
    for (final Territory t : revised.getMap().getTerritories()) {
      removeFrom(
          t, t.getMatches(Matches.unitIsOwnedBy(germans(revised)).and(Matches.unitIsLand())));
    }
    addTo(territory("Libya", revised), fighter(revised).create(20, germans(revised)));

    assertThat(japaneseCanLandAmphibiouslyAtPersia(revised)).isFalse();
  }

  @Test
  void enemyAmphibiousThreatCountsCanalAnEarlierAllyCanOpen() {
    final GameData revised = TestMapGameData.REVISED.getGameData();
    setUpJapaneseTransportAtSuez(revised);

    assertThat(japaneseCanLandAmphibiouslyAtPersia(revised)).isTrue();
  }

  @Test
  void transportThatNeedsNoCanalCarriesOneLoadWhenAnAllyCanOpenOne() {
    final GameData revised = TestMapGameData.REVISED.getGameData();
    final Territory transJordan = territory("Trans-Jordan", revised);
    removeFrom(territory("15 Sea Zone", revised), territory("15 Sea Zone", revised).getUnits());
    addTo(territory("14 Sea Zone", revised), transport(revised).create(1, japanese(revised)));
    addTo(territory("Southern Europe", revised), infantry(revised).create(6, japanese(revised)));
    addTo(transJordan, factory(revised).create(1, british(revised)));

    assertThat(japaneseLandingAt(transJordan, revised)).hasSize(2);
  }

  @Test
  void mapWithoutCanalsHasNoCanalLandTerritories() {
    final GameData noCanals = TestMapGameData.DELEGATE_TEST.getGameData();

    assertThat(ProTerritoryManager.getCanalLandTerritories(noCanals.getMap())).isEmpty();
  }

  @Test
  void suezBorderTerritoriesAreCanalLandTerritories() {
    final GameData revised = TestMapGameData.REVISED.getGameData();

    assertThat(ProTerritoryManager.getCanalLandTerritories(revised.getMap()))
        .contains(territory("Anglo Egypt", revised), territory("Trans-Jordan", revised));
  }
}
