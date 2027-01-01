package games.strategy.triplea.delegate;

import games.strategy.engine.data.serializer.SaveFields;
import games.strategy.engine.data.serializer.SaveRef.RefKind;
import games.strategy.triplea.delegate.Die.DieType;
import lombok.experimental.UtilityClass;

/** Turns the dice that steps pass on to each other into JSON and back. */
@UtilityClass
public class DiceRollJson {

  public static void write(final DiceRoll roll, final SaveFields out) {
    out.putObjects(
        "rolls",
        roll.getRolls(),
        (die, dieOut) -> {
          dieOut.put("value", die.getValue());
          dieOut.put("rolledAt", die.getRolledAt());
          dieOut.put("type", die.getType());
        });
    out.put("hits", roll.getHits());
    out.put("expectedHits", roll.getExpectedHits());
    out.put("player", roll.getPlayerName());
  }

  public static DiceRoll read(final SaveFields in) {
    return new DiceRoll(
        in.objects(
            "rolls",
            die ->
                new Die(
                    die.number("value", 0, Integer.MAX_VALUE),
                    die.number("rolledAt"),
                    die.constant("type", DieType.class))),
        in.number("hits", 0, Integer.MAX_VALUE),
        in.decimal("expectedHits"),
        // null in the rolls of some old releases
        in.nameOrNull(RefKind.PLAYER, "player"));
  }
}
