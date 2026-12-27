package games.strategy.engine.lobby.client.ui.action;

import games.strategy.engine.framework.I18n;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import lombok.AllArgsConstructor;

/** The possible time units and corresponding mappings. */
@AllArgsConstructor
enum ActionTimeUnit {
  MINUTES("lobby.ActionTimeUnit.minutes", minutes -> (long) minutes),

  HOURS("lobby.ActionTimeUnit.hours", TimeUnit.HOURS::toMinutes),

  DAYS("lobby.ActionTimeUnit.days", TimeUnit.DAYS::toMinutes),

  WEEKS("lobby.ActionTimeUnit.weeks", durationUnit -> TimeUnit.DAYS.toMinutes(durationUnit * 7L)),

  MONTHS(
      "lobby.ActionTimeUnit.months", durationUnit -> TimeUnit.DAYS.toMinutes(durationUnit * 30L));

  private final String displayNameKey;

  private final Function<Integer, Long> toMinuteFunction;

  @Override
  public String toString() {
    return I18n.text(displayNameKey);
  }

  long toMinutes(final int value) {
    return toMinuteFunction.apply(value);
  }
}
