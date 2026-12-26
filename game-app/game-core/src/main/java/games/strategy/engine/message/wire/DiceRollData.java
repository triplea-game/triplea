package games.strategy.engine.message.wire;

import games.strategy.triplea.delegate.DiceRoll;
import games.strategy.triplea.delegate.Die;
import java.util.List;
import java.util.stream.Collectors;
import javax.annotation.Nullable;

/** The dice of a {@link DiceRoll}, with the numbers that a display shows next to them. */
public final class DiceRollData {
  private final List<DieRollData> rolls;
  private final int hits;
  private final double expectedHits;
  @Nullable private final String playerName;

  public DiceRollData(final DiceRoll dice) {
    this.rolls = DieRollData.of(dice.getRolls());
    this.hits = dice.getHits();
    this.expectedHits = dice.getExpectedHits();
    this.playerName = dice.getPlayerName();
  }

  public DiceRoll toDiceRoll() {
    return new DiceRoll(DieRollData.toDice(rolls), hits, expectedHits, playerName);
  }

  /** One of the dice. */
  public static final class DieRollData {
    private final String type;
    private final int rolledAt;
    private final int value;

    private DieRollData(final Die die) {
      this.type = die.getType().name();
      this.rolledAt = die.getRolledAt();
      this.value = die.getValue();
    }

    public static List<DieRollData> of(final List<Die> dice) {
      return dice.stream().map(DieRollData::new).collect(Collectors.toList());
    }

    public static List<Die> toDice(final List<DieRollData> dice) {
      return dice.stream()
          .map(die -> new Die(die.value, die.rolledAt, Die.DieType.valueOf(die.type)))
          .collect(Collectors.toList());
    }
  }
}
