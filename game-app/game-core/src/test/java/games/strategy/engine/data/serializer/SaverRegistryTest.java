package games.strategy.engine.data.serializer;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SaverRegistryTest {

  /**
   * Saves hold these labels, so a label that changes makes existing saves unreadable. Add the label
   * of a new saver here. When this fails because a class was renamed, override {@link
   * TextSaver#label()} to return the old name.
   */
  @Test
  void labelsAreUnchanged() {
    assertThat(SaverRegistry.all().stream().map(TextSaver::label))
        .containsExactlyInAnyOrder(
            "AbstractMoveExtendedDelegateState",
            "BaseDelegateState",
            "BattleExtendedDelegateState",
            "BattleRecords",
            "BattleTracker",
            "BidPurchaseExtendedDelegateState",
            "EndRoundExtendedDelegateState",
            "EndTurnExtendedDelegateState",
            "InitializationExtendedDelegateState",
            "MoveExtendedDelegateState",
            "PlaceExtendedDelegateState",
            "PoliticsExtendedDelegateState",
            "PurchaseExtendedDelegateState",
            "RandomStartExtendedDelegateState",
            "RocketsFireHelper",
            "SpecialMoveExtendedDelegateState",
            "TechActivationExtendedDelegateState",
            "TechnologyExtendedDelegateState",
            "UserActionExtendedDelegateState");
  }
}
