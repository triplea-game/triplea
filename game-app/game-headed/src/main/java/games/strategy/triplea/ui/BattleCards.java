package games.strategy.triplea.ui;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.framework.I18n;
import games.strategy.triplea.delegate.DiceRoll;
import games.strategy.triplea.delegate.Die;
import games.strategy.triplea.delegate.battle.BattleState.Side;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.delegate.data.CasualtyDetails;
import games.strategy.triplea.odds.calculator.BattleOddsOptions;
import games.strategy.triplea.odds.calculator.PendingBattleSetup;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.ui.panels.map.BattleCard;
import games.strategy.triplea.ui.panels.map.BattleQuestion;
import games.strategy.triplea.ui.panels.map.BattleQuestion.Answer;
import games.strategy.triplea.ui.panels.map.BattleQuestion.AnswerKind;
import games.strategy.triplea.ui.panels.map.FightOptions;
import games.strategy.triplea.ui.panels.map.LossSelection;
import games.strategy.triplea.ui.panels.map.OpeningOdds;
import games.strategy.triplea.util.TuvCostsCalculator;
import games.strategy.triplea.util.TuvUtils;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.stream.Collectors;
import javax.annotation.Nullable;
import javax.swing.Timer;
import org.triplea.java.collections.CollectionUtils;
import org.triplea.java.collections.IntegerMap;

/**
 * Plays battles on cards on the map instead of in the battle window. The game only waits for a card
 * that asks something, so one can still be fading while the next battle plays. Only used on the
 * event dispatch thread.
 */
final class BattleCards {
  interface Display {
    void setBattleCards(List<BattleCard> cards);

    void repaintBattleCards();

    void setLookingBack(boolean lookingBack);
  }

  private static final int FRAME_MS = 35;

  /** How long the dice stay when a player who fights to the end is not asked about them. */
  private static final int ANSWER_FOR_PLAYER_AFTER_MS = 900;

  static final int SEEN_AFTER_MS = 400;

  private final GameData data;
  private final Display display;
  private final LongSupplier clock;
  private final Timer timer = new Timer(FRAME_MS, e -> showNextFrame());
  private final List<BattleCard> cards = new ArrayList<>();
  private @Nullable Battle battle;
  private boolean lookingBack;

  /** The battle being fought. Fields are for the events that say less than the card needs. */
  private static final class Battle {
    final BattleCard card;
    final GamePlayer attacker;
    final GamePlayer defender;
    final boolean bombingRaid;
    final Set<Side> askedSides;
    boolean rollShown;
    boolean ended;
    boolean retreatQuestionExpected;
    // the losses that decide it show up when the dice land
    @Nullable Runnable continueUnlessAskedSoon;
    @Nullable BattleQuestion answerForPlayer;
    // null once the player started it
    @Nullable List<Runnable> eventsBeforeFight;
    final List<Runnable> whenSeen = new ArrayList<>();
    final PendingBattleSetup setup;

    Battle(
        final BattleCard card,
        final PendingBattleSetup setup,
        final GamePlayer attacker,
        final GamePlayer defender,
        final boolean bombingRaid,
        final Set<Side> askedSides) {
      this.card = card;
      this.setup = setup;
      this.attacker = attacker;
      this.defender = defender;
      this.bombingRaid = bombingRaid;
      this.askedSides = askedSides;
    }
  }

  BattleCards(final GameData data, final Display display, final LongSupplier clock) {
    this.data = data;
    this.display = display;
    this.clock = clock;
  }

  void start(
      final Territory territory,
      final GamePlayer attacker,
      final GamePlayer defender,
      final Collection<Unit> attackingUnits,
      final Collection<Unit> defendingUnits,
      final Collection<Unit> attackersLost,
      final Collection<Unit> defendersLost,
      final Map<Unit, Integer> hitsOfUnitsOnMap,
      final BattleType battleType,
      final Set<Side> askedSides,
      final @Nullable OpeningOdds odds,
      final Runnable skip) {
    leaveBattle();
    final boolean bombingRaid = battleType == BattleType.BOMBING_RAID;
    final IntegerMap<UnitType> attackerCosts;
    final IntegerMap<UnitType> defenderCosts;
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      final TuvCostsCalculator costs = new TuvCostsCalculator();
      attackerCosts = costs.getCostsForTuv(attacker);
      defenderCosts = costs.getCostsForTuv(defender);
    }
    final BattleCard card =
        new BattleCard(
            territory,
            attacker.getName(),
            defender.getName(),
            attackingUnits,
            defendingUnits,
            hitsOfUnitsOnMap,
            bombingRaid,
            (side, units) ->
                TuvUtils.getTuv(units, side == Side.OFFENSE ? attackerCosts : defenderCosts));
    final PendingBattleSetup setup =
        new PendingBattleSetup(
            territory,
            attacker,
            defender,
            List.copyOf(attackingUnits),
            List.copyOf(defendingUnits),
            List.of(),
            List.of(),
            !territory.isWater() && attackingUnits.stream().anyMatch(Unit::getWasAmphibious));
    battle = new Battle(card, setup, attacker, defender, bombingRaid, Set.copyOf(askedSides));
    if (!askedSides.isEmpty()) {
      card.setFightOptions(
          new FightOptions(BattleOddsOptions.optionsFor(setup), () -> fightOptionsChanged(card)));
    } else {
      card.watch(skip);
    }
    final BattleStrengths strengths = new BattleStrengths(data, battleType, territory);
    card.setStrengths(strengths);
    card.setLargestRolls(
        new LargestRolls(data, battleType, territory, askedSides, strengths)
            .of(attacker, attackingUnits, defender, defendingUnits));
    if (odds != null) {
      card.setOpeningOdds(odds, askedSides.contains(Side.OFFENSE) ? Side.OFFENSE : Side.DEFENSE);
      if (!askedSides.isEmpty()) {
        odds.askFor();
      }
    }
    lose(Side.OFFENSE, attackersLost);
    lose(Side.DEFENSE, defendersLost);
    cards.removeIf(
        old ->
            old.getTerritory().equals(territory)
                && old.playerName(Side.OFFENSE).equals(attacker.getName()));
    cards.stream()
        // the player may still look back while others play on
        .filter(old -> !askedSides.isEmpty() || !old.isOpenedAgain())
        .forEach(BattleCard::close);
    // the next battle can start before the last dice landed or the card folded by itself
    cards.stream()
        .filter(old -> !old.isBadge() && !old.isOpenedAgain())
        .forEach(old -> old.foldOnceLanded(clock.getAsLong()));
    card.keep();
    cards.add(card);
    if (battleType == BattleType.NORMAL && isFightAwaited(askedSides)) {
      askToFight(battle);
    }
    display.setBattleCards(List.copyOf(cards));
    timer.start();
  }

  /** The attacker already chose to fight, on the map or in the list of battles. */
  private static boolean isFightAwaited(final Set<Side> askedSides) {
    return askedSides.equals(Set.of(Side.DEFENSE))
        && !ClientSetting.playBattlesInARow.getValueOrThrow();
  }

  private void askToFight(final Battle battle) {
    battle.eventsBeforeFight = new ArrayList<>();
    battle.card.ask(
        BattleQuestion.builder()
            .alwaysAsked(true)
            .answer(
                new Answer(
                    I18n.text("calc.WaitingBattleDrawer.fight"), AnswerKind.MAIN, this::startFight))
            .build(),
        clock.getAsLong());
  }

  /** What happens in the battle is only shown once the player starts it. */
  void onceFighting(final Runnable event) {
    if (battle != null && battle.eventsBeforeFight != null) {
      battle.eventsBeforeFight.add(event);
    } else {
      event.run();
    }
  }

  void startFight() {
    if (battle != null && battle.eventsBeforeFight != null) {
      final List<Runnable> events = battle.eventsBeforeFight;
      battle.eventsBeforeFight = null;
      events.forEach(Runnable::run);
    }
  }

  /**
   * Battles stay on the map until a player at this computer is done with their battle phase, see
   * {@link #clearFinished} and {@link #releaseFinished}. Nobody may play here, then they stay until
   * their attacker fights again.
   *
   * @param fightingPlayer whose battle phase it is, or null in any other phase
   */
  void stepStarted(final @Nullable GamePlayer fightingPlayer) {
    final long now = clock.getAsLong();
    for (final BattleCard card : cards) {
      if (fightingPlayer != null
          && card.playerName(Side.OFFENSE).equals(fightingPlayer.getName())) {
        card.release(now);
      } else if (!card.isWatched()) {
        card.closeByItself(now);
      }
    }
  }

  /** The player ended their battle phase, so also what they still look at goes. */
  void clearFinished() {
    if (cards.removeIf(card -> !isGoingOn(card))) {
      display.setBattleCards(List.copyOf(cards));
      updateLookingBack();
    }
  }

  /** Like {@link #clearFinished}, but without a click, so what the player looks at stays. */
  void releaseFinished() {
    final long now = clock.getAsLong();
    cards.stream().filter(card -> !isGoingOn(card)).forEach(card -> card.release(now));
  }

  private boolean isGoingOn(final BattleCard card) {
    return battle != null && battle.card == card && !battle.ended;
  }

  /** The battle goes on elsewhere, or is over without the game having said so. */
  void leaveBattle() {
    startFight();
    if (battle != null) {
      runWhenSeen();
      if (!battle.ended) {
        battle.card.end(null, clock.getAsLong());
      }
    }
    battle = null;
  }

  void clear() {
    startFight();
    if (battle != null) {
      runWhenSeen();
    }
    battle = null;
    cards.clear();
    timer.stop();
    display.setBattleCards(List.of());
    updateLookingBack();
  }

  void setSteps(final List<String> steps) {
    if (battle != null) {
      battle.card.setSteps(steps);
    }
  }

  void roll(final DiceRoll dice, final String step) {
    if (battle != null) {
      battle.rollShown = true;
      roll(rollingSide(battle, dice, step), step, dice);
    }
  }

  private void roll(final Side side, final String step, final DiceRoll dice) {
    final long now = clock.getAsLong();
    final boolean added = battle.card.roll(side, step, dice, now);
    if (added && battle.retreatQuestionExpected) {
      battle.retreatQuestionExpected = false;
      // nothing stopped at the roll before, so the player goes on from there
      if (!battle.card.isHeld() && !battle.card.isAnyoneFightingToTheEnd()) {
        battle.card.goBack(now);
      }
    }
  }

  // the players are only known by name, and an ally's AA guns fire under the ally's name
  private static Side rollingSide(final Battle battle, final DiceRoll dice, final String step) {
    if (battle.attacker.getName().equals(dice.getPlayerName())) {
      return Side.OFFENSE;
    }
    if (battle.defender.getName().equals(dice.getPlayerName()) || battle.bombingRaid) {
      return Side.DEFENSE;
    }
    // the step names the player who takes the hits
    return step != null && isAbout(step, battle.defender.getName(), battle.attacker.getName())
        ? Side.OFFENSE
        : Side.DEFENSE;
  }

  /** The dice come here again when {@link #roll} already showed them, but not in every battle. */
  void hit(
      final GamePlayer player,
      final @Nullable DiceRoll dice,
      final String step,
      final Collection<Unit> killed,
      final Collection<Unit> damaged) {
    if (battle == null) {
      return;
    }
    final Side side = sideOf(battle, player);
    if (dice != null && !battle.rollShown) {
      roll(side.getOpposite(), step, dice);
    }
    battle.rollShown = false;
    battle.card.damage(side, damaged, clock.getAsLong());
    lose(side, killed);
  }

  void lose(final GamePlayer player, final Collection<Unit> killed) {
    if (battle != null) {
      lose(sideOf(battle, player), killed);
    }
  }

  private void lose(final Side side, final Collection<Unit> killed) {
    if (!killed.isEmpty()) {
      battle.card.lose(side, killed, clock.getAsLong());
    }
  }

  void change(
      final GamePlayer player,
      final @Nullable Collection<Unit> removed,
      final @Nullable Collection<Unit> added) {
    if (battle != null) {
      battle.card.change(
          sideOf(battle, player),
          Optional.ofNullable(removed).orElse(List.of()),
          Optional.ofNullable(added).orElse(List.of()),
          clock.getAsLong());
    }
  }

  void retreat(final Collection<Unit> units) {
    if (battle == null) {
      return;
    }
    final Map<Boolean, List<Unit>> stayed;
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      final Set<Unit> inTerritory = new HashSet<>(battle.card.getTerritory().getUnits());
      stayed = units.stream().collect(Collectors.partitioningBy(inTerritory::contains));
    }
    battle.card.retreat(stayed.get(true), stayed.get(false), clock.getAsLong());
  }

  void bomb(final List<Die> dice, final int damage) {
    if (battle != null) {
      battle.card.bomb(dice, damage, clock.getAsLong());
    }
  }

  void say(final String message) {
    if (battle != null) {
      battle.card.say(message, clock.getAsLong());
    }
  }

  void end(final String message) {
    // a battle that is over before it starts was never shown here
    if (battle != null && !battle.ended) {
      battle.ended = true;
      final long now = clock.getAsLong();
      battle.card.end(message, now);
      battle.retreatQuestionExpected = false;
      if (isPlayerAskedToClose(battle)) {
        battle.card.askToClose(closeQuestion(battle.card), now);
      } else if (!battle.askedSides.isEmpty()) {
        battle.card.foldOnceLanded(now);
      }
    }
  }

  private static boolean isPlayerAskedToClose(final Battle battle) {
    return !battle.askedSides.isEmpty() && !ClientSetting.playBattlesInARow.getValueOrThrow();
  }

  private static BattleQuestion closeQuestion(final BattleCard card) {
    return BattleQuestion.builder()
        .answer(new Answer(I18n.text("calc.BattleCardDrawer.close"), AnswerKind.MAIN, card::close))
        .build();
  }

  /**
   * Lets the player pick the losses.
   *
   * @param step names what the dice are for, if they were not shown yet
   */
  void askForLosses(
      final GamePlayer player,
      final DiceRoll dice,
      final String step,
      final LossSelection losses,
      final Consumer<CasualtyDetails> answer) {
    if (battle == null) {
      return;
    }
    final Side side = sideOf(battle, player);
    if (!battle.rollShown) {
      battle.rollShown = true;
      battle.card.roll(side.getOpposite(), step, dice, clock.getAsLong());
    }
    if (battle.card.isFightingToTheEnd(side) || battle.card.getFightOptions().isChanged()) {
      suggestLosses(battle, side, losses);
    }
    final Runnable takeLosses = () -> answer.accept(losses.getCasualties());
    ask(
        BattleQuestion.builder()
            .side(side)
            .losses(losses)
            .answer(new Answer(I18n.text("calc.BattleCardDrawer.ok"), AnswerKind.MAIN, takeLosses))
            .answer(fightToTheEnd(battle.card, side, takeLosses))
            .build());
  }

  /** The losses that the player sees are the ones that count, so they follow the options. */
  private void fightOptionsChanged(final BattleCard card) {
    if (battle != null && battle.card == card) {
      card.getOpenQuestion()
          .or(() -> Optional.ofNullable(battle.answerForPlayer))
          .ifPresent(
              question ->
                  question
                      .getLosses()
                      .ifPresent(losses -> suggestLosses(battle, question.getSide(), losses)));
    }
  }

  private void suggestLosses(final Battle battle, final Side side, final LossSelection losses) {
    final Collection<Unit> selectFrom = losses.getSelectFrom();
    final PendingBattleSetup setup = battle.setup;
    // the order of losses is about the units that are still there
    final PendingBattleSetup now =
        new PendingBattleSetup(
            setup.territory(),
            setup.attacker(),
            setup.defender(),
            side == Side.OFFENSE ? List.copyOf(selectFrom) : setup.attackingUnits(),
            side == Side.DEFENSE ? List.copyOf(selectFrom) : setup.defendingUnits(),
            setup.bombardingUnits(),
            setup.territoryEffects(),
            setup.amphibious());
    losses.suggestKilled(
        killed ->
            battle
                .card
                .getFightOptions()
                .getChosen()
                .chooseKilled(side, now, selectFrom, killed, data));
  }

  /** The answer is where to retreat to, or null to fight on. */
  void askToRetreat(
      final String message,
      final Collection<Territory> possible,
      final Consumer<Territory> answer) {
    if (battle == null) {
      return;
    }
    final Side side = askedSide(battle, message);
    final Runnable fightOn = () -> answer.accept(null);
    // units that retreat within the territory, such as planes, go to the territory of the battle
    final String retreat =
        BattleDisplay.getOnlyRetreatDestination(possible, battle.card.getTerritory())
            .map(to -> I18n.text("actions.BattleDisplay.retreatTo", to.getName()))
            .orElseGet(() -> I18n.text("actions.BattleDisplay.retreat"));
    final AtomicReference<BattleQuestion> question = new AtomicReference<>();
    question.set(
        BattleQuestion.builder()
            .side(side)
            .text(message)
            .destinations(List.copyOf(possible))
            .destination(CollectionUtils.getAny(possible))
            .answer(
                new Answer(I18n.text("calc.BattleCardDrawer.fightOn"), AnswerKind.MAIN, fightOn))
            .answer(
                new Answer(
                    retreat,
                    AnswerKind.LEAVE,
                    () -> answer.accept(question.get().getDestination().orElseThrow())))
            .answer(fightToTheEnd(battle.card, side, fightOn))
            .build());
    ask(question.get());
  }

  /** The answer is the territory of the battle to submerge there, or null to stay. */
  void askToSubmerge(final String message, final Consumer<Territory> answer) {
    if (battle == null) {
      return;
    }
    final BattleCard card = battle.card;
    final Side side = askedSide(battle, message);
    final GamePlayer player = side == Side.OFFENSE ? battle.attacker : battle.defender;
    ask(
        BattleQuestion.builder()
            .side(side)
            .text(I18n.text("calc.BattleCardDrawer.diveQuestion", player.getName()))
            .alwaysAsked(true)
            .answer(
                new Answer(
                    I18n.text("calc.BattleCardDrawer.stay"),
                    AnswerKind.MAIN,
                    () -> answer.accept(null)))
            .answer(
                new Answer(
                    I18n.text("calc.BattleCardDrawer.dive"),
                    AnswerKind.LEAVE,
                    () -> answer.accept(card.getTerritory())))
            .build());
  }

  /** Not when the player is asked to retreat or to close the card next, at the same roll. */
  void askToContinue(final Runnable answer) {
    if (battle == null) {
      return;
    }
    if (isRetreatAskedNext(battle)
        || (isPlayerAskedToClose(battle) && battle.card.isLastRollOfRound())) {
      battle.continueUnlessAskedSoon = answer;
      continueWhenSeen(answer);
    } else {
      askForContinue(answer);
    }
  }

  private void askForContinue(final Runnable answer) {
    ask(
        BattleQuestion.builder()
            .answer(
                new Answer(I18n.text("calc.BattleCardDrawer.continue"), AnswerKind.MAIN, answer))
            .build());
  }

  // the game only tells by its message, "Germans retreat?"
  private static Side askedSide(final Battle battle, final String message) {
    return isAbout(message, battle.defender.getName(), battle.attacker.getName())
        ? Side.DEFENSE
        : Side.OFFENSE;
  }

  // one name can be the start of the other
  @VisibleForTesting
  static boolean isAbout(final String message, final String player, final String opponent) {
    return message.startsWith(player + " ")
        && !(message.startsWith(opponent + " ") && opponent.length() > player.length());
  }

  private static Answer fightToTheEnd(
      final BattleCard card, final Side side, final Runnable answer) {
    return new Answer(
        I18n.text("calc.BattleCardDrawer.fightToTheEnd"),
        AnswerKind.FIGHT_TO_THE_END,
        () -> {
          card.setFightingToTheEnd(side);
          answer.run();
        });
  }

  /** Continues without a question once the player had a look at the dice and the losses. */
  void continueWhenSeen(final Runnable next) {
    if (battle == null || battle.card.isOver()) {
      next.run();
    } else {
      battle.whenSeen.add(next);
    }
  }

  private void continueIfSeen(final long now) {
    if (battle == null || now < battle.card.getLandsAt()) {
      return;
    }
    final Runnable answer = battle.continueUnlessAskedSoon;
    final boolean retreatAskedNext = answer != null && isRetreatAskedNext(battle);
    if (answer != null
        && !retreatAskedNext
        && !(isPlayerAskedToClose(battle) && battle.card.isAboutToEnd())) {
      battle.continueUnlessAskedSoon = null;
      battle.whenSeen.remove(answer);
      askForContinue(answer);
    }
    if (now >= battle.card.getLandsAt() + SEEN_AFTER_MS) {
      battle.retreatQuestionExpected |= retreatAskedNext;
      battle.continueUnlessAskedSoon = null;
      runWhenSeen();
    }
  }

  private static boolean isRetreatAskedNext(final Battle battle) {
    return battle.askedSides.contains(Side.OFFENSE) && battle.card.isAttackerAskedToRetreatNext();
  }

  private void runWhenSeen() {
    final List<Runnable> seen = List.copyOf(battle.whenSeen);
    battle.whenSeen.clear();
    seen.forEach(Runnable::run);
  }

  private void ask(final BattleQuestion question) {
    battle.retreatQuestionExpected = false;
    if (battle.card.isAnsweredByFightingToTheEnd(question)) {
      battle.answerForPlayer = question;
    } else {
      battle.card.ask(question, clock.getAsLong());
    }
  }

  private void answerForPlayer(final long now) {
    if (battle == null || battle.answerForPlayer == null) {
      return;
    }
    final BattleQuestion question = battle.answerForPlayer;
    if (!battle.card.isAnsweredByFightingToTheEnd(question)) {
      battle.answerForPlayer = null;
      battle.card.ask(question, now);
    } else if (now >= battle.card.getLandsAt() + ANSWER_FOR_PLAYER_AFTER_MS) {
      battle.answerForPlayer = null;
      if (!isRetreatDue(battle, question)) {
        battle.card.answer(question, question.getSuggestedAnswer(), now);
      } else if (question.getDestinations().size() == 1) {
        battle.card.answer(question, question.getAnswer(AnswerKind.LEAVE), now);
      } else {
        // only the player knows where to
        battle.card.askAgain();
        battle.card.ask(question, now);
      }
    }
  }

  private static boolean isRetreatDue(final Battle battle, final BattleQuestion question) {
    return question.getSide() == Side.OFFENSE
        && !question.getDestinations().isEmpty()
        && battle
            .card
            .getFightOptions()
            .getChosen()
            .isRetreatDue(
                battle.setup, battle.card.latestRound(), battle.card.getUnitsLeftNow(Side.OFFENSE));
  }

  private static Side sideOf(final Battle battle, final GamePlayer player) {
    return player.equals(battle.defender) ? Side.DEFENSE : Side.OFFENSE;
  }

  private boolean advanceCards(final long now) {
    boolean repaint = false;
    for (final BattleCard card : cards) {
      repaint |= card.advance(now);
    }
    return repaint;
  }

  private void updateLookingBack() {
    // a battle of the player must not wait for them to close another one
    final boolean fighting = battle != null && !battle.ended && !battle.askedSides.isEmpty();
    final boolean isLookingBack =
        !fighting
            && cards.stream()
                .anyMatch(card -> card.isOpenedAgain() || (card.isWatched() && card.isHeld()));
    if (isLookingBack != lookingBack) {
      lookingBack = isLookingBack;
      display.setLookingBack(isLookingBack);
    }
  }

  void showNextFrame() {
    final long now = clock.getAsLong();
    final long badges = cards.stream().filter(BattleCard::isBadge).count();
    // whether to retreat depends on the losses that show by now
    boolean repaint = advanceCards(now);
    answerForPlayer(now);
    repaint |= advanceCards(now);
    continueIfSeen(now);
    final boolean anyGone = cards.removeIf(card -> card.isGone(now));
    if (anyGone || cards.stream().filter(BattleCard::isBadge).count() != badges) {
      display.setBattleCards(List.copyOf(cards));
    } else if (repaint) {
      display.repaintBattleCards();
    }
    updateLookingBack();
    if (cards.isEmpty()) {
      timer.stop();
    }
  }
}
