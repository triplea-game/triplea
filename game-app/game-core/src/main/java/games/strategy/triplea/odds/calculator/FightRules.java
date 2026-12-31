package games.strategy.triplea.odds.calculator;

import games.strategy.engine.data.Unit;
import games.strategy.triplea.ai.AiUtils;
import games.strategy.triplea.delegate.Matches;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import javax.annotation.Nullable;
import org.triplea.java.collections.CollectionUtils;

/** What a side does by itself in a fight, in the battle calculator and in a real battle. */
final class FightRules {
  private FightRules() {}

  /** A threshold below 0 is turned off. */
  static boolean isRetreatDue(
      final int round,
      final Collection<Unit> unitsLeft,
      final int retreatAfterRound,
      final int retreatWhenUnitsLeft,
      final boolean retreatWhenOnlyAirLeft) {
    if (retreatAfterRound > -1 && round >= retreatAfterRound) {
      return true;
    }
    if (retreatWhenOnlyAirLeft) {
      // lets say we have a bunch of 3 attack air unit, and a 4 attack non-air unit,
      // and we want to retreat when we have all air units left + that 4 attack non-air (cus it gets
      // taken casualty last)
      // then we add the number of air, to the retreat after X left number (which we would set to
      // '1')
      final int retreatNum =
          CollectionUtils.countMatches(unitsLeft, Matches.unitIsAir())
              + Math.max(0, retreatWhenUnitsLeft);
      if (retreatNum >= unitsLeft.size()) {
        return true;
      }
    }
    return retreatWhenUnitsLeft > -1 && retreatWhenUnitsLeft >= unitsLeft.size();
  }

  /**
   * As many units as suggested.
   *
   * @param orderOfLosses comes before keeping a land unit; the suggestion is used where it ends
   */
  static List<Unit> chooseKilled(
      final Collection<Unit> selectFrom,
      final List<Unit> suggested,
      final boolean keepAtLeastOneLand,
      final @Nullable List<Unit> orderOfLosses) {
    if (orderOfLosses != null && !suggested.isEmpty()) {
      final Set<Unit> selectable = Set.copyOf(selectFrom);
      final List<Unit> killed =
          new ArrayList<>(
              orderOfLosses.stream().filter(selectable::contains).limit(suggested.size()).toList());
      if (!killed.isEmpty()) {
        final List<Unit> others = new ArrayList<>(suggested);
        others.removeAll(killed);
        killed.addAll(others.subList(0, suggested.size() - killed.size()));
        return killed;
      }
    }
    return keepAtLeastOneLand ? keepOneLand(selectFrom, suggested) : new ArrayList<>(suggested);
  }

  private static List<Unit> keepOneLand(
      final Collection<Unit> selectFrom, final List<Unit> suggested) {
    final List<Unit> killed = new ArrayList<>(suggested);
    final List<Unit> notKilled = new ArrayList<>(selectFrom);
    notKilled.removeAll(killed);
    // no land units left, but we have a non land unit to kill and land unit was killed
    if (notKilled.stream().noneMatch(Matches.unitIsLand())
        && notKilled.stream().anyMatch(Matches.unitIsNotLand())
        && killed.stream().anyMatch(Matches.unitIsLand())) {
      final List<Unit> notKilledAndNotLand =
          CollectionUtils.getMatches(notKilled, Matches.unitIsNotLand());
      // sort according to cost
      notKilledAndNotLand.sort(AiUtils.getCostComparator());
      // remove the last killed land unit, this should be the strongest
      killed.remove(CollectionUtils.getMatches(killed, Matches.unitIsLand()).getLast());
      // add the cheapest unit
      killed.add(notKilledAndNotLand.get(0));
    }
    return killed;
  }
}
