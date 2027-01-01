package games.strategy.triplea.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.ResourceCollection;
import games.strategy.triplea.Constants;
import games.strategy.triplea.ui.ProductionRepairPanel.UnitsHint;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.triplea.java.collections.IntegerMap;

final class ProductionRepairPanelTest {
  @Test
  void noRepairTabForANationWithoutRepairRules() {
    final GamePlayer china = mock(GamePlayer.class);

    assertThat(
            ProductionRepairPanel.forPurchaseTab(
                china,
                Set.of(china),
                mock(GameData.class),
                Map.of(),
                new IntegerMap<>(),
                new IntegerMap<>(),
                new IntegerMap<>(),
                IntegerMap::new,
                () -> {},
                mock(UiContext.class)))
        .isEmpty();
  }

  private final GameData data = TestMapGameData.WW2V3_1941.getGameData();
  private final Resource pus = data.getResourceList().getResourceOrThrow(Constants.PUS);

  private ResourceCollection pus(final int amount) {
    final IntegerMap<Resource> resources = new IntegerMap<>();
    resources.put(pus, amount);
    return new ResourceCollection(data, resources);
  }

  @Test
  void withoutPlannedUnitsTheTextIsAsBefore() {
    assertThat(
            ProductionRepairPanel.leftText(
                pus(40), pus(49), new IntegerMap<>(), UnitsHint.BUY_FEWER_ON_BUY_TAB))
        .isEqualTo("You have 40 PUs left.<br>Out of 49 PUs");
  }

  @Test
  void unitsTakingPartSayHowMuchOfTheRealTotal() {
    assertThat(
            ProductionRepairPanel.leftText(
                pus(9), pus(49), pus(40).getResourcesCopy(), UnitsHint.NONE))
        .isEqualTo(
            "You have 9 PUs left.<br>Out of 49 PUs, with 40 PUs going to the units you planned.");
  }

  @Test
  void unitsTakingAllSaySoInsteadOfOutOfNothing() {
    assertThat(
            ProductionRepairPanel.leftText(
                pus(0), pus(49), pus(49).getResourcesCopy(), UnitsHint.NONE))
        .isEqualTo("You have nothing left.<br>All 49 PUs are going to the units you planned.");
  }

  @Test
  void onTheRepairTabUnitsTakingAllSayWhatToDo() {
    assertThat(
            ProductionRepairPanel.leftText(
                pus(0), pus(49), pus(49).getResourcesCopy(), UnitsHint.BUY_FEWER_ON_BUY_TAB))
        .endsWith("<br>Buy fewer units on the other tabs to repair.");
  }
}
