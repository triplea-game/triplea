package games.strategy.triplea.ui.panels.map;

import games.strategy.triplea.delegate.battle.BattleState.Side;
import games.strategy.triplea.odds.calculator.BattleOddsOptions;
import games.strategy.triplea.odds.calculator.BattleOddsOptions.Option;
import games.strategy.triplea.settings.ClientSetting;
import java.util.EnumSet;
import java.util.Set;
import lombok.Getter;

/**
 * How a player who fights a battle to the end wants it to be fought. Changes are kept for the next
 * battles.
 */
public final class FightOptions {
  private final Set<Option> offered;
  private final BattleOddsOptions defaults;
  private final Runnable onChange;
  @Getter private BattleOddsOptions chosen;

  public FightOptions(final Set<Option> offered, final Runnable onChange) {
    this.offered = offered;
    this.onChange = onChange;
    defaults = BattleOddsOptions.defaults();
    chosen =
        ClientSetting.battleCardFightOptions
            .getValue()
            .flatMap(BattleOddsOptions::fromText)
            .orElse(defaults);
  }

  public void choose(final BattleOddsOptions options) {
    chosen = options;
    // without a choice of their own, players keep following the defaults
    ClientSetting.battleCardFightOptions.setValueAndFlush(isChanged() ? options.toText() : null);
    onChange.run();
  }

  void reset() {
    choose(defaults);
  }

  /** Only what the side decides itself. */
  Set<Option> offeredTo(final Side side) {
    if (side == Side.DEFENSE) {
      return EnumSet.of(Option.DEFENDER_LOSS_ORDER);
    }
    final Set<Option> options = EnumSet.copyOf(offered);
    options.remove(Option.DEFENDER_LOSS_ORDER);
    return options;
  }

  public boolean isChanged() {
    return !chosen.equals(defaults);
  }
}
