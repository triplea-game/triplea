package games.strategy.triplea.ai.pro;

import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.player.PlayerBridge;
import games.strategy.triplea.ai.AiRandom;
import games.strategy.triplea.ai.pro.ProPlannedMoves.PlannedMove;
import games.strategy.triplea.delegate.PurchaseDelegate;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.sonatype.goodies.prefs.memory.MemoryPreferences;

class ProPlannedMovesTest {
  @BeforeEach
  void setUp() {
    final Random random = new Random(1);
    AiRandom.setSource(() -> random);
    ClientSetting.setPreferences(new MemoryPreferences());
    ClientSetting.aiMovePauseDuration.setValue(0);
  }

  @AfterEach
  void restoreAiRandom() {
    AiRandom.setSource(null);
  }

  @Test
  void hasNoPredictedBoardInTheRoundAfter() {
    final GameData data = TestMapGameData.WW2V3_1941.getGameData();
    final GameData board = TestMapGameData.WW2V3_1941.getGameData();
    final ProPlannedMoves plannedMoves = new ProPlannedMoves();
    plannedMoves.planTurn(List.of(), 0, data, board);
    assertThat(plannedMoves.getPredictedBoard(data)).isSameAs(board);

    data.getSequence().setRoundAndStep(2, "germanPurchase", germans(data));

    assertThat(plannedMoves.getPredictedBoard(data)).isNull();
  }

  @Test
  void purchasePlansTheTurnAndMovesDisappearAsTheyAreMade() {
    final GameData data = TestMapGameData.WW2V3_1941.getGameData();
    final GamePlayer germans = germans(data);
    final IDelegateBridge bridge = newDelegateBridge(germans);
    advanceToStep(bridge, "germanPurchase");
    final PurchaseDelegate purchaseDelegate = (PurchaseDelegate) data.getDelegate("purchase");
    purchaseDelegate.setDelegateBridgeAndPlayer(bridge);
    final PlayerBridge playerBridge = mock(PlayerBridge.class);
    when(playerBridge.getGameData()).thenReturn(data);
    final ProAi ai = new ProAi("Germans", "Hard (AI)");
    ai.initialize(playerBridge, germans);
    final ProPlannedMoves plannedMoves = ai.getProData().getPlannedMoves();

    try {
      ai.purchase(false, 31, purchaseDelegate, data, germans);
      final List<PlannedMove> plan = plannedMoves.getMoves();

      assertThat(plan).as("combat moves").anyMatch(move -> !move.forecast());
      assertThat(plan).as("non-combat moves").anyMatch(PlannedMove::forecast);
      assertThat(plan)
          .flatExtracting(PlannedMove::route)
          .as("belong to the real game, not to the AI's copy")
          .allMatch(territory -> territory.getData() == data);

      final GameData predictedBoard = plannedMoves.getPredictedBoard(data);
      assertThat(predictedBoard).isNotNull().isNotSameAs(data);
      assertThat(predictedBoard.getMap().getTerritories())
          .flatExtracting(Territory::getUnits)
          .filteredOn(unit -> data.getUnits().get(unit.getId()) == null)
          .as("the new units are placed")
          .hasSameSizeAs(germans.getUnits());

      advanceToStep(bridge, "germanCombatMove");
      data.getMoveDelegate().setDelegateBridgeAndPlayer(bridge);
      data.getMoveDelegate().start();
      final List<Integer> movesLeft = new ArrayList<>();
      plannedMoves.addChangeListener(() -> movesLeft.add(plannedMoves.getMoves().size()));
      ai.move(false, data.getMoveDelegate(), data, germans);

      assertThat(movesLeft).as("one arrow less per move").contains(plan.size() - 1);
      assertThat(plannedMoves.getMoves())
          .as("only the forecast is left after the combat moves")
          .isEqualTo(plan.stream().filter(PlannedMove::forecast).toList());
    } finally {
      ai.stopGame();
    }
  }
}
