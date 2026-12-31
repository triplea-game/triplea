package games.strategy.triplea.ui;

import static games.strategy.triplea.delegate.GameDataTestUtil.armour;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.japanese;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.delegate.DiceRoll;
import games.strategy.triplea.delegate.Die;
import games.strategy.triplea.delegate.Die.DieType;
import games.strategy.triplea.delegate.battle.BattleState.Side;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.delegate.data.CasualtyDetails;
import games.strategy.triplea.delegate.data.CasualtyList;
import games.strategy.triplea.odds.calculator.BattleOddsOptions;
import games.strategy.triplea.odds.calculator.BattleOddsOptions.LossOrder;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.ui.panels.map.BattleCard;
import games.strategy.triplea.ui.panels.map.BattleQuestion;
import games.strategy.triplea.ui.panels.map.FightOptions;
import games.strategy.triplea.ui.panels.map.LossSelection;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class BattleCardsTest extends AbstractClientSettingTestCase {
  private static final String GERMANS_FIRE = "Russians select casualties";
  private static final String GERMANS_HIT = "Russians notified of casualties";

  private static final String RUSSIANS_FIRE = "Germans select casualties";
  private static final List<String> ROUND =
      List.of(
          "Germans fire",
          GERMANS_FIRE,
          "Russians notify casualties",
          "Russians fire",
          RUSSIANS_FIRE,
          "Germans notify casualties",
          "Remove casualties",
          "Germans withdraw?");

  private final GameData gameData = TestMapGameData.REVISED.getGameData();
  private final GamePlayer germans = germans(gameData);
  private final GamePlayer russians = russians(gameData);
  private final Territory karelia = gameData.getMap().getTerritoryOrThrow("Karelia S.S.R.");
  private final Territory ukraine = gameData.getMap().getTerritoryOrThrow("Ukraine S.S.R.");
  private final List<Unit> attackers = armour(gameData).create(2, germans);
  private final List<Unit> defenders = infantry(gameData).create(3, russians);
  private List<BattleCard> shown = List.of();
  private long now;
  private boolean aisWait;
  private final BattleCards cards =
      new BattleCards(
          gameData,
          new BattleCards.Display() {
            @Override
            public void setBattleCards(final List<BattleCard> cards) {
              shown = cards;
            }

            @Override
            public void repaintBattleCards() {}

            @Override
            public void setLookingBack(final boolean lookingBack) {
              aisWait = lookingBack;
            }
          },
          () -> now);

  @AfterEach
  void tearDown() {
    cards.clear();
  }

  @Test
  void lossesCountTowardsTheTuvSwing() {
    start(karelia);

    cards.roll(oneHit("Germans"), GERMANS_FIRE);
    cards.hit(russians, oneHit("Germans"), GERMANS_HIT, defenders.subList(0, 1), List.of());
    now = 1000;
    cards.showNextFrame();

    assertThat(shown.getFirst().tuvLost(Side.OFFENSE)).isZero();
    assertThat(shown.getFirst().tuvLost(Side.DEFENSE)).isEqualTo(3);
  }

  @Test
  void aRollIsShownOnceThoughItsCasualtiesBringTheDiceAgain() {
    start(karelia);

    cards.roll(oneHit("Germans"), GERMANS_FIRE);
    now = 1000;
    cards.showNextFrame();
    cards.hit(russians, oneHit("Germans"), GERMANS_HIT, defenders.subList(0, 1), List.of());
    cards.showNextFrame();

    assertThat(shown.getFirst().isSpinning(now)).isFalse();
  }

  @Test
  void diceThatOnlyComeWithTheCasualtiesAreShown() {
    start(karelia);

    cards.hit(russians, oneHit("Germans"), GERMANS_HIT, defenders.subList(0, 1), List.of());

    assertThat(shown.getFirst().isSpinning(now)).isTrue();
  }

  @Test
  void withoutAQuestionTheBattleWaitsUntilTheDiceAndLossesWereSeen() {
    start(karelia);
    cards.roll(oneHit("Germans"), GERMANS_FIRE);
    cards.hit(russians, oneHit("Germans"), GERMANS_HIT, defenders.subList(0, 1), List.of());
    final AtomicBoolean wentOn = new AtomicBoolean();
    cards.continueWhenSeen(() -> wentOn.set(true));
    now = shown.getFirst().getLandsAt() + BattleCards.SEEN_AFTER_MS - 1;
    cards.showNextFrame();

    assertThat(wentOn).isFalse();
    assertThat(shown.getFirst().tuvLost(Side.DEFENSE)).isEqualTo(3);

    now++;
    cards.showNextFrame();
    assertThat(wentOn).isTrue();
  }

  @Test
  void nothingWaitsForABattleThatIsLeft() {
    start(karelia);
    final AtomicInteger wentOn = new AtomicInteger();
    cards.continueWhenSeen(wentOn::incrementAndGet);

    cards.clear();
    cards.continueWhenSeen(wentOn::incrementAndGet);

    assertThat(wentOn).hasValue(2);
  }

  @Test
  void aFinishedBattleStaysAsABadgeUntilItsAttackerFightsAgain() {
    start(karelia);
    cards.end("Germans win");
    start(ukraine);
    assertThat(shown).extracting(BattleCard::getTerritory).containsExactly(karelia, ukraine);

    now = 10_000;
    cards.showNextFrame();

    assertThat(shown).extracting(BattleCard::isBadge).containsExactly(true, false);

    cards.end("Germans win");
    shown.getLast().close();
    now = 20_000;
    cards.showNextFrame();
    cards.stepStarted(null);
    cards.stepStarted(russians);
    cards.showNextFrame();
    assertThat(shown).hasSize(2).allMatch(BattleCard::isBadge);

    cards.stepStarted(germans);
    cards.showNextFrame();
    assertThat(shown).isEmpty();
  }

  @Test
  void theResultOfTheLastBattleCanBeReadThoughThePhaseIsOver() {
    start(karelia);
    cards.end("Germans win");
    cards.stepStarted(null);
    now = BattleCard.SHRINK_AFTER_MS + 1000;
    cards.showNextFrame();
    assertThat(shown).singleElement().satisfies(card -> assertThat(card.isBadge()).isFalse());

    now = 10_000;
    cards.showNextFrame();
    assertThat(shown).singleElement().satisfies(card -> assertThat(card.isBadge()).isTrue());
  }

  @Test
  void battlesWithoutARollOrWithARetreatBecomeBadgesToo() {
    start(karelia);
    cards.end("Germans win");
    start(ukraine);
    cards.roll(oneHit("Germans"), GERMANS_FIRE);
    cards.say("Germans retreats all units to Poland");
    cards.end("Russians win");
    now = 10_000;
    cards.showNextFrame();
    shown.getLast().close();

    assertThat(shown).hasSize(2).allMatch(BattleCard::isBadge);
  }

  @Test
  void aNameCanBeTheStartOfTheOther() {
    assertThat(BattleCards.isAbout("Germans East retreat?", "Germans", "Germans East")).isFalse();
    assertThat(BattleCards.isAbout("Germans East retreat?", "Germans East", "Germans")).isTrue();
    assertThat(BattleCards.isAbout("Germans retreat?", "Germans", "Germans East")).isTrue();
  }

  @Test
  void aBattleThatWasNeverShownDoesNotChangeTheOneBefore() {
    start(karelia);
    cards.end("Germans win");
    cards.end("Bombing raid does no damage");
    now = 10_000;
    cards.showNextFrame();

    assertThat(shown)
        .singleElement()
        .satisfies(card -> assertThat(card.getMessage()).isEqualTo("Germans win"));
  }

  @Test
  void aDefendedBattleThatNobodyClosesFoldsAfterThePhase() {
    start(karelia, Set.of(Side.DEFENSE));
    cards.end("Germans win");
    now = 10_000;
    cards.showNextFrame();

    cards.stepStarted(null);
    now += 10_000;
    cards.showNextFrame();
    assertThat(shown).singleElement().satisfies(card -> assertThat(card.isBadge()).isTrue());
  }

  @Test
  void aBattleThatTheGameNeverEndedIsOverWhenTheNextOneStarts() {
    start(karelia);
    start(ukraine);
    now = 10_000;
    cards.showNextFrame();

    assertThat(shown).extracting(BattleCard::isBadge).containsExactly(true, false);
  }

  @Test
  void aSecondBattleInATerritoryTakesTheCardsPlace() {
    start(karelia);
    cards.end("Air Battle over");
    start(karelia);

    assertThat(shown).singleElement().satisfies(card -> assertThat(card.isOver()).isFalse());
  }

  @Test
  void eventsOfABattleInTheBattleWindowChangeNothing() {
    cards.roll(oneHit("Germans"), GERMANS_FIRE);
    cards.hit(russians, oneHit("Germans"), GERMANS_HIT, defenders, List.of());
    cards.end("Germans win");

    assertThat(shown).isEmpty();
  }

  @Test
  void thePlayerPicksLossesOnceTheDiceLanded() {
    start(karelia);
    cards.roll(oneHit("Germans"), GERMANS_FIRE);
    final AtomicReference<CasualtyDetails> answer = askRussiansForLosses();
    assertThat(shown.getFirst().getOpenQuestion()).isEmpty();

    now = 1000;
    cards.showNextFrame();
    assertThat(shown.getFirst().unitsLost(Side.DEFENSE)).as("shows what is picked").isEqualTo(1);
    answer("OK");

    assertThat(answer.get().getKilled()).hasSize(1);
    assertThat(shown.getFirst().getOpenQuestion()).isEmpty();
    assertThat(shown.getFirst().unitsLost(Side.DEFENSE)).as("until reported").isEqualTo(1);
  }

  @Test
  void diceThatWereNotShownYetComeWithTheQuestion() {
    start(karelia);
    askRussiansForLosses();

    assertThat(shown.getFirst().isSpinning(now)).isTrue();
    now = 1000;
    cards.showNextFrame();
    cards.hit(russians, oneHit("Germans"), GERMANS_HIT, defenders.subList(0, 1), List.of());
    assertThat(shown.getFirst().isSpinning(now)).as("not shown again").isFalse();
  }

  @Test
  void fightingToTheEndStopsAskingUntilThePlayerWantsToBeAskedAgain() {
    start(karelia);
    cards.roll(oneHit("Germans"), GERMANS_FIRE);
    askRussiansForLosses();
    now = 1000;
    cards.showNextFrame();
    answer("Fight to the end");

    cards.roll(oneHit("Germans"), GERMANS_FIRE);
    final AtomicReference<CasualtyDetails> second = askRussiansForLosses();
    now = 1500;
    cards.showNextFrame();
    assertThat(second.get()).as("leaves time to see the dice").isNull();
    now = 3000;
    cards.showNextFrame();
    assertThat(second.get().getKilled()).hasSize(1);

    cards.roll(oneHit("Germans"), GERMANS_FIRE);
    final AtomicReference<CasualtyDetails> third = askRussiansForLosses();
    shown.getFirst().askAgain();
    now = 6000;
    cards.showNextFrame();
    assertThat(third.get()).isNull();
    assertThat(shown.getFirst().getOpenQuestion()).isPresent();
  }

  @Test
  void oneSideFightingToTheEndDoesNotAnswerForTheOther() {
    start(karelia);
    askRussiansForLosses();
    now = 1000;
    cards.showNextFrame();
    answer("Fight to the end");

    cards.askToRetreat("Germans retreat?", List.of(ukraine), to -> {});

    assertThat(shown.getFirst().getOpenQuestion())
        .hasValueSatisfying(q -> assertThat(q.getSide()).isEqualTo(Side.OFFENSE));
  }

  @Test
  void theAttackerRetreatsToTheChosenTerritory() {
    start(karelia);
    final AtomicReference<Territory> answer = new AtomicReference<>();
    cards.askToRetreat("Germans retreat?", List.of(karelia, ukraine), answer::set);
    shown.getFirst().getOpenQuestion().orElseThrow().setDestination(ukraine);

    answer("Retreat");

    assertThat(answer.get()).isEqualTo(ukraine);
  }

  @Test
  void fightingOnIsNoRetreat() {
    start(karelia);
    final AtomicReference<Territory> answer = new AtomicReference<>(karelia);
    cards.askToRetreat("Germans retreat?", List.of(ukraine), answer::set);
    assertThat(labels())
        .containsExactly("Fight on", "Retreat to Ukraine S.S.R.", "Fight to the end");

    answer("Fight on");

    assertThat(answer.get()).isNull();
  }

  @Test
  void submarinesDiveWhereTheyAreEvenWhenFightingToTheEnd() {
    start(karelia);
    cards.askToRetreat("Russians retreat?", List.of(ukraine), to -> {});
    answer("Fight to the end");
    final AtomicReference<Territory> answer = new AtomicReference<>();
    cards.askToSubmerge("Russians retreat subs?", answer::set);
    assertThat(labels()).containsExactly("Stay", "Dive");

    answer("Dive");

    assertThat(answer.get()).isEqualTo(karelia);
  }

  @Test
  void theRetreatQuestionComesWithoutAContinueBefore() {
    start(karelia);
    cards.setSteps(ROUND);
    rollOfTheRussians(attackers.subList(0, 1));
    final AtomicBoolean continued = new AtomicBoolean();
    cards.askToContinue(() -> continued.set(true));
    cards.showNextFrame();
    assertThat(continued).as("dice still spin").isFalse();

    now = 5000;
    cards.showNextFrame();
    assertThat(continued).isTrue();
    assertThat(shown.getFirst().tuvLost(Side.OFFENSE)).as("losses can be seen").isPositive();

    cards.askToRetreat("Germans retreat?", List.of(ukraine), to -> {});
    assertThat(labels()).contains("Fight on");
    answer("Fight on");
    cards.roll(oneHit("Germans"), GERMANS_FIRE);
    assertThat(shown.getFirst().isHeld()).isFalse();
  }

  @Test
  void continueStaysWhereNoRetreatQuestionFollows() {
    start(karelia);
    cards.setSteps(ROUND);
    cards.roll(oneHit("Germans"), GERMANS_FIRE);
    cards.askToContinue(() -> {});
    letTheDiceLand();
    assertThat(labels()).as("the defender fires next").containsExactly("Continue");
    answer("Continue");

    rollOfTheRussians(attackers);
    final AtomicBoolean continued = new AtomicBoolean();
    cards.askToContinue(() -> continued.set(true));
    letTheDiceLand();
    now += BattleCards.SEEN_AFTER_MS;
    cards.showNextFrame();
    assertThat(continued).as("nobody left, so the card is closed next").isTrue();

    start(ukraine, Set.of(Side.DEFENSE));
    cards.setSteps(ROUND);
    rollOfTheRussians(List.of());
    cards.askToContinue(() -> {});
    letTheDiceLand();
    assertThat(shown.getLast().getOpenQuestion()).as("the attacker is asked").isPresent();

    start(karelia);
    cards.setSteps(ROUND.subList(0, ROUND.size() - 1));
    rollOfTheRussians(List.of());
    cards.askToContinue(() -> {});
    letTheDiceLand();
    assertThat(shown.getLast().getOpenQuestion()).as("no retreat possible").isPresent();
  }

  @Test
  void aRollThatNothingStoppedAtStaysOnTheCard() {
    start(karelia);
    cards.setSteps(ROUND);
    rollOfTheRussians(List.of());
    cards.askToContinue(() -> {});
    now = 5000;
    cards.showNextFrame();

    cards.roll(oneHit("Germans"), GERMANS_FIRE);

    assertThat(shown.getFirst().isHeld()).isTrue();
  }

  @Test
  void aPlayerClosesTheResultWithOneClick() {
    start(karelia);
    cards.end("Germans win");
    now = 60_000;
    cards.showNextFrame();
    assertThat(shown.getFirst().isBadge()).isFalse();
    assertThat(shown).isNotEmpty();
    assertThat(labels()).containsExactly("Close");

    answer("Close");

    assertThat(shown).singleElement().satisfies(card -> assertThat(card.isBadge()).isTrue());
  }

  @Test
  void theNextBattleClosesTheOneBefore() {
    start(karelia);
    cards.end("Germans win");

    start(ukraine);

    assertThat(shown).extracting(BattleCard::isBadge).containsExactly(true, false);
  }

  @Test
  void theNextBattleClosesTheOneBeforeThoughItsLastDiceStillSpin() {
    start(karelia, Set.of(Side.DEFENSE));
    cards.roll(oneHit("Germans"), GERMANS_FIRE);
    cards.end("Germans win");
    startWithoutFightYet(ukraine, BattleType.NORMAL, Set.of(Side.DEFENSE));

    letTheDiceLand();

    assertThat(shown).extracting(BattleCard::isBadge).containsExactly(true, false);
  }

  @Test
  void endingThePhaseLeavesNoCardBehind() {
    start(karelia);
    cards.end("Germans win");
    start(ukraine, Set.of());
    cards.end("Germans win");
    shown.getLast().goBack(now);
    letTheDiceLand();
    assertThat(shown).extracting(BattleCard::isBadge).containsExactly(true, false);
    assertThat(aisWait).isTrue();

    cards.clearFinished();
    cards.stepStarted(null);

    assertThat(shown).isEmpty();
    assertThat(aisWait).isFalse();
  }

  @Test
  void theResultsOfSeveralAiTurnsStayUntilAPlayerIsDoneWithTheirPhase() {
    fightOfAis(karelia, germans, russians);
    fightOfAis(ukraine, germans, russians);
    cards.stepStarted(null);
    cards.stepStarted(russians);
    fightOfAis(karelia, russians, germans);
    cards.stepStarted(null);
    cards.stepStarted(japanese(gameData));
    fightOfAis(ukraine, japanese(gameData), russians);
    cards.stepStarted(null);
    letTheDiceLand();
    assertThat(shown)
        .allMatch(BattleCard::isBadge)
        .extracting(BattleCard::getTerritory)
        .containsExactly(karelia, ukraine, karelia, ukraine);

    cards.releaseFinished();
    cards.showNextFrame();

    assertThat(shown).isEmpty();
  }

  @Test
  void theResultOfAnAiBattleIsThereSoonAfterIt() {
    fightOfAis(karelia, germans, russians);

    now += BattleCard.SHRINK_AFTER_MS;
    cards.showNextFrame();

    assertThat(shown).singleElement().satisfies(card -> assertThat(card.isBadge()).isTrue());
  }

  @Test
  void aBattleThatGoesOnIsNotClearedWithTheFinishedOnes() {
    fightOfAis(karelia, germans, russians);
    start(ukraine, Set.of());

    cards.clearFinished();
    cards.releaseFinished();
    cards.showNextFrame();

    assertThat(shown).extracting(BattleCard::getTerritory).containsExactly(ukraine);
  }

  private void fightOfAis(
      final Territory territory, final GamePlayer attacker, final GamePlayer defender) {
    cards.start(
        territory,
        attacker,
        defender,
        attackers,
        defenders,
        List.of(),
        List.of(),
        Map.of(),
        BattleType.NORMAL,
        Set.of(),
        null,
        () -> {});
    cards.end(attacker.getName() + " win");
  }

  @Test
  void autoplayFoldsTheCardAtOnce() {
    ClientSetting.playBattlesInARow.setValue(true);
    start(karelia);

    cards.end("Germans win");

    assertThat(shown.getFirst().isBadge()).isTrue();
  }

  @Test
  void autoplayDoesNotFoldACardThatThePlayerLooksBackThrough() {
    ClientSetting.playBattlesInARow.setValue(true);
    start(karelia);
    cards.setSteps(ROUND);
    cards.roll(oneHit("Germans"), GERMANS_FIRE);
    rollOfTheRussians(attackers);
    now = 5000;
    cards.showNextFrame();
    shown.getFirst().goBack(now);

    cards.end("Russians win");

    assertThat(shown.getFirst().isBadge()).isFalse();
  }

  @Test
  void autoplayStillStopsAtTheLastRoll() {
    ClientSetting.playBattlesInARow.setValue(true);
    start(karelia);
    cards.setSteps(ROUND);
    rollOfTheRussians(attackers);
    cards.askToContinue(() -> {});
    letTheDiceLand();

    assertThat(labels()).containsExactly("Continue");
  }

  @Test
  void aCardLeftOpenWhenTheEnemysPhaseEndsCanStillBeClosed() {
    start(karelia, Set.of(Side.DEFENSE));
    cards.end("Germans win");
    now = 10_000;
    cards.stepStarted(null);
    cards.showNextFrame();
    assertThat(shown).isNotEmpty();

    answer("Close");
    cards.showNextFrame();

    assertThat(shown).singleElement().satisfies(card -> assertThat(card.isBadge()).isTrue());
  }

  @Test
  void battlesOfOthersFoldSoonAlsoWithTheMouseOnThem() {
    start(karelia, Set.of());
    rollOfTheRussians(attackers);
    now = 5000;
    cards.showNextFrame();
    cards.end("Russians win");
    shown.getFirst().setHovered(true, now);
    start(ukraine, Set.of());
    cards.end("Germans win");
    cards.stepStarted(null);

    now += BattleCard.SHRINK_AFTER_MS;
    cards.showNextFrame();

    assertThat(shown).hasSize(2).allMatch(BattleCard::isBadge);
  }

  @Test
  void anEarlierBattleInTheTerritoryCanStillBeLookedAt() {
    start(karelia, Set.of());
    cards.end("Germans win");
    cards.start(
        karelia,
        russians,
        germans,
        defenders,
        attackers,
        List.of(),
        List.of(),
        Map.of(),
        BattleType.NORMAL,
        Set.of(),
        null,
        () -> {});
    cards.end("Russians win");
    letTheDiceLand();

    assertThat(shown).hasSize(2).allMatch(BattleCard::isBadge);
  }

  @Test
  void theNextBattleStartingByItselfAnswersNothingInABattle() {
    ClientSetting.playBattlesInARow.setValue(true);
    start(karelia);
    cards.setSteps(ROUND);
    cards.roll(oneHit("Germans"), GERMANS_FIRE);
    final AtomicBoolean continued = new AtomicBoolean();
    cards.askToContinue(() -> continued.set(true));
    letTheDiceLand();

    assertThat(continued).isFalse();
    assertThat(labels()).containsExactly("Continue");
  }

  @Test
  void fightingToTheEndNeverStaysOnARoll() {
    start(karelia);
    cards.setSteps(ROUND);
    cards.askToRetreat("Germans retreat?", List.of(ukraine), to -> {});
    answer("Fight to the end");
    rollOfTheRussians(List.of());
    cards.askToContinue(() -> {});
    letTheDiceLand();

    cards.roll(oneHit("Germans"), GERMANS_FIRE);

    assertThat(shown.getFirst().isHeld()).isFalse();
  }

  @Test
  void theAisWaitWhileThePlayerLooksBackAtTheirBattles() {
    start(karelia, Set.of());
    rollOfTheRussians(List.of());
    rollOfTheRussians(List.of());
    letTheDiceLand();
    assertThat(aisWait).isFalse();

    shown.getFirst().goBack(now);
    letTheDiceLand();
    assertThat(aisWait).isTrue();

    cards.clear();
    assertThat(aisWait).as("the game is left").isFalse();
  }

  @Test
  void theBattleOfThePlayerDoesNotWaitWhileTheyLookBack() {
    start(karelia);
    rollOfTheRussians(List.of());
    rollOfTheRussians(List.of());
    letTheDiceLand();

    shown.getFirst().goBack(now);
    letTheDiceLand();

    assertThat(aisWait).isFalse();
  }

  @Test
  void aBattleThatThePlayerLooksBackThroughStaysOpenAfterItsEnd() {
    start(karelia, Set.of());
    rollOfTheRussians(attackers);
    letTheDiceLand();
    cards.end("Russians win");
    shown.getFirst().goBack(now);

    now += 60_000;
    cards.showNextFrame();
    start(ukraine, Set.of());
    cards.showNextFrame();

    assertThat(shown.getFirst().isBadge()).isFalse();
    assertThat(aisWait).isTrue();
  }

  private void letTheDiceLand() {
    now += 5000;
    cards.showNextFrame();
    cards.showNextFrame();
  }

  private void rollOfTheRussians(final List<Unit> killed) {
    cards.roll(oneHit("Russians"), RUSSIANS_FIRE);
    cards.hit(germans, oneHit("Russians"), "Germans notify casualties", killed, List.of());
  }

  private AtomicReference<CasualtyDetails> askRussiansForLosses() {
    final AtomicReference<CasualtyDetails> answer = new AtomicReference<>();
    cards.askForLosses(
        russians,
        oneHit("Germans"),
        GERMANS_FIRE,
        new LossSelection(
            defenders,
            Map.of(),
            1,
            russians,
            new CasualtyList(defenders.subList(0, 1), List.of()),
            true),
        answer::set);
    return answer;
  }

  private List<String> labels() {
    return shown.getFirst().getOpenQuestion().orElseThrow().getAnswers().stream()
        .map(BattleQuestion.Answer::label)
        .toList();
  }

  private void answer(final String label) {
    final BattleQuestion question = shown.getFirst().getOpenQuestion().orElseThrow();
    question.getAnswers().stream()
        .filter(answer -> answer.label().equals(label))
        .forEach(answer -> shown.getFirst().answer(question, answer, now));
  }

  private void start(final Territory territory) {
    start(territory, Set.of(Side.OFFENSE));
  }

  private void start(final Territory territory, final Set<Side> askedSides) {
    startWithoutFightYet(territory, BattleType.NORMAL, askedSides);
    shown
        .getLast()
        .getOpenQuestion()
        .ifPresent(fight -> shown.getLast().answer(fight, fight.getSuggestedAnswer(), now));
    cards.setSteps(List.of(GERMANS_FIRE, GERMANS_HIT));
  }

  private void startWithoutFightYet(
      final Territory territory, final BattleType type, final Set<Side> askedSides) {
    cards.start(
        territory,
        germans,
        russians,
        attackers,
        defenders,
        List.of(),
        List.of(),
        Map.of(),
        type,
        askedSides,
        null,
        () -> {});
  }

  @Test
  void anAttackedPlayerStartsTheFight() {
    startWithoutFightYet(karelia, BattleType.NORMAL, Set.of(Side.DEFENSE));
    final AtomicBoolean fighting = new AtomicBoolean();
    cards.onceFighting(() -> cards.roll(oneHit("Germans"), GERMANS_FIRE));
    cards.onceFighting(() -> fighting.set(true));
    now = 60_000;
    cards.showNextFrame();
    assertThat(fighting).isFalse();
    assertThat(shown.getFirst().isSpinning(now)).isFalse();

    answer("Fight");

    assertThat(fighting).isTrue();
    assertThat(shown.getFirst().isSpinning(now)).isTrue();
    assertThat(shown.getFirst().getOpenQuestion()).isEmpty();
  }

  @Test
  void nobodyIsAskedToStartAFightThatTheyChoseOrThatPlaysByItself() {
    startWithoutFightYet(karelia, BattleType.NORMAL, Set.of(Side.OFFENSE));
    assertThat(shown.getLast().getOpenQuestion()).as("chosen on the map").isEmpty();

    startWithoutFightYet(karelia, BattleType.BOMBING_RAID, Set.of(Side.DEFENSE));
    assertThat(shown.getLast().getOpenQuestion()).as("a raid").isEmpty();

    startWithoutFightYet(karelia, BattleType.NORMAL, Set.of());
    assertThat(shown.getLast().getOpenQuestion()).as("a battle of others").isEmpty();

    ClientSetting.playBattlesInARow.setValue(true);
    startWithoutFightYet(karelia, BattleType.NORMAL, Set.of(Side.DEFENSE));
    assertThat(shown.getLast().getOpenQuestion()).as("autoplay").isEmpty();
  }

  @Test
  void whatWaitsForTheFightGoesOnWhenAnotherBattleStarts() {
    startWithoutFightYet(karelia, BattleType.NORMAL, Set.of(Side.DEFENSE));
    final AtomicBoolean fighting = new AtomicBoolean();
    cards.onceFighting(() -> fighting.set(true));

    start(ukraine);

    assertThat(fighting).isTrue();
  }

  private static DiceRoll oneHit(final String player) {
    return new DiceRoll(List.of(new Die(0, 3, DieType.HIT)), 1, 0.5, player);
  }

  @Test
  void theLossesShownFollowTheChosenOrder() {
    final List<Unit> fighters = fighter(gameData).create(1, germans);
    final List<Unit> mixed = new ArrayList<>(fighters);
    mixed.addAll(attackers);
    startWith(mixed);
    final AtomicReference<CasualtyDetails> answer = askGermansForLosses(mixed, attackers.get(0));

    letTheDiceLand();
    choose(options -> options.withAttackerLossOrder(LossOrder.TANKS_LAST));
    answer("OK");

    assertThat(answer.get().getKilled()).containsExactlyElementsOf(fighters);
  }

  @Test
  void theChosenOrderHoldsWhileFightingToTheEnd() {
    final List<Unit> fighters = fighter(gameData).create(1, germans);
    final List<Unit> mixed = new ArrayList<>(fighters);
    mixed.addAll(attackers);
    startWith(mixed);
    choose(options -> options.withAttackerLossOrder(LossOrder.TANKS_LAST));
    shown.getFirst().setFightingToTheEnd(Side.OFFENSE);

    final AtomicReference<CasualtyDetails> answer = askGermansForLosses(mixed, attackers.get(0));
    letTheDiceLand();

    assertThat(answer.get().getKilled()).containsExactlyElementsOf(fighters);
  }

  @Test
  void fightingToTheEndRetreatsWhenChosen() {
    start(karelia);
    choose(options -> options.withRetreatWhenUnitsLeft(2));
    shown.getFirst().setFightingToTheEnd(Side.OFFENSE);

    final AtomicReference<Territory> answer = askToRetreat(List.of(ukraine));
    letTheDiceLand();

    assertThat(answer.get()).isEqualTo(ukraine);
  }

  @Test
  void aRetreatIsDueByTheLossesOfTheRollEvenAfterAFreeze() {
    start(karelia);
    choose(options -> options.withRetreatWhenUnitsLeft(1));
    shown.getFirst().setFightingToTheEnd(Side.OFFENSE);
    rollOfTheRussians(attackers.subList(0, 1));

    final AtomicReference<Territory> answer = askToRetreat(List.of(ukraine));
    now += 60_000;
    cards.showNextFrame();

    assertThat(answer.get()).isEqualTo(ukraine);
  }

  @Test
  void fightingToTheEndFightsOnWhileMoreUnitsAreLeft() {
    start(karelia);
    choose(options -> options.withRetreatWhenUnitsLeft(1));
    shown.getFirst().setFightingToTheEnd(Side.OFFENSE);

    final AtomicReference<Territory> answer = askToRetreat(List.of(ukraine));
    letTheDiceLand();

    assertThat(answer.get()).isNull();
    assertThat(shown.getFirst().getOpenQuestion()).isEmpty();
    assertThat(shown.getFirst().isAnyoneFightingToTheEnd()).isTrue();
  }

  @Test
  void thePlayerIsAskedWhereToRetreatTo() {
    start(karelia);
    choose(options -> options.withRetreatWhenUnitsLeft(2));
    shown.getFirst().setFightingToTheEnd(Side.OFFENSE);
    final Territory baltic = gameData.getMap().getTerritoryOrThrow("Eastern Europe");

    final AtomicReference<Territory> answer = askToRetreat(List.of(ukraine, baltic));
    letTheDiceLand();

    assertThat(answer.get()).isNull();
    assertThat(shown.getFirst().isAnyoneFightingToTheEnd()).isFalse();
    assertThat(shown.getFirst().getOpenQuestion())
        .hasValueSatisfying(question -> assertThat(question.getDestinations()).hasSize(2));
  }

  private AtomicReference<Territory> askToRetreat(final List<Territory> destinations) {
    final AtomicReference<Territory> answer = new AtomicReference<>();
    cards.askToRetreat("Germans retreat?", destinations, answer::set);
    return answer;
  }

  @Test
  void theChosenOptionsAreKeptForTheNextBattleUntilTheyAreReset() {
    start(karelia);
    choose(options -> options.withRetreatWhenUnitsLeft(2));
    final BattleOddsOptions chosen = shown.getFirst().getFightOptions().getChosen();
    cards.clear();

    start(ukraine);
    assertThat(shown.getFirst().getFightOptions().getChosen()).isEqualTo(chosen);

    choose(options -> BattleOddsOptions.defaults());
    assertThat(ClientSetting.battleCardFightOptions.getValue()).isEmpty();
  }

  private void choose(final UnaryOperator<BattleOddsOptions> change) {
    final FightOptions options = shown.getFirst().getFightOptions();
    options.choose(change.apply(options.getChosen()));
  }

  private void startWith(final List<Unit> attackingUnits) {
    cards.start(
        karelia,
        germans,
        russians,
        attackingUnits,
        defenders,
        List.of(),
        List.of(),
        Map.of(),
        BattleType.NORMAL,
        Set.of(Side.OFFENSE),
        null,
        () -> {});
    cards.setSteps(ROUND);
  }

  private AtomicReference<CasualtyDetails> askGermansForLosses(
      final List<Unit> selectFrom, final Unit suggested) {
    final AtomicReference<CasualtyDetails> answer = new AtomicReference<>();
    cards.askForLosses(
        germans,
        oneHit("Russians"),
        RUSSIANS_FIRE,
        new LossSelection(
            selectFrom,
            Map.of(),
            1,
            germans,
            new CasualtyList(List.of(suggested), List.of()),
            true),
        answer::set);
    return answer;
  }
}
