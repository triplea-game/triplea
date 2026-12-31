package games.strategy.triplea.ui.panels.map;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.data.Territory;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import java.awt.event.KeyEvent;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.ToDoubleBiFunction;
import javax.annotation.Nullable;

/**
 * The battles that still have to be fought, each with a card on the map. The cards pop up together
 * when the battles begin. A click on one starts its battle, and so does enter or space for the one
 * that tab went to. The map only moves on to the next one, and the next one only starts by itself,
 * if the player wants that. Only used on the event dispatch thread.
 */
final class WaitingBattles {
  static final int POP_UP_MS = 220;
  // long enough to see where the map went
  static final int STARTS_BY_ITSELF_MS = 600;
  static final int RESULT_SHOWN_MS = 600;
  private static final int NEXT_POPS_UP_MS = 35;
  private static final int LAST_POPS_UP_MS = 350;

  /**
   * How to draw the card of a battle.
   *
   * @param canStart false while another battle is fought
   * @param next whether enter starts it
   * @param size grows to 1, and briefly a bit beyond, while the card pops up
   */
  record Look(boolean canStart, boolean next, double scale) {}

  private final Consumer<Territory> moveMapTo;
  private final ToDoubleBiFunction<Territory, Territory> distance;
  private final BooleanSupplier playsInARow;
  private final LongSupplier clock;
  private final Map<Territory, Long> popsUpAt = new HashMap<>();
  private final KeyPresses keyPresses;
  private List<WaitingBattle> battles = List.of();
  // null while a battle is fought
  private @Nullable Consumer<WaitingBattle> fight;
  // null until all battles are fought
  private @Nullable Runnable done;
  private long doneSince;
  private @Nullable WaitingBattle next;
  private boolean nextShown;
  private long nextShownSince;
  private @Nullable Long lastGoneAt;
  private @Nullable Long movesOnAt;
  private @Nullable WaitingBattle lastStarted;
  private final Set<BattlePlace> startedBefore = new HashSet<>();

  private record BattlePlace(Territory territory, BattleType type) {}

  WaitingBattles(
      final Consumer<Territory> moveMapTo,
      final ToDoubleBiFunction<Territory, Territory> distance,
      final BooleanSupplier playsInARow,
      final LongSupplier clock) {
    this.moveMapTo = moveMapTo;
    this.distance = distance;
    this.playsInARow = playsInARow;
    this.clock = clock;
    keyPresses = new KeyPresses(clock);
  }

  /**
   * @param lastBattleShown whether the card of the last battle is still there to be looked at, in
   *     which case the map only moves on after {@link #lastBattleGone}
   */
  void choose(
      final List<WaitingBattle> battles,
      final boolean lastBattleShown,
      final Consumer<WaitingBattle> fight) {
    this.battles = List.copyOf(battles);
    battles.forEach(WaitingBattle::askForOdds);
    this.fight = fight;
    done = null;
    next =
        ready().stream()
            .min(
                // the host refused to start the last one when it is still there
                Comparator.comparing((WaitingBattle battle) -> isLastStarted(battle))
                    .thenComparingDouble(
                        battle ->
                            lastStarted == null
                                ? 0
                                : distance.applyAsDouble(
                                    lastStarted.territory(), battle.territory())))
            .orElse(null);
    nextShown = false;
    movesOnAt = null;
    popUp();
    if (!lastBattleShown) {
      moveOn();
    }
  }

  /** Shows battles that nobody here can start. */
  void showOfOthers(final List<WaitingBattle> battles) {
    this.battles = List.copyOf(battles);
    battles.forEach(WaitingBattle::askForOdds);
    fight = null;
    done = null;
    next = null;
    popUp();
  }

  private void popUp() {
    popsUpAt.keySet().retainAll(getTerritories());
    for (final Territory territory : getTerritories()) {
      final int delay = Math.min(LAST_POPS_UP_MS, NEXT_POPS_UP_MS * popsUpAt.size());
      popsUpAt.putIfAbsent(territory, clock.getAsLong() + delay);
    }
  }

  void waitForDone(final Runnable done) {
    battles = List.of();
    fight = null;
    next = null;
    this.done = done;
    doneSince = clock.getAsLong();
  }

  /** Not at once, as the map can move away from the result of the last battle. */
  private void moveOn() {
    if (isPlayingInARow() && next != null) {
      final long now = clock.getAsLong();
      movesOnAt = lastGoneAt == null ? now : Math.max(now, lastGoneAt + RESULT_SHOWN_MS);
      moveOnWhenDue();
    }
  }

  private void moveOnWhenDue() {
    if (movesOnAt != null && clock.getAsLong() >= movesOnAt) {
      movesOnAt = null;
      if (isPlayingInARow()) {
        showNext();
      }
    }
  }

  /** The player starts the first one. */
  private boolean isPlayingInARow() {
    return lastStarted != null && playsInARow.getAsBoolean();
  }

  boolean isGoingOnByItself() {
    return movesOnAt != null || isNextStartingByItself();
  }

  /** Not for a battle that was started before, which the host refused. */
  private boolean isNextStartingByItself() {
    return fight != null
        && next != null
        && nextShown
        && isPlayingInARow()
        && !startedBefore.contains(new BattlePlace(next.territory(), next.type()));
  }

  void goOnWhenDue() {
    moveOnWhenDue();
    if (isNextStartingByItself() && clock.getAsLong() >= nextShownSince + STARTS_BY_ITSELF_MS) {
      start(next);
    }
  }

  boolean isPoppingUp() {
    return popsUpAt.values().stream().anyMatch(start -> clock.getAsLong() < start + POP_UP_MS);
  }

  private boolean isLastStarted(final WaitingBattle battle) {
    return lastStarted != null && isSame(battle, lastStarted);
  }

  /** Only changes what is known of the battles that wait already. */
  void update(final List<WaitingBattle> changed) {
    battles =
        battles.stream()
            .map(
                battle ->
                    changed.stream()
                        .filter(other -> isSame(battle, other))
                        .findFirst()
                        .orElse(battle))
            .toList();
    battles.forEach(WaitingBattle::askForOdds);
    if (next != null) {
      next = battles.stream().filter(battle -> isSame(battle, next)).findFirst().orElse(null);
    }
  }

  private static boolean isSame(final WaitingBattle one, final WaitingBattle other) {
    return one.territory().equals(other.territory()) && one.type() == other.type();
  }

  /** Its first message can come after the card of the battle before is gone. */
  void battleShown() {
    lastGoneAt = null;
  }

  void lastBattleGone() {
    if (lastGoneAt == null) {
      lastGoneAt = clock.getAsLong();
      // enter closes the last battle too, and pressing it twice must not end the phase
      doneSince = lastGoneAt;
    }
    if (fight != null && !nextShown && movesOnAt == null) {
      moveOn();
    }
  }

  private void showNext() {
    if (next != null) {
      movesOnAt = null;
      nextShown = true;
      nextShownSince = clock.getAsLong();
      moveMapTo.accept(next.territory());
    }
  }

  /** The player chose this battle, here or in the list beside the map. */
  void started(final Territory territory, final BattleType type) {
    lastStarted = new WaitingBattle(territory, type, null, List.of(), List.of());
    startedBefore.add(new BattlePlace(territory, type));
    battles = battles.stream().filter(battle -> !battle.territory().equals(territory)).toList();
    fight = null;
    next = null;
    lastGoneAt = null;
    movesOnAt = null;
  }

  void clear() {
    battles = List.of();
    fight = null;
    done = null;
    next = null;
    lastStarted = null;
    lastGoneAt = null;
    movesOnAt = null;
    startedBefore.clear();
    popsUpAt.clear();
  }

  /** The next one comes last, so that its card is on top of the others. */
  List<WaitingBattle> getBattles() {
    return battles.stream()
        .sorted(Comparator.comparing(battle -> nextShown && battle.equals(next)))
        .toList();
  }

  List<Territory> getTerritories() {
    return battles.stream().map(WaitingBattle::territory).toList();
  }

  void clicked(final Territory territory) {
    battles.stream()
        .filter(battle -> battle.territory().equals(territory) && battle.isReady())
        .findFirst()
        .ifPresent(this::start);
  }

  private void start(final WaitingBattle battle) {
    if (fight != null) {
      fight.accept(battle);
    }
  }

  boolean keyPressed(final KeyEvent e) {
    final boolean isNew = keyPresses.isNew(e);
    final boolean tab = e.getKeyCode() == KeyEvent.VK_TAB;
    if (done != null && !tab && BattleCardControls.isPlainButtonKey(e)) {
      if (e.getKeyCode() == KeyEvent.VK_ENTER
          && isNew
          && clock.getAsLong() >= doneSince + BattleCardControls.NEW_ANSWER_WAITS_MS) {
        done.run();
      }
      return true;
    }
    if (fight == null || next == null || !BattleCardControls.isPlainButtonKey(e)) {
      return false;
    }
    if (tab) {
      final List<WaitingBattle> ready = ready();
      final int step = !nextShown ? 0 : e.isShiftDown() ? -1 : 1;
      next = ready.get(Math.floorMod(ready.indexOf(next) + step, ready.size()));
      showNext();
    } else if (isNew && !nextShown) {
      // the player may not have seen this one yet
      showNext();
    } else if (isNew
        && clock.getAsLong() >= nextShownSince + BattleCardControls.NEW_ANSWER_WAITS_MS) {
      start(next);
    }
    return true;
  }

  void keyReleased(final KeyEvent e) {
    keyPresses.released(e);
  }

  void focusGained() {
    keyPresses.focusGained();
  }

  void focusLost() {
    keyPresses.focusLost();
  }

  Look getLook(final WaitingBattle battle) {
    return new Look(
        fight != null && battle.isReady(),
        nextShown && battle.equals(next),
        sizeAt(clock.getAsLong() - popsUpAt.getOrDefault(battle.territory(), 0L)));
  }

  @VisibleForTesting
  static double sizeAt(final long sincePopUp) {
    if (sincePopUp >= POP_UP_MS) {
      return 1;
    }
    final double left = Math.min(1, 1 - sincePopUp / (double) POP_UP_MS);
    return Math.max(0, 1 + left * left * (1.7 - 2.7 * left));
  }

  private List<WaitingBattle> ready() {
    return battles.stream().filter(WaitingBattle::isReady).toList();
  }
}
