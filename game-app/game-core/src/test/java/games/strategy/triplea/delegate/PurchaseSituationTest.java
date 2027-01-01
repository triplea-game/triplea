package games.strategy.triplea.delegate;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.Change;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.triplea.Constants;
import games.strategy.triplea.attachments.TerritoryAttachment;
import games.strategy.triplea.attachments.UnitAttachment;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.triplea.java.collections.IntegerMap;

class PurchaseSituationTest {
  private final GameData data = TestMapGameData.WW2V3_1941.getGameData();
  private final GamePlayer germans = data.getPlayerList().getPlayerId("Germans");
  private final GamePlayer russians = data.getPlayerList().getPlayerId("Russians");
  private final GamePlayer japanese = data.getPlayerList().getPlayerId("Japanese");
  private final Territory germany = data.getMap().getTerritoryOrThrow("Germany");
  private final Territory russia = data.getMap().getTerritoryOrThrow("Russia");
  private final UnitAttachment infantry =
      data.getUnitTypeList().getUnitTypeOrThrow("infantry").getUnitAttachment();

  private boolean isChangedForGermansBy(final Change change) {
    final PurchaseSituation before = PurchaseSituation.of(data, germans);
    data.performChange(change);
    return !before.equals(PurchaseSituation.of(data, germans));
  }

  private Change addInfantry(final Territory territory, final GamePlayer owner) {
    return ChangeFactory.addUnits(
        territory, data.getUnitTypeList().getUnitTypeOrThrow("infantry").create(1, owner));
  }

  @Test
  void theOfferCounts() {
    final ProductionRule added =
        new ProductionRule("added", data, new IntegerMap<>(), new IntegerMap<>());
    assertThat(
            isChangedForGermansBy(
                ChangeFactory.addProductionRule(added, germans.getProductionFrontier())))
        .isTrue();
  }

  @Test
  void moneyCountsOnlyIfItIsThePlayersOwn() {
    final var pus = data.getResourceList().getResourceOrThrow(Constants.PUS);
    assertThat(isChangedForGermansBy(ChangeFactory.changeResourcesChange(germans, pus, 5)))
        .isTrue();
    assertThat(isChangedForGermansBy(ChangeFactory.changeResourcesChange(russians, pus, 5)))
        .isFalse();
  }

  @Test
  void ownUnitsAndEnemiesInOwnTerritoryCount() {
    assertThat(isChangedForGermansBy(addInfantry(germany, russians))).isTrue();
    assertThat(isChangedForGermansBy(addInfantry(russia, germans))).isTrue();
    assertThat(isChangedForGermansBy(addInfantry(russia, russians))).isFalse();
    assertThat(isChangedForGermansBy(addInfantry(germany, japanese))).isFalse();
  }

  @Test
  void unitsWaitingToBePlacedCount() {
    final var free = data.getUnitTypeList().getUnitTypeOrThrow("infantry");
    assertThat(isChangedForGermansBy(ChangeFactory.addUnits(germans, free.create(1, germans))))
        .isTrue();
    assertThat(isChangedForGermansBy(ChangeFactory.addUnits(russians, free.create(1, russians))))
        .isFalse();
  }

  @Test
  void theProductionOfAFactoryCounts() {
    assertThat(
            isChangedForGermansBy(
                ChangeFactory.attachmentPropertyChange(
                    TerritoryAttachment.get(germany).orElseThrow(), 1, "production")))
        .isTrue();
  }

  @Test
  void losingAFactoryCounts() {
    assertThat(isChangedForGermansBy(ChangeFactory.changeOwner(germany, russians))).isTrue();
  }

  @Test
  void whatSomeMapsSwitchEveryTurnDoesNotCount() {
    assertThat(
            isChangedForGermansBy(ChangeFactory.attachmentPropertyChange(infantry, "5", "attack")))
        .isFalse();
    data.performChange(
        ChangeFactory.removeUnits(russia, List.copyOf(russia.getUnitCollection().getUnits())));
    assertThat(isChangedForGermansBy(ChangeFactory.changeOwner(russia, germans))).isFalse();
  }
}
