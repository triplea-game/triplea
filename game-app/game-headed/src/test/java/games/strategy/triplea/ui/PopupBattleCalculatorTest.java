package games.strategy.triplea.ui;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.americans;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.destroyer;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.japanese;
import static games.strategy.triplea.delegate.GameDataTestUtil.marine;
import static games.strategy.triplea.delegate.GameDataTestUtil.removeFrom;
import static games.strategy.triplea.delegate.GameDataTestUtil.transport;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.ui.panels.map.BattleOddsCard;
import games.strategy.triplea.xml.TestMapGameData;
import java.math.BigDecimal;
import java.util.List;
import java.util.function.Predicate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PopupBattleCalculatorTest extends AbstractClientSettingTestCase {
  private static final long TIMEOUT_MILLIS = 30_000;

  private final GameData gameData = TestMapGameData.REVISED.getGameData();
  private final Territory karelia = gameData.getMap().getTerritoryOrNull("Karelia S.S.R.");
  private final RecordingDisplay display = new RecordingDisplay();
  private PopupBattleCalculator popup;

  @BeforeEach
  void setUp() {
    // the standard calculator is the one that keeps a cancel for its next run
    ClientSetting.useBoundedContextBattleCalc.setValue(false);
    ClientSetting.popupBattleCalcSimulationCount.setValue(200);
    popup = PopupBattleCalculator.forHost(gameData, display);
  }

  @AfterEach
  void tearDown() {
    popup.shutDown();
  }

  @Test
  void noCardsWhileTheSettingIsAtItsDefault() throws InterruptedException {
    ClientSetting.popupBattleCalcSimulationCount.resetValue();
    popup.start(germans(gameData));

    moveInfantryIntoKarelia();
    Thread.sleep(500);

    assertThat(display.cards).isEmpty();
  }

  @Test
  void aMoveIntoABattleGetsOdds() throws InterruptedException {
    popup.start(germans(gameData));

    moveInfantryIntoKarelia();

    assertThat(awaitCards(cards -> cards.size() == 1 && !cards.getFirst().calculating()))
        .singleElement()
        .satisfies(card -> assertThat(card.attackerWinChance()).isBetween(0.0, 1.0));
  }

  @Test
  void aSecondMoveAfterTheOddsAreUpGetsNewOdds() throws InterruptedException {
    popup.start(germans(gameData));
    moveInfantryIntoKarelia();
    awaitCards(cards -> cards.size() == 1 && !cards.getFirst().calculating());

    // the calculator is idle now, which is when a cancel used to stick and void the next run
    moveInfantryIntoKarelia();

    assertThat(
            awaitCards(
                cards ->
                    cards.size() == 1
                        && cards.getFirst().attacker().fighting() == 6
                        && !cards.getFirst().calculating()))
        .singleElement()
        .satisfies(card -> assertThat(card.attacker().fighting()).isEqualTo(6))
        .satisfies(card -> assertThat(card.calculating()).isFalse());
  }

  @Test
  void hidingKeepsTheCardsSoTheirPlaceIsKept() throws InterruptedException {
    popup.start(germans(gameData));
    moveInfantryIntoKarelia();
    awaitCards(cards -> !cards.isEmpty());

    popup.toggleShownByPlayer();

    assertThat(display.visible).isFalse();
    assertThat(display.cards).isNotEmpty();
  }

  @Test
  void hideKeyDoesNothingWithoutCards() {
    popup.start(germans(gameData));

    popup.toggleShownByPlayer();

    assertThat(display.visible).isTrue();
  }

  @Test
  void marinesThatLandAfterTheCardsStartGetTheirLandingBonus() throws InterruptedException {
    ClientSetting.popupBattleCalcSimulationCount.setValue(1000);
    final GameData global = TestMapGameData.GLOBAL1940.getGameData();
    final GamePlayer japan = japanese(global);
    final GamePlayer usa = americans(global);
    global.performChange(
        ChangeFactory.relationshipChange(
            japan,
            usa,
            global.getRelationshipTracker().getRelationshipType(japan, usa),
            global.getRelationshipTypeList().getRelationshipType("War")));
    final Territory midway = global.getMap().getTerritoryOrNull("Midway");
    addTo(midway, infantry(global).create(2, usa));
    final Territory japanHome = global.getMap().getTerritoryOrNull("Japan");
    final List<Unit> marines = marine(global).create(2, japan);
    addTo(japanHome, marines);
    final RecordingDisplay globalDisplay = new RecordingDisplay();
    final PopupBattleCalculator globalPopup = PopupBattleCalculator.forHost(global, globalDisplay);
    try {
      globalPopup.start(japan);
      // let the first look at the board pass before anyone lands
      Thread.sleep(1000);

      marines.forEach(unit -> unit.setWasAmphibious(true).setAlreadyMoved(BigDecimal.ONE));
      removeFrom(japanHome, marines);
      addTo(midway, marines);

      // attacking at 2 instead of 1 against 2 defending infantry: about 45% instead of 21%
      assertThat(
              awaitCards(
                  globalDisplay, cards -> cards.size() == 1 && !cards.getFirst().calculating()))
          .singleElement()
          .satisfies(card -> assertThat(card.attackerWinChance()).isGreaterThan(0.33));
    } finally {
      globalPopup.shutDown();
    }
  }

  @Test
  void troopsAboardASunkTransportCountAsLost() throws InterruptedException {
    final Territory seaZone = gameData.getMap().getTerritoryOrNull("4 Sea Zone");
    removeFrom(seaZone, List.copyOf(seaZone.getUnits()));
    transport(gameData).getUnitAttachment().setDefense(0);
    final Unit loaded = transport(gameData).create(1, british(gameData)).getFirst();
    final List<Unit> cargo = infantry(gameData).create(2, british(gameData));
    cargo.forEach(unit -> unit.setTransportedBy(loaded));
    addTo(seaZone, List.of(loaded));
    addTo(seaZone, cargo);
    popup.start(germans(gameData));

    addTo(seaZone, fighter(gameData).create(2, germans(gameData)));

    // the transport costs 8 and each infantry 3, and nothing can hit the fighters
    assertThat(awaitCards(cards -> cards.size() == 1 && !cards.getFirst().calculating()))
        .singleElement()
        .satisfies(card -> assertThat(card.defender().fighting()).isEqualTo(3))
        .satisfies(card -> assertThat(card.tuvSwing()).isCloseTo(14, within(0.01)));
  }

  @Test
  void troopsLoadedAfterTheCardsStartGoDownWithTheirTransport() throws InterruptedException {
    final Territory seaZone = gameData.getMap().getTerritoryOrNull("4 Sea Zone");
    removeFrom(seaZone, List.copyOf(seaZone.getUnits()));
    // the destroyer always hits, and the transport is the attacker's weakest unit
    destroyer(gameData).getUnitAttachment().setDefense(6);
    addTo(seaZone, destroyer(gameData).create(1, british(gameData)));
    final Unit loaded = transport(gameData).create(1, germans(gameData)).getFirst();
    addTo(seaZone, List.of(loaded));
    addTo(seaZone, fighter(gameData).create(2, germans(gameData)));
    final List<Unit> cargo = infantry(gameData).create(2, germans(gameData));
    addTo(karelia, cargo);
    popup.start(germans(gameData));
    awaitCards(cards -> cards.size() == 1 && !cards.getFirst().calculating());

    removeFrom(karelia, cargo);
    cargo.forEach(unit -> unit.setTransportedBy(loaded));
    addTo(seaZone, cargo);

    assertThat(
            awaitCards(
                    cards ->
                        cards.size() == 1
                            && !cards.getFirst().calculating()
                            && cards.getFirst().attacker().fighting() == 5)
                .getFirst()
                .attacker()
                .surviving())
        .isLessThanOrEqualTo(2);
  }

  private void moveInfantryIntoKarelia() {
    final List<Unit> attackers = infantry(gameData).create(3, germans(gameData));
    attackers.forEach(unit -> unit.setAlreadyMoved(BigDecimal.ONE));
    addTo(karelia, attackers);
  }

  private List<BattleOddsCard> awaitCards(final Predicate<List<BattleOddsCard>> condition)
      throws InterruptedException {
    return awaitCards(display, condition);
  }

  private static List<BattleOddsCard> awaitCards(
      final RecordingDisplay display, final Predicate<List<BattleOddsCard>> condition)
      throws InterruptedException {
    final long deadline = System.currentTimeMillis() + TIMEOUT_MILLIS;
    while (!condition.test(display.cards) && System.currentTimeMillis() < deadline) {
      Thread.sleep(50);
    }
    return display.cards;
  }

  private static final class RecordingDisplay implements PopupBattleCalculator.CardDisplay {
    private volatile List<BattleOddsCard> cards = List.of();
    private volatile boolean visible = true;

    @Override
    public void setBattleOddsCards(final List<BattleOddsCard> cards) {
      this.cards = cards;
    }

    @Override
    public void setBattleOddsCardsVisible(final boolean visible) {
      this.visible = visible;
    }
  }
}
