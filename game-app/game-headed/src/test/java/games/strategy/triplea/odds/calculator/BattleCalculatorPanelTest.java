package games.strategy.triplea.odds.calculator;

import static org.assertj.core.api.Assertions.assertThat;

import java.text.DecimalFormatSymbols;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class BattleCalculatorPanelTest {
  private static final char DECIMAL_SEPARATOR =
      DecimalFormatSymbols.getInstance().getDecimalSeparator();

  @ParameterizedTest
  @CsvSource({
    "200, 47%",
    "9999, 47%",
    "10000, 46.6%",
    "99999, 46.6%",
    "100000, 46.60%",
  })
  void moreRunsShowMoreDecimals(final int runCount, final String expected) {
    assertThat(BattleCalculatorPanel.formatPercentage(0.466_02, runCount))
        .isEqualTo(expected.replace('.', DECIMAL_SEPARATOR));
  }

  @ParameterizedTest
  @CsvSource({
    "0, 10000, 0.0%",
    "0.8, 100000, 80.00%",
    "1, 100000, 100.00%",
  })
  void zeroDecimalsAreKept(final double fraction, final int runCount, final String expected) {
    assertThat(BattleCalculatorPanel.formatPercentage(fraction, runCount))
        .isEqualTo(expected.replace('.', DECIMAL_SEPARATOR));
  }
}
