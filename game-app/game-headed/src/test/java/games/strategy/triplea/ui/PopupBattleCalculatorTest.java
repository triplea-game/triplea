package games.strategy.triplea.ui;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.americans;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.japanese;
import static games.strategy.triplea.delegate.GameDataTestUtil.marine;
import static games.strategy.triplea.delegate.GameDataTestUtil.removeFrom;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameStep;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.triplea.odds.calculator.BattleOddsOptions;
import games.strategy.triplea.odds.calculator.BattleOddsOptions.LossOrder;
import games.strategy.triplea.odds.calculator.BattleOddsOptions.Option;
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
  void newOptionsShowOnTheCardAtOnceAndRefightTheBattle() throws InterruptedException {
    popup.start(germans(gameData));
    moveInfantryIntoKarelia();
    final BattleOddsCard fightToTheEnd =
        awaitCards(cards -> cards.size() == 1 && !cards.getFirst().calculating()).getFirst();

    popup.setOptions(karelia, retreatAfterRound(1));

    assertThat(display.cards)
        .singleElement()
        .satisfies(card -> assertThat(card.options()).isEqualTo(retreatAfterRound(1)))
        .satisfies(card -> assertThat(card.calculating()).isTrue());
    // 3 infantry against Karelia's defense keep far more units when they pull out after a round
    assertThat(awaitCards(cards -> cards.size() == 1 && !cards.getFirst().calculating()))
        .singleElement()
        .satisfies(
            card ->
                assertThat(card.attacker().surviving())
                    .isGreaterThan(fightToTheEnd.attacker().surviving() + 0.5));
  }

  @Test
  void optionsEndWithTheCombatMove() {
    popup.start(germans(gameData));
    moveInfantryIntoKarelia();
    popup.setOptions(karelia, retreatAfterRound(1));

    popup.stop();
    popup.start(germans(gameData));

    assertThat(popup.optionsFor(karelia)).isEqualTo(BattleOddsOptions.defaults());
  }

  @Test
  void keepingOneLandUnitWorksWithTheBetaCalculatorToo() throws InterruptedException {
    ClientSetting.useBoundedContextBattleCalc.setValue(true);
    ClientSetting.popupBattleCalcSimulationCount.setValue(1000);
    popup.start(germans(gameData));
    final List<Unit> attackers = infantry(gameData).create(1, germans(gameData));
    attackers.addAll(fighter(gameData).create(6, germans(gameData)));
    attackers.forEach(unit -> unit.setAlreadyMoved(BigDecimal.ONE));
    addTo(karelia, attackers);
    final double infantryFirst =
        awaitCards(cards -> cards.size() == 1 && !cards.getFirst().calculating())
            .getFirst()
            .captureChance();

    popup.setOptions(
        karelia, BattleOddsOptions.defaults().toggled(Option.KEEP_ONE_ATTACKING_LAND_UNIT));

    // the infantry is the only unit that can take the territory, and it now goes down last
    assertThat(
            awaitCards(
                    cards ->
                        cards.size() == 1
                            && !cards.getFirst().calculating()
                            && cards.getFirst().options().keepOneAttackingLandUnit())
                .getFirst()
                .captureChance())
        .isGreaterThan(infantryFirst + 0.1);
  }

  @Test
  void planesLastStillKeepsOneLandUnit() throws InterruptedException {
    ClientSetting.popupBattleCalcSimulationCount.setValue(1000);
    ClientSetting.popupAttackerLossOrder.setValue(LossOrder.AIR_LAST.name());
    popup.start(germans(gameData));
    final List<Unit> attackers = infantry(gameData).create(1, germans(gameData));
    attackers.addAll(fighter(gameData).create(6, germans(gameData)));
    attackers.forEach(unit -> unit.setAlreadyMoved(BigDecimal.ONE));
    addTo(karelia, attackers);
    final double planesLast =
        awaitCards(cards -> cards.size() == 1 && !cards.getFirst().calculating())
            .getFirst()
            .captureChance();

    popup.setOptions(
        karelia, BattleOddsOptions.defaults().toggled(Option.KEEP_ONE_ATTACKING_LAND_UNIT));

    assertThat(
            awaitCards(
                    cards ->
                        cards.size() == 1
                            && !cards.getFirst().calculating()
                            && cards.getFirst().options().keepOneAttackingLandUnit())
                .getFirst()
                .captureChance())
        .isGreaterThan(planesLast + 0.1);
  }

  @Test
  void changingACardLeavesTheSavedDefaultsAlone() {
    popup.start(germans(gameData));
    moveInfantryIntoKarelia();

    popup.setOptions(
        karelia, BattleOddsOptions.defaults().withAttackerLossOrder(LossOrder.AIR_LAST));

    assertThat(ClientSetting.popupAttackerLossOrder.getValueOrThrow())
        .isEqualTo(LossOrder.DEFAULT.name());
  }

  @Test
  void untouchedCardsFollowANewDefaultWhileChangedCardsKeepTheirOwn() throws InterruptedException {
    popup.start(germans(gameData));
    moveInfantryIntoKarelia();
    awaitCards(cards -> cards.size() == 1 && !cards.getFirst().calculating());

    ClientSetting.popupAttackerLossOrder.setValue(LossOrder.AIR_LAST.name());

    assertThat(
            awaitCards(
                cards ->
                    cards.size() == 1
                        && cards.getFirst().options().attackerLossOrder() == LossOrder.AIR_LAST))
        .isNotEmpty();
    popup.setOptions(karelia, retreatAfterRound(1));
    ClientSetting.popupAttackerLossOrder.setValue(LossOrder.TANKS_LAST.name());
    assertThat(popup.optionsFor(karelia)).isEqualTo(retreatAfterRound(1));
  }

  private static BattleOddsOptions retreatAfterRound(final int round) {
    return new BattleOddsOptions(
        false, round, BattleOddsOptions.NEVER, false, LossOrder.DEFAULT, LossOrder.DEFAULT);
  }

  @Test
  void hidingKeepsTheCardsSoTheirPlaceIsKept() throws InterruptedException {
    popup.start(germans(gameData));
    moveInfantryIntoKarelia();
    awaitCards(cards -> !cards.isEmpty());

    popup.toggleShownByPlayer(false);

    assertThat(display.visible).isFalse();
    assertThat(display.cards).isNotEmpty();
  }

  @Test
  void finishedBattlesStayHiddenUntilNewOnesCanBeFought() {
    goToBattleStep();
    popup.toggleShownByPlayer(true);

    popup.stopIfStepChanged();
    assertThat(display.visible).as("same step").isFalse();
    gameData.getSequence().next();
    popup.stopIfStepChanged();
    assertThat(display.visible).as("moving and placing units").isFalse();

    goToBattleStep();
    assertThat(display.visible).isTrue();
  }

  @Test
  void hiddenOddsDoNotHideTheBattlesOfTheNextStep() throws InterruptedException {
    popup.start(germans(gameData));
    moveInfantryIntoKarelia();
    awaitCards(cards -> !cards.isEmpty());
    popup.toggleShownByPlayer(false);

    goToBattleStep();

    assertThat(display.visible).isTrue();
  }

  private void goToBattleStep() {
    do {
      gameData.getSequence().next();
    } while (!GameStep.isBattleStepName(gameData.getSequence().getStep().getName()));
    popup.stopIfStepChanged();
  }

  @Test
  void hideKeyDoesNothingWithoutCards() {
    popup.start(germans(gameData));

    popup.toggleShownByPlayer(false);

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
