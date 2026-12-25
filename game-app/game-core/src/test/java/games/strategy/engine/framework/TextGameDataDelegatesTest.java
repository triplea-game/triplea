package games.strategy.engine.framework;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import games.strategy.engine.delegate.IDelegate;
import games.strategy.triplea.delegate.TestDelegate;
import java.io.IOException;
import org.junit.jupiter.api.Test;

class TextGameDataDelegatesTest {

  /**
   * Saves hold these labels, so a label that changes makes existing saves unreadable. When this
   * fails because a delegate was renamed, keep its old label working. Add the label of a new
   * delegate here.
   */
  @Test
  void labelsAreUnchanged() {
    assertThat(TextGameDataDelegates.labels())
        .containsExactlyInAnyOrder(
            "BattleDelegate",
            "BidPlaceDelegate",
            "BidPurchaseDelegate",
            "EditDelegate",
            "EndRoundDelegate",
            "EndTurnDelegate",
            "InitializationDelegate",
            "MoveDelegate",
            "NoAirCheckPlaceDelegate",
            "NoPuEndTurnDelegate",
            "NoPuPurchaseDelegate",
            "PlaceDelegate",
            "PoliticsDelegate",
            "PurchaseDelegate",
            "RandomStartDelegate",
            "SpecialMoveDelegate",
            "TechActivationDelegate",
            "TechnologyDelegate",
            "TwoIfBySeaEndTurnDelegate",
            "UserActionDelegate");
  }

  @Test
  void everyLabelStandsForTheDelegateItIsSavedFrom() throws Exception {
    for (final String label : TextGameDataDelegates.labels()) {
      final IDelegate delegate = TextGameDataDelegates.newDelegate(label);

      assertThat(TextGameDataDelegates.toLabel(delegate)).isEqualTo(label);
    }
  }

  @Test
  void unknownLabelIsRefused() {
    // a class that exists, but its label is the short name
    final String className = "games.strategy.triplea.delegate.MoveDelegate";

    assertThatThrownBy(() -> TextGameDataDelegates.newDelegate(className))
        .isInstanceOf(IOException.class)
        .hasMessage("Save contains an unknown delegate type: " + className);
  }

  @Test
  void delegateThatCouldNotBeReadBackIsNotSaved() {
    assertThatThrownBy(() -> TextGameDataDelegates.toLabel(new TestDelegate()))
        .isInstanceOf(IOException.class)
        .hasMessageContaining("TestDelegate");
  }
}
