package games.strategy.engine.history;

import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.Change;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.GameDataUtils;
import games.strategy.triplea.xml.TestMapGameData;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

final class HistorySaveCopyTest {
  private final GameData viewed = TestMapGameData.REVISED.getGameData();
  private final Unit unit = territory("Germany", viewed).getUnits().iterator().next();

  @Test
  void cuttingTheHistoryOfASaveCopyRewindsTheCopyOnly() {
    final HistoryWriter writer = viewed.getHistory().getHistoryWriter();
    writer.startNextStep("germansCombatMove", "move", germans(viewed), "Combat Move");
    writer.startEvent("before the move");
    recordChange(Unit.PropertyName.BONUS_MOVEMENT, 1);
    writer.startEvent("the move");
    recordChange(Unit.PropertyName.ALREADY_MOVED, BigDecimal.ONE);
    viewed.getHistory().enableSeeking(null);
    final HistoryNode step = (HistoryNode) viewed.getHistory().getLastNode().getParent();
    final HistoryNode beforeTheMove = (HistoryNode) step.getChildAt(0);

    final GameData saveCopy =
        GameDataUtils.cloneGameData(
                viewed,
                GameDataManager.Options.builder()
                    .withHistoryCopyMode(GameDataManager.Options.HistoryCopyMode.DEEP)
                    .withDelegates(true)
                    .build())
            .orElseThrow();
    saveCopy.getHistory().removeAllHistoryAfterNode(beforeTheMove);

    assertThat(saveCopy.getUnits().get(unit.getId()).getAlreadyMoved())
        .as("the saved game is back at the point before the move")
        .isEqualByComparingTo(BigDecimal.ZERO);
    assertThat(unit.getAlreadyMoved())
        .as("the open history view still shows the move")
        .isEqualByComparingTo(BigDecimal.ONE);
    assertThat(saveCopy.getHistory().getLastNode().getTitle()).isEqualTo("before the move");
  }

  private void recordChange(final Unit.PropertyName property, final Object value) {
    final Change change = ChangeFactory.unitPropertyChange(unit, value, property);
    viewed.performChange(change);
    viewed.getHistory().getHistoryWriter().addChange(change);
  }
}
