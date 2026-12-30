package games.strategy.triplea.ui.panels.map;

import java.util.Optional;
import java.util.function.Consumer;
import javax.annotation.Nullable;

/**
 * The odds of a battle as they were before its first roll. They take time to work out, so that only
 * starts when they are asked for. Only used on the event dispatch thread.
 */
public final class OpeningOdds {
  private final Consumer<Consumer<Optional<BattleOddsCard>>> calculation;
  private boolean askedFor;
  private boolean calculating;
  private @Nullable BattleOddsCard result;

  /** The calculation gives its result, if any, on the event dispatch thread. */
  public OpeningOdds(final Consumer<Consumer<Optional<BattleOddsCard>>> calculation) {
    this.calculation = calculation;
  }

  public void askFor() {
    if (askedFor) {
      return;
    }
    askedFor = true;
    calculating = true;
    calculation.accept(
        odds -> {
          calculating = false;
          result = odds.orElse(null);
        });
  }

  boolean isCalculating() {
    return calculating;
  }

  public Optional<BattleOddsCard> getResult() {
    return Optional.ofNullable(result);
  }
}
