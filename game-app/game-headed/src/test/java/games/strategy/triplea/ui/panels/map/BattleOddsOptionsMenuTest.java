package games.strategy.triplea.ui.panels.map;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.triplea.odds.calculator.BattleOddsOptions;
import org.junit.jupiter.api.Test;

class BattleOddsOptionsMenuTest {
  @Test
  void anEmptyFieldOrZeroMeansNever() {
    assertThat(BattleOddsOptionsMenu.thresholdFrom("  ")).hasValue(BattleOddsOptions.NEVER);
    assertThat(BattleOddsOptionsMenu.thresholdFrom("0")).hasValue(BattleOddsOptions.NEVER);
  }

  @Test
  void aTypedNumberIsTakenAsItIs() {
    assertThat(BattleOddsOptionsMenu.thresholdFrom(" 12 ")).hasValue(12);
  }

  @Test
  void anythingElseLeavesTheCardAsItWas() {
    assertThat(BattleOddsOptionsMenu.thresholdFrom("abc")).isEmpty();
    assertThat(BattleOddsOptionsMenu.thresholdFrom("-2")).isEmpty();
  }
}
