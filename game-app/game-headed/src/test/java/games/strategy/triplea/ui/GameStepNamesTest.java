package games.strategy.triplea.ui;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class GameStepNamesTest {
  @ParameterizedTest
  @ValueSource(
      strings = {
        "Activate Technology",
        "Airborne Attack Move",
        "Bid Placement",
        "Bid Purchase",
        "Buy During Combat Move",
        "Buy During Non Combat Move",
        "Combat",
        "Combat Move",
        "Non Combat Move",
        "Place Units",
        "Politics",
        "Purchase Units",
        "Research Technology",
        "Round Complete",
        "Turn Complete",
        "A step that only one map has"
      })
  void englishNamesAreThoseOfTheMap(final String stepName) {
    assertThat(GameStepNames.getDisplayName(stepName)).isEqualTo(stepName);
  }
}
