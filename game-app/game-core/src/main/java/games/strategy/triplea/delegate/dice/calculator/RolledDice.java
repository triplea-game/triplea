package games.strategy.triplea.delegate.dice.calculator;

import static com.google.common.base.Preconditions.checkState;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.random.IRandomStats;
import games.strategy.triplea.delegate.DiceRoll;
import games.strategy.triplea.delegate.Die;
import games.strategy.triplea.delegate.power.calculator.TotalPowerAndTotalRolls;
import games.strategy.triplea.delegate.power.calculator.UnitPowerStrengthAndRolls;
import java.util.ArrayList;
import java.util.List;
import lombok.experimental.UtilityClass;

/**
 * Calculates the hits using rolled dice
 *
 * <p>Each firing unit can roll 1 or more dice and the result of the dice is compared to the
 * strength of the unit. If the die is less than the strength, then a hit occurred.
 */
@UtilityClass
public class RolledDice {

  public static DiceRoll calculate(
      final TotalPowerAndTotalRolls totalPowerAndTotalRolls,
      final GamePlayer player,
      final RandomDiceGenerator diceGenerator,
      final String annotation) {

    final int rollCount = totalPowerAndTotalRolls.calculateTotalRolls();
    if (rollCount == 0) {
      return new DiceRoll(List.of(), 0, 0, player.getName());
    }

    final int diceSides = totalPowerAndTotalRolls.getDiceSides();
    final int[] random =
        diceGenerator.apply(diceSides, rollCount, player, IRandomStats.DiceType.COMBAT, annotation);
    checkState(
        random.length == rollCount,
        "Random dice source returned %s dice, expected %s",
        random.length,
        rollCount);
    final List<Die> dice = getDiceHits(random, totalPowerAndTotalRolls.getActiveUnits());
    final int hitCount =
        (int) dice.stream().filter(die -> die.getType() == Die.DieType.HIT).count();

    final int totalPower = totalPowerAndTotalRolls.calculateTotalPower();
    final double expectedHits = ((double) totalPower) / diceSides;

    return new DiceRoll(dice, hitCount, expectedHits, player.getName());
  }

  /**
   * @param dice Rolled dice numbers for each roll that the activeUnits can make
   * @param activeUnits Units that are firing
   * @return A list of Dice
   */
  @VisibleForTesting
  public static List<Die> getDiceHits(
      final int[] dice, final List<UnitPowerStrengthAndRolls> activeUnits) {
    final List<Die> dieList = new ArrayList<>(dice.length);
    int firstRoll = 0;
    for (final UnitPowerStrengthAndRolls unit : activeUnits) {
      final int endRoll = firstRoll + unit.getRolls();
      final int strength = unit.getStrength();
      final int bestRoll = unit.getChooseBestRoll() ? findLowest(dice, firstRoll, endRoll) : -1;
      for (int roll = firstRoll; roll < endRoll; roll++) {
        final Die.DieType hitOrMiss = dice[roll] < strength ? Die.DieType.HIT : Die.DieType.MISS;
        final boolean isIgnored = unit.getChooseBestRoll() && roll != bestRoll;
        dieList.add(new Die(dice[roll], strength, isIgnored ? Die.DieType.IGNORED : hitOrMiss));
      }
      firstRoll = endRoll;
    }
    return dieList;
  }

  /** Index of the first of the lowest dice from start (inclusive) to end (exclusive). */
  private static int findLowest(final int[] dice, final int start, final int end) {
    int lowest = start;
    for (int i = start + 1; i < end; i++) {
      if (dice[i] < dice[lowest]) {
        lowest = i;
      }
    }
    return lowest;
  }
}
