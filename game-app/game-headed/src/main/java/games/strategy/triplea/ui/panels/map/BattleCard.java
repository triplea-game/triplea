package games.strategy.triplea.ui.panels.map;

import com.google.common.collect.Sets;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.triplea.delegate.DiceRoll;
import games.strategy.triplea.delegate.Die;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.battle.BattleState.Side;
import games.strategy.triplea.delegate.battle.BattleStepStrings;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.util.UnitOwner;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.ToIntBiFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;

/**
 * A battle that plays on a small card beside its territory, asks its players for their decisions
 * there, and fades away after it ends. What the dice did (losses, questions, the end of the battle)
 * waits until they stop spinning. Times are in milliseconds. Only used on the event dispatch
 * thread.
 */
public final class BattleCard {
  /** Dice that need more room than this are shown as a count of the hits. */
  static final int MAX_DICE_IN_ROW = 20;

  static final int DICE_LAND_MS = 350;
  static final int STAY_MS = 2500;
  // the last roll and its losses are seen, and the card can be opened again
  public static final int SHRINK_AFTER_MS = 600;
  static final int STAY_OPEN_MS = 6000;
  static final int FADE_MS = 650;

  /** Dice of the units that hit at the same number; {@code rolledAt} is not above 0 for bombs. */
  record DiceRow(int rolledAt, List<Die> dice) {
    boolean isCounted() {
      return dice.size() > MAX_DICE_IN_ROW;
    }

    boolean isBombing() {
      return rolledAt <= 0;
    }

    int hits() {
      return (int) dice.stream().filter(die -> die.getType() == Die.DieType.HIT).count();
    }
  }

  /** What a roll is for; {@code aaType} is the map's name for the guns, such as AA. */
  record Phase(Kind kind, String aaType) {
    enum Kind {
      GENERAL,
      FIRST_STRIKE,
      BOMBARDMENT,
      AA,
      BOMBS
    }

    /** The game only tells by the name of the step, "Germans select AA casualties". */
    static Phase of(final @Nullable String step) {
      if (BattleStepStrings.SELECT_NAVAL_BOMBARDMENT_CASUALTIES.equals(step)) {
        return new Phase(Kind.BOMBARDMENT, "");
      }
      final int select = step == null ? -1 : step.indexOf(BattleStepStrings.SELECT_PREFIX);
      if (select < 0 || !step.endsWith(BattleStepStrings.CASUALTIES_SUFFIX)) {
        return new Phase(Kind.GENERAL, "");
      }
      final int start = select + BattleStepStrings.SELECT_PREFIX.length();
      final int end = step.length() - BattleStepStrings.CASUALTIES_SUFFIX.length();
      final String group = start < end ? step.substring(start, end) : BattleStepStrings.UNITS;
      if (group.startsWith(BattleStepStrings.NAVAL_BOMBARD)) {
        return new Phase(Kind.BOMBARDMENT, "");
      }
      if (group.startsWith("first strike")) {
        return new Phase(Kind.FIRST_STRIKE, "");
      }
      return group.startsWith(BattleStepStrings.UNITS)
              || group.startsWith(BattleStepStrings.AIR_FIRE_NON_SUBS)
              || group.equals("suicide")
          ? new Phase(Kind.GENERAL, "")
          : new Phase(Kind.AA, group);
    }
  }

  /** {@code hits} can be more than the dice show, as low luck gives sure hits without a die. */
  record Roll(
      Side side,
      int round,
      Phase phase,
      List<DiceRow> rows,
      int hits,
      double expectedHits,
      long start) {
    long landsAt() {
      return rows.isEmpty() ? start : start + DICE_LAND_MS;
    }
  }

  /**
   * The most that a roll of {@code side} can need room for.
   *
   * @param diceByPower how many dice hit at each number; 0 is for bombs
   * @param targets the units that can be lost to it
   * @param questions what the player can be asked after it, one at a time
   */
  public record LargestRoll(
      Side side,
      Map<Integer, Integer> diceByPower,
      Collection<Unit> targets,
      List<BattleQuestion> questions) {}

  /**
   * How a unit rolls in the battle.
   *
   * @param hitsAt the highest number that hits, or 0 for a unit that can't hit
   * @param boosts what it adds to the number that each unit of these types hits at; 0 for rolls
   * @param boostedBy what units of these types add to the number that it hits at
   */
  public record UnitStrength(
      int hitsAt,
      int rolls,
      int power,
      Map<UnitType, Integer> boosts,
      Map<UnitType, Integer> boostedBy) {
    Support support() {
      return new Support(
          boostedBy.values().stream().mapToInt(Integer::intValue).sum(), !boosts.isEmpty());
    }
  }

  /** What friends add to the number that a unit hits at, and whether it makes them stronger. */
  record Support(int boost, boolean boosting) implements Comparable<Support> {
    static final Support NONE = new Support(0, false);

    @Override
    public int compareTo(final Support other) {
      return Comparator.comparingInt(Support::boost)
          .thenComparing(Support::boosting)
          .compare(this, other);
    }
  }

  public interface Strengths {
    /** Of those units that take part in the battle, with or without the support they get. */
    Map<Unit, UnitStrength> of(
        Side side, Collection<Unit> units, Collection<Unit> enemies, boolean supported);

    /**
     * At first, and after losses that change how strong the others are: of one of the units that
     * help others, or all of them, for each type and for all types together.
     */
    default List<Map<Unit, UnitStrength>> withFewerBoosts(
        final Side side, final Collection<Unit> units, final Collection<Unit> enemies) {
      final Map<Unit, UnitStrength> first = of(side, units, enemies, true);
      final Collection<List<Unit>> boosting =
          first.entrySet().stream()
              .filter(entry -> entry.getValue().support().boosting())
              .map(Map.Entry::getKey)
              .collect(Collectors.groupingBy(Unit::getType))
              .values();
      final Set<Set<Unit>> losses = new HashSet<>();
      boosting.forEach(
          ofType -> {
            losses.add(Set.of(ofType.getFirst()));
            losses.add(Set.copyOf(ofType));
          });
      losses.add(boosting.stream().map(List::getFirst).collect(Collectors.toSet()));
      losses.add(boosting.stream().flatMap(List::stream).collect(Collectors.toSet()));
      final List<Map<Unit, UnitStrength>> strengths = new ArrayList<>(List.of(first));
      for (final Set<Unit> lost : losses) {
        final List<Unit> left = units.stream().filter(unit -> !lost.contains(unit)).toList();
        strengths.add(of(side, left, enemies, true));
      }
      return strengths;
    }
  }

  private record UnitsLeft(Set<Unit> attackers, Set<Unit> defenders) {}

  /**
   * @param side the player's, to color the odds for
   */
  record OddsOnCard(OpeningOdds odds, Side side) {}

  private enum ChangeKind {
    LOST,
    DAMAGED,
    TRANSFORMED,
    LEFT_THE_BATTLE,
    MOVED_AWAY
  }

  /**
   * {@code roll} is the index of the roll that it happened after, or -1. {@code added} has the hits
   * that each unit had taken then.
   */
  private record Change(
      Side side, int roll, ChangeKind kind, Collection<Unit> units, Map<Unit, Integer> added) {}

  @Getter private final Territory territory;
  private final Map<Side, Integer> mostNumbersAtOnce = new EnumMap<>(Side.class);
  private final Map<Side, List<Unit>> startingUnits = new EnumMap<>(Side.class);
  private final Map<Unit, Integer> hitsOfUnitsOnMap;
  private final Map<Side, String> playerNames = new EnumMap<>(Side.class);
  private final boolean bombingRaid;
  private final ToIntBiFunction<Side, Collection<Unit>> tuvOfUnits;
  private final List<Roll> rolls = new ArrayList<>();
  private final List<Change> changes = new ArrayList<>();
  private final Map<Integer, BattleQuestion> answeredLosses = new HashMap<>();
  @Getter @Setter private @Nullable FightOptions fightOptions;
  private final Set<Side> fightingToTheEnd = EnumSet.noneOf(Side.class);
  private final Queue<Runnable> afterLanding = new ArrayDeque<>();

  @Getter(AccessLevel.PACKAGE)
  @Setter
  private List<LargestRoll> largestRolls = List.of();

  private Strengths strengths = (side, units, enemies, supported) -> Map.of();
  private final Map<Side, Map<Unit, UnitStrength>> startingStrengths = new EnumMap<>(Side.class);
  private final Map<Side, Map<Unit, UnitStrength>> startingStrengthsWithoutSupport =
      new EnumMap<>(Side.class);
  private final Map<UnitsLeft, Map<Side, Map<Unit, UnitStrength>>> strengthsLeft = new HashMap<>();
  private final Map<Unit, UnitOwner> owners = new HashMap<>();
  private List<String> steps = List.of();
  private int lastStep = -1;
  private boolean bombsRolled;
  private int bombingDamage;
  @Getter private @Nullable String message;
  private @Nullable Side allRetreated;
  @Getter private boolean over;
  private @Nullable BattleQuestion question;
  // picked, but not reported by the game yet
  private Map<Side, Set<Unit>> lossesOnTheirWay = Map.of();
  private boolean hovered;
  @Getter private long landsAt;
  private long fadesAt;
  private boolean drawnAtRest;
  private boolean kept;
  private @Nullable Runnable skip;
  @Getter private boolean waitingToBeClosed;
  private boolean closesByItself;
  private boolean released;
  @Getter private boolean badge;
  @Getter private boolean openedAgain;

  @Setter(AccessLevel.PACKAGE)
  private boolean otherBattleGoingOn;

  private static final int BEFORE_FIRST_ROLL = -1;
  private static final int FOLLOWS_THE_BATTLE = -2;
  // or the index of a roll
  private int heldRoll = FOLLOWS_THE_BATTLE;

  @Getter(AccessLevel.PACKAGE)
  private @Nullable OddsOnCard openingOdds;

  /**
   * @param hitsOfUnitsOnMap the units that stand in the territory when the battle begins, each with
   *     the hits it has taken
   */
  public BattleCard(
      final Territory territory,
      final String attacker,
      final String defender,
      final Collection<Unit> attackingUnits,
      final Collection<Unit> defendingUnits,
      final Map<Unit, Integer> hitsOfUnitsOnMap,
      final boolean bombingRaid,
      final ToIntBiFunction<Side, Collection<Unit>> tuvOfUnits) {
    this.territory = territory;
    startingUnits.put(Side.OFFENSE, List.copyOf(attackingUnits));
    startingUnits.put(Side.DEFENSE, List.copyOf(defendingUnits));
    rememberOwners(attackingUnits);
    rememberOwners(defendingUnits);
    this.hitsOfUnitsOnMap = Map.copyOf(hitsOfUnitsOnMap);
    playerNames.put(Side.OFFENSE, attacker);
    playerNames.put(Side.DEFENSE, defender);
    this.bombingRaid = bombingRaid;
    this.tuvOfUnits = tuvOfUnits;
  }

  private void rememberOwners(final Collection<Unit> units) {
    units.forEach(unit -> owners.put(unit, new UnitOwner(unit)));
  }

  /** As it was in the battle, as units can be captured later. */
  UnitOwner ownerOf(final Unit unit) {
    return owners.computeIfAbsent(unit, UnitOwner::new);
  }

  public void setOpeningOdds(final OpeningOdds odds, final Side side) {
    openingOdds = new OddsOnCard(odds, side);
  }

  /** Nobody at this computer fights in the battle; {@code skip} makes the AIs finish it at once. */
  public void watch(final Runnable skip) {
    this.skip = skip;
  }

  public boolean isWatched() {
    return skip != null;
  }

  void skip() {
    if (skip != null) {
      land();
      skip.run();
    }
  }

  public void setSteps(final List<String> steps) {
    this.steps = List.copyOf(steps);
  }

  /**
   * Spins the dice. The dice of the roll before land at once if they still spin.
   *
   * @return false if there are no dice to show
   */
  public boolean roll(
      final Side side, final @Nullable String step, final DiceRoll dice, final long now) {
    if (dice.isEmpty() && dice.getHits() == 0) {
      return false;
    }
    land();
    final Map<Integer, List<Die>> byPower = new TreeMap<>();
    for (int i = 0; i < dice.size(); i++) {
      final Die die = dice.getDie(i);
      // units without power roll too on some maps, but can't hit
      if (die.getRolledAt() > 0) {
        byPower.computeIfAbsent(die.getRolledAt(), power -> new ArrayList<>()).add(die);
      }
    }
    final List<DiceRow> rows =
        byPower.entrySet().stream().map(e -> new DiceRow(e.getKey(), e.getValue())).toList();
    // sure hits without a die land at once anyway
    final long start = rows.isEmpty() ? now : startOfRoll(now);
    add(
        new Roll(
            side,
            nextRound(step),
            Phase.of(step),
            rows,
            dice.getHits(),
            dice.getExpectedHits(),
            start));
    return true;
  }

  /** Called once for each bombed unit, with all the raid's dice every time. */
  public void bomb(final List<Die> dice, final int damage, final long now) {
    if (!bombsRolled && !dice.isEmpty()) {
      bombsRolled = true;
      land();
      add(
          new Roll(
              Side.OFFENSE,
              latestRound(),
              new Phase(Phase.Kind.BOMBS, ""),
              List.of(new DiceRow(-1, dice)),
              0,
              0,
              startOfRoll(now)));
    }
    whenLanded(now, () -> bombingDamage += damage);
  }

  /** Whether only casualties are still to be removed before the attacker is asked to retreat. */
  public boolean isAttackerAskedToRetreatNext() {
    if (over || !anyFighterLeft(Side.OFFENSE) || !anyFighterLeft(Side.DEFENSE)) {
      return false;
    }
    final String retreat = playerName(Side.OFFENSE) + BattleStepStrings.ATTACKER_WITHDRAW;
    return steps.stream()
        .skip(lastStep + 1L)
        .filter(step -> !isAboutCasualties(step))
        .findFirst()
        .filter(retreat::equals)
        .isPresent();
  }

  /** Whether one side has nobody left, and nobody rolls again before the battle ends. */
  public boolean isAboutToEnd() {
    return isLastRollOfRound() && !(anyFighterLeft(Side.OFFENSE) && anyFighterLeft(Side.DEFENSE));
  }

  public boolean isLastRollOfRound() {
    return steps.stream()
        .skip(lastStep + 1L)
        .allMatch(step -> isAboutCasualties(step) || isAboutLeaving(step));
  }

  private static boolean isAboutLeaving(final String step) {
    return step.endsWith(BattleStepStrings.ATTACKER_WITHDRAW)
        || step.endsWith(BattleStepStrings.SUBS_WITHDRAW)
        || step.endsWith(BattleStepStrings.SUBS_SUBMERGE);
  }

  private static boolean isAboutCasualties(final String step) {
    return step.startsWith("Remove ")
        || step.contains(BattleStepStrings.SELECT_PREFIX)
        || step.contains(BattleStepStrings.NOTIFY_PREFIX);
  }

  /** Dice that don't spin are drawn as if they had landed already. */
  private static long startOfRoll(final long now) {
    return ClientSetting.spinBattleDice.getValueOrThrow() ? now : now - DICE_LAND_MS;
  }

  private void add(final Roll roll) {
    lossesOnTheirWay = Map.of();
    message = null;
    rolls.add(roll);
    landsAt = roll.landsAt();
    drawnAtRest = false;
  }

  /** A step at or before the one of the last roll means that the battle went on to a new round. */
  private int nextRound(final @Nullable String step) {
    final int index = step == null ? -1 : steps.indexOf(step);
    final boolean newRound = index >= 0 && index <= lastStep;
    if (index >= 0) {
      lastStep = index;
    }
    return latestRound() + (newRound ? 1 : 0);
  }

  public int latestRound() {
    return rolls.isEmpty() ? 1 : rolls.getLast().round();
  }

  /** The game can report a dead unit more than once. */
  public void lose(final Side side, final Collection<Unit> units, final long now) {
    final int roll = rolls.size() - 1;
    final List<Unit> killed = List.copyOf(units);
    whenLanded(
        now,
        () -> {
          final Set<Unit> newlyLost = new LinkedHashSet<>(killed);
          newlyLost.removeAll(new HashSet<>(lostUntil(side, roll)));
          lossesOnTheirWay = Map.of();
          changes.add(new Change(side, roll, ChangeKind.LOST, newlyLost, Map.of()));
        });
  }

  /** {@code units} has a unit once for each hit that it took. */
  public void damage(final Side side, final Collection<Unit> units, final long now) {
    final Change change =
        new Change(side, rolls.size() - 1, ChangeKind.DAMAGED, List.copyOf(units), Map.of());
    whenLanded(now, () -> changes.add(change));
  }

  public void change(
      final Side side,
      final Collection<Unit> removed,
      final Collection<Unit> added,
      final long now) {
    // units that nothing takes the place of only leave the battle and stay in the territory
    final ChangeKind kind = added.isEmpty() ? ChangeKind.LEFT_THE_BATTLE : ChangeKind.TRANSFORMED;
    final Change change =
        new Change(
            side,
            rolls.size() - 1,
            kind,
            List.copyOf(removed),
            added.stream().collect(Collectors.toMap(unit -> unit, Unit::getHits)));
    rememberOwners(added);
    whenLanded(now, () -> changes.add(change));
  }

  /** Units that dived, or planes that broke off, stay in the territory. */
  public void retreat(
      final Collection<Unit> stayed, final Collection<Unit> movedAway, final long now) {
    final int roll = rolls.size() - 1;
    final List<Change> retreats = new ArrayList<>();
    for (final Side side : Side.values()) {
      retreats.add(
          new Change(side, roll, ChangeKind.LEFT_THE_BATTLE, List.copyOf(stayed), Map.of()));
      retreats.add(new Change(side, roll, ChangeKind.MOVED_AWAY, List.copyOf(movedAway), Map.of()));
    }
    whenLanded(now, () -> changes.addAll(retreats));
  }

  public void ask(final BattleQuestion question, final long now) {
    whenLanded(
        now,
        () -> {
          this.question = null;
          question
              .getLosses()
              .ifPresent(losses -> losses.setStrengthsWithout(strengthsWithout(question)));
          this.question = question;
        });
  }

  private Function<Set<Unit>, Map<Unit, UnitStrength>> strengthsWithout(
      final BattleQuestion question) {
    final Side side = question.getSide();
    final Set<Unit> units = getUnitsLeftNow(side);
    final Set<Unit> enemies = getUnitsLeftNow(side.getOpposite());
    return killed -> strengths.of(side, Sets.difference(units, killed), enemies, true);
  }

  public void answer(
      final BattleQuestion question, final BattleQuestion.Answer answer, final long now) {
    land();
    if (question.getLosses().isPresent()) {
      answeredLosses.put(rolls.size() - 1, question);
      lossesOnTheirWay =
          Map.of(question.getSide(), question.getLosses().get().getKilledWithCargo());
    }
    this.question = null;
    drawnAtRest = false;
    answer.action().run();
  }

  public Optional<BattleQuestion> getOpenQuestion() {
    return Optional.ofNullable(question);
  }

  /** The open question, or the losses picked after the earlier roll that the card is held on. */
  Optional<BattleQuestion> getShownQuestion() {
    return isHeld() ? Optional.ofNullable(answeredLosses.get(heldRoll)) : getOpenQuestion();
  }

  public void setFightingToTheEnd(final Side side) {
    fightingToTheEnd.add(side);
  }

  /** Whose options to fight to the end the card offers. */
  Side getSideWithFightOptions() {
    return getOpenQuestion()
        .map(BattleQuestion::getSide)
        .or(() -> fightingToTheEnd.stream().findFirst())
        .orElse(Side.OFFENSE);
  }

  public void askAgain() {
    fightingToTheEnd.clear();
    drawnAtRest = false;
  }

  public boolean isAnsweredByFightingToTheEnd(final BattleQuestion question) {
    return !question.isAlwaysAsked()
        && (question.getSide() == null
            ? !fightingToTheEnd.isEmpty()
            : fightingToTheEnd.contains(question.getSide()));
  }

  public boolean isFightingToTheEnd(final Side side) {
    return fightingToTheEnd.contains(side);
  }

  public boolean isAnyoneFightingToTheEnd() {
    return !over && !fightingToTheEnd.isEmpty();
  }

  public void say(final String message, final long now) {
    whenLanded(
        now,
        () -> {
          this.message = message;
          for (final Side side : Side.values()) {
            if (message.startsWith(playerName(side) + " retreats all units")) {
              allRetreated = side;
            }
          }
        });
  }

  /** The card stays for a moment and then fades. */
  public void end(final @Nullable String message, final long now) {
    whenLanded(
        now,
        () -> {
          over = true;
          question = null;
          if (message != null) {
            this.message = message;
          }
          fadesAt = Math.max(now, landsAt) + stayMs();
          stayOpenWhileLookedAt();
          keepStrengths();
        });
  }

  /** The units and the territory may change before the player looks back at the battle. */
  private void keepStrengths() {
    for (final Side side : Side.values()) {
      getStartingStrengths(side, true);
      getStartingStrengths(side, false);
    }
    for (int roll = -1; roll < rolls.size(); roll++) {
      getStrengthsLeft(getUnitsLeftAfter(roll));
    }
  }

  /** The result of a battle that is over stays until the player closes it. */
  public void askToClose(final BattleQuestion question, final long now) {
    whenLanded(
        now,
        () -> {
          this.question = question;
          waitingToBeClosed = true;
        });
  }

  /** Folds the card of a battle that is over, unless the player looks back through it. */
  public void foldOnceLanded(final long now) {
    whenLanded(
        now,
        () -> {
          if (!isHeld()) {
            shrink();
            released = !kept;
          }
        });
  }

  private int stayMs() {
    if (isHeld()) {
      return STAY_OPEN_MS;
    }
    return kept ? SHRINK_AFTER_MS : STAY_MS;
  }

  private void whenLanded(final long now, final Runnable change) {
    afterLanding.add(change);
    drawnAtRest = false;
    if (now >= landsAt) {
      land();
    }
  }

  private void land() {
    while (!afterLanding.isEmpty()) {
      afterLanding.remove().run();
    }
  }

  public boolean isSpinning(final long now) {
    return now < landsAt;
  }

  /** Moves the card on to {@code now} and returns whether it has to be drawn again. */
  public boolean advance(final long now) {
    if (now >= landsAt) {
      land();
    }
    // the mouse is still on the button that ended the battle, so it must not keep the card open
    if (over && hovered && !kept) {
      fadesAt = Math.max(fadesAt, now + STAY_MS);
    }
    if (over
        && kept
        && !badge
        && !openedAgain
        && (!waitingToBeClosed || closesByItself)
        && now >= fadesAt) {
      shrink();
      return true;
    }
    final boolean fading = isFading(now);
    if (fading || isSpinning(now)) {
      drawnAtRest = false;
      return true;
    }
    final boolean changed = !drawnAtRest;
    drawnAtRest = true;
    return changed;
  }

  private boolean isFading(final long now) {
    return over && !badge && !openedAgain && !(waitingToBeClosed && kept) && now >= fadesAt;
  }

  /** The card becomes a badge when its battle is over, until {@link #release}. */
  public void keep() {
    kept = true;
  }

  /**
   * Takes a badge away. A card that the player looks back through stays until it is closed. Can be
   * called again while the card fades.
   */
  public void release(final long now) {
    closeByItself(now);
    kept = false;
    released = badge;
  }

  /** The phase is over, so the card no longer waits for the player, except while they look back. */
  public void closeByItself(final long now) {
    if (over && isHeld()) {
      openedAgain = true;
      waitingToBeClosed = false;
      question = null;
    } else if (kept && !closesByItself) {
      // the last battle of the phase only just ended
      fadesAt = Math.max(fadesAt, now + STAY_MS);
    }
    closesByItself = true;
  }

  private void shrink() {
    badge = true;
    openedAgain = false;
    waitingToBeClosed = false;
    question = null;
    heldRoll = FOLLOWS_THE_BATTLE;
    drawnAtRest = false;
  }

  /** Shows the whole card of a finished battle again, from its last roll. */
  void openAgain() {
    openAgainAt(rolls.isEmpty() ? FOLLOWS_THE_BATTLE : rolls.size() - 1);
  }

  void openAgainAtOpening() {
    openAgainAt(BEFORE_FIRST_ROLL);
  }

  private void openAgainAt(final int roll) {
    if (badge) {
      badge = false;
      openedAgain = true;
      holdAt(roll);
    }
  }

  public void close() {
    if (openedAgain || waitingToBeClosed) {
      shrink();
      released = !kept;
    }
  }

  /**
   * As the game says at the end of the battle, except for air battles, where it doesn't say. Empty
   * for a stalemate.
   */
  Optional<Side> getWinner() {
    for (final Side side : Side.values()) {
      if ((playerName(side) + " win").equals(message)) {
        return Optional.of(side);
      }
    }
    if (allRetreated != null) {
      return Optional.of(allRetreated.getOpposite());
    }
    final boolean attackerLeft = anyFighterLeft(Side.OFFENSE);
    if (attackerLeft == anyFighterLeft(Side.DEFENSE)) {
      return Optional.empty();
    }
    return Optional.of(attackerLeft ? Side.OFFENSE : Side.DEFENSE);
  }

  private boolean anyFighterLeft(final Side side) {
    // also while the player looks at an earlier roll
    return getUnitsLeft(side, rolls.size() - 1).stream()
        .anyMatch(Matches.unitIsNotInfrastructure());
  }

  public boolean isGone(final long now) {
    return released || opacity(now) <= 0;
  }

  double opacity(final long now) {
    return isFading(now) ? Math.clamp(1 - (now - fadesAt) / (double) FADE_MS, 0, 1) : 1;
  }

  public void setHovered(final boolean hovered, final long now) {
    if (hovered != this.hovered) {
      this.hovered = hovered;
      drawnAtRest = false;
      if (over && hovered && !kept) {
        fadesAt = Math.max(fadesAt, now + STAY_MS);
      }
    }
  }

  /** Whether the card is not at the present, which others may wait for. */
  boolean canGoToNewest() {
    return isHeld() || (openedAgain && (isWatched() || otherBattleGoingOn));
  }

  boolean canGoBack() {
    return (!isHeld() && over) || shownIndex() > BEFORE_FIRST_ROLL;
  }

  boolean canGoForward() {
    return isHeld();
  }

  /** Whether the card shows both sides as they were before the first roll. */
  boolean isAtOpening() {
    if (isHeld()) {
      return heldRoll == BEFORE_FIRST_ROLL;
    }
    final boolean anyoneDecides = getOpenQuestion().map(BattleQuestion::getSide).isPresent();
    // others start fighting at once, and their card only grows if the player looks back that far
    return rolls.isEmpty() && !over && !anyoneDecides && !isWatched();
  }

  /** Holds the card on the roll before, or on the last one when the battle is over. */
  public void goBack(final long now) {
    if (canGoBack()) {
      hold(!isHeld() && over ? shownIndex() : shownIndex() - 1, now);
    }
  }

  /** From the last roll the card follows the battle again, or shows how it ended. */
  void goForward(final long now) {
    if (canGoForward()) {
      final int lastToHold = rolls.size() - (over ? 1 : 2);
      hold(heldRoll < lastToHold ? heldRoll + 1 : FOLLOWS_THE_BATTLE, now);
    }
  }

  /** The card follows the battle again, or shows how it ended. */
  void goToNewest(final long now) {
    if (canGoForward()) {
      hold(FOLLOWS_THE_BATTLE, now);
    }
  }

  /** Holds the card on the first roll of the round before, or before the first round. */
  void goBackRound(final long now) {
    if (canGoBack()) {
      final int round = !isHeld() && over ? shownRound() : shownRound() - 1;
      hold(round == 0 || rolls.isEmpty() ? BEFORE_FIRST_ROLL : firstRollFrom(round), now);
    }
  }

  void goToOpening(final long now) {
    if (over || !rolls.isEmpty()) {
      hold(BEFORE_FIRST_ROLL, now);
    }
  }

  void goForwardRound(final long now) {
    if (canGoForward()) {
      final int next = firstRollFrom(shownRound() + 1);
      hold(next == rolls.size() - 1 && !over ? FOLLOWS_THE_BATTLE : next, now);
    }
  }

  private int firstRollFrom(final int round) {
    return IntStream.range(0, rolls.size())
        .filter(i -> rolls.get(i).round() >= round)
        .findFirst()
        .orElse(FOLLOWS_THE_BATTLE);
  }

  private void holdAt(final int roll) {
    heldRoll = roll;
    drawnAtRest = false;
    if (roll == BEFORE_FIRST_ROLL && openingOdds != null) {
      openingOdds.odds().askFor();
    }
  }

  private void hold(final int roll, final long now) {
    holdAt(roll);
    if (over) {
      fadesAt = Math.max(fadesAt, now + STAY_OPEN_MS);
      stayOpenWhileLookedAt();
    }
  }

  // the AIs wait for the player, so the card must not fold and let them go on
  private void stayOpenWhileLookedAt() {
    if (isHeld() && isWatched() && !badge) {
      openedAgain = true;
    }
  }

  /** Whether the card stays on an earlier moment instead of following the battle. */
  public boolean isHeld() {
    return heldRoll != FOLLOWS_THE_BATTLE;
  }

  private int shownIndex() {
    return isHeld() ? heldRoll : rolls.size() - 1;
  }

  int shownRound() {
    if (heldRoll == BEFORE_FIRST_ROLL) {
      return 0;
    }
    return isHeld() ? rolls.get(heldRoll).round() : latestRound();
  }

  /** The roll the card is held on, else the dice on the table until the battle is over. */
  Optional<Roll> shownRoll() {
    return shownIndex() == BEFORE_FIRST_ROLL || (over && !isHeld())
        ? Optional.empty()
        : Optional.of(rolls.get(shownIndex()));
  }

  /** A raid's target does not fight, so only the raiders get a row. */
  List<Side> sides() {
    return bombingRaid ? List.of(Side.OFFENSE) : List.of(Side.OFFENSE, Side.DEFENSE);
  }

  boolean isBombingRaid() {
    return bombingRaid;
  }

  boolean hasBombed() {
    return bombsRolled && afterLanding.isEmpty();
  }

  int getBombingDamage() {
    return bombingDamage;
  }

  /** How many places on the map the units took when the battle began. */
  int unitPlaces() {
    return (int)
        startingUnits.values().stream()
            .flatMap(Collection::stream)
            .map(UnitOwner::new)
            .distinct()
            .count();
  }

  public String playerName(final Side side) {
    return playerNames.get(side);
  }

  public int unitsLeft(final Side side) {
    return getUnitsLeft(side).size();
  }

  /** After the last roll, whatever roll the card is held on. */
  public Set<Unit> getUnitsLeftNow(final Side side) {
    return getUnitsLeft(side, rolls.size() - 1);
  }

  private Set<Unit> getUnitsLeft(final Side side) {
    return getUnitsLeft(side, shownIndex());
  }

  private Set<Unit> getUnitsLeft(final Side side, final int roll) {
    final Set<Unit> units = new HashSet<>(startingUnits.get(side));
    changesUntil(roll)
        .filter(change -> change.side() == side && change.kind() != ChangeKind.DAMAGED)
        .forEach(
            change -> {
              units.removeAll(Set.copyOf(change.units()));
              units.addAll(change.added().keySet());
            });
    units.removeAll(aboutToBeLost(side));
    return units;
  }

  /** Units, TUV and swing are as they stood after the shown roll, with the losses being picked. */
  public int unitsLost(final Side side) {
    return shownLosses(side).size();
  }

  public int tuvLost(final Side side) {
    return tuvOfUnits.applyAsInt(side, shownLosses(side));
  }

  int tuvLeft(final Side side) {
    return tuvOfUnits.applyAsInt(side, getUnitsLeft(side));
  }

  int startingTuv(final Side side) {
    return tuvOfUnits.applyAsInt(side, startingUnits.get(side));
  }

  int startingUnitCount(final Side side) {
    return startingUnits.get(side).size();
  }

  /** The sum of what the units left hit at, once for each roll. */
  int powerLeft(final Side side) {
    return powerOf(getStrengthsLeft(side));
  }

  public void setStrengths(final Strengths strengths) {
    this.strengths = strengths;
    startingStrengths.clear();
    startingStrengthsWithoutSupport.clear();
    mostNumbersAtOnce.clear();
    strengthsLeft.clear();
  }

  int startingPower(final Side side) {
    return powerOf(getStartingStrengths(side, true));
  }

  private static int powerOf(final Map<Unit, UnitStrength> strengths) {
    return strengths.values().stream().mapToInt(UnitStrength::power).sum();
  }

  /** Kept, as the card is drawn many times. */
  Map<Unit, UnitStrength> getStartingStrengths(final Side side, final boolean supported) {
    return (supported ? startingStrengths : startingStrengthsWithoutSupport)
        .computeIfAbsent(
            side,
            key ->
                strengths.of(
                    side,
                    startingUnits.get(side),
                    startingUnits.get(side.getOpposite()),
                    supported));
  }

  /** How many different numbers the units of a side can hit at, at any one time in the battle. */
  int mostNumbersAtOnce(final Side side) {
    return mostNumbersAtOnce.computeIfAbsent(
        side,
        key ->
            strengths
                .withFewerBoosts(
                    side, startingUnits.get(side), startingUnits.get(side.getOpposite()))
                .stream()
                .mapToInt(
                    units ->
                        (int) units.values().stream().map(UnitStrength::hitsAt).distinct().count())
                .max()
                .orElse(0));
  }

  Map<Unit, UnitStrength> getStrengthsLeft(final Side side) {
    return getStrengthsLeft(getUnitsLeftAfter(shownIndex())).get(side);
  }

  private UnitsLeft getUnitsLeftAfter(final int roll) {
    return new UnitsLeft(getUnitsLeft(Side.OFFENSE, roll), getUnitsLeft(Side.DEFENSE, roll));
  }

  /** Kept, as the card is drawn many times. */
  private Map<Side, Map<Unit, UnitStrength>> getStrengthsLeft(final UnitsLeft units) {
    return strengthsLeft.computeIfAbsent(
        units,
        key ->
            Map.of(
                Side.OFFENSE,
                strengths.of(Side.OFFENSE, units.attackers(), units.defenders(), true),
                Side.DEFENSE,
                strengths.of(Side.DEFENSE, units.defenders(), units.attackers(), true)));
  }

  int attackerTuvSwing() {
    return tuvLost(Side.DEFENSE) - tuvLost(Side.OFFENSE);
  }

  /** Of the whole battle, also while the player looks at an earlier roll. */
  int finalTuvSwing(final Side side) {
    final Side opponent = side.getOpposite();
    final int lastRoll = rolls.size() - 1;
    return tuvOfUnits.applyAsInt(opponent, lostUntil(opponent, lastRoll))
        - tuvOfUnits.applyAsInt(side, lostUntil(side, lastRoll));
  }

  int finalUnitsLost(final Side side) {
    return lostUntil(side, rolls.size() - 1).size();
  }

  private Collection<Unit> shownLosses(final Side side) {
    final Set<Unit> lost = new LinkedHashSet<>(lostUntil(side, shownIndex()));
    lost.addAll(aboutToBeLost(side));
    return lost;
  }

  private Set<Unit> aboutToBeLost(final Side side) {
    if (isHeld()) {
      return Set.of();
    }
    return getOpenQuestion()
        .filter(open -> open.getSide() == side)
        .flatMap(BattleQuestion::getLosses)
        .map(LossSelection::getKilledWithCargo)
        .orElseGet(() -> lossesOnTheirWay.getOrDefault(side, Set.of()));
  }

  private List<Unit> lostUntil(final Side side, final int roll) {
    return changesUntil(roll)
        .filter(change -> change.side() == side && change.kind() == ChangeKind.LOST)
        .flatMap(change -> change.units().stream())
        .toList();
  }

  List<Unit> lostToShownRoll() {
    return changes.stream()
        .filter(change -> change.roll() == shownIndex() && change.kind() == ChangeKind.LOST)
        .flatMap(change -> change.units().stream())
        .toList();
  }

  /** By the hits of the roll that the card shows, without the units that these destroyed. */
  List<Unit> damagedInShownRoll() {
    final List<Unit> lost = lostToShownRoll();
    return changes.stream()
        .filter(change -> change.roll() == shownIndex() && change.kind() == ChangeKind.DAMAGED)
        .flatMap(change -> change.units().stream())
        .distinct()
        .filter(unit -> !lost.contains(unit))
        .toList();
  }

  Set<Unit> getDamagedUnits() {
    return hitsOfUnitsAfter(shownIndex()).entrySet().stream()
        .filter(entry -> entry.getValue() > 0)
        .map(Map.Entry::getKey)
        .collect(Collectors.toSet());
  }

  /** All that a hit only damages, but one of each kind, so that both can need room. */
  Set<Unit> getDamagedUnitsBesideOthers() {
    final Set<UnitOwner> undamaged = new HashSet<>();
    return startingUnits.values().stream()
        .flatMap(Collection::stream)
        .filter(BattleCard::survivesHit)
        .filter(unit -> !undamaged.add(ownerOf(unit)))
        .collect(Collectors.toSet());
  }

  static boolean survivesHit(final Unit unit) {
    return unit.getUnitAttachment().getHitPoints() > 1;
  }

  private Stream<Change> changesUntil(final int roll) {
    return changes.stream().filter(change -> change.roll() <= roll);
  }

  /**
   * The units that are lost, or being picked, but that the game can leave in the territory until
   * the end of the round, as they still fire back.
   */
  Set<Unit> getLostUnitsOnMap() {
    if (over || isHeld()) {
      return Set.of();
    }
    final Set<Unit> lost = new HashSet<>(shownLosses(Side.OFFENSE));
    lost.addAll(shownLosses(Side.DEFENSE));
    return lost;
  }

  /**
   * The units that stood in the territory after the earlier roll that the card is held on, each
   * with the hits it had taken. Empty when the card follows the battle, as the map is right then.
   */
  Optional<Map<Unit, Integer>> getEarlierUnitsOnMap() {
    if (!isHeld()) {
      return Optional.empty();
    }
    return Optional.of(hitsOfUnitsAfter(heldRoll));
  }

  private Map<Unit, Integer> hitsOfUnitsAfter(final int roll) {
    final Map<Unit, Integer> units = new HashMap<>(hitsOfUnitsOnMap);
    changesUntil(roll)
        .forEach(
            change -> {
              switch (change.kind()) {
                case DAMAGED ->
                    change
                        .units()
                        .forEach(unit -> units.computeIfPresent(unit, (u, hits) -> hits + 1));
                case LOST, MOVED_AWAY -> change.units().forEach(units::remove);
                case TRANSFORMED -> {
                  change.units().forEach(units::remove);
                  units.putAll(change.added());
                }
                case LEFT_THE_BATTLE -> {}
              }
            });
    return units;
  }
}
