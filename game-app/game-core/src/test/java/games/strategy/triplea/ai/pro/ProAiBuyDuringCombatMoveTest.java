package games.strategy.triplea.ai.pro;

import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.player.PlayerBridge;
import games.strategy.triplea.Constants;
import games.strategy.triplea.ai.fast.FastAi;
import games.strategy.triplea.delegate.CombatMovePurchase;
import games.strategy.triplea.delegate.MoveDelegate;
import games.strategy.triplea.delegate.PurchaseDelegate;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.xml.TestMapGameData;
import org.junit.jupiter.api.Test;
import org.sonatype.goodies.prefs.memory.MemoryPreferences;

/**
 * With the purchase steps after combat move added, the AI buys in the normal purchase step and lets
 * the purchase step after combat move pass by.
 */
class ProAiBuyDuringCombatMoveTest {

  @Test
  void aiBuysInTheNormalPurchaseStepOnly() {
    ClientSetting.setPreferences(new MemoryPreferences());
    final GameData data = TestMapGameData.WW2V3_1941.getGameData();
    CombatMovePurchase.addCombatMovePurchaseSteps(data);
    final GamePlayer germans = data.getPlayerList().getPlayerId("Germans");
    final IDelegateBridge bridge = newDelegateBridge(germans);
    final PlayerBridge playerBridge = mock(PlayerBridge.class);
    when(playerBridge.getGameData()).thenReturn(data);
    final FastAi ai = new FastAi("Germans", "Fast AI");
    ai.initialize(playerBridge, germans);
    final int startingPus = germans.getResources().getQuantity(Constants.PUS);

    advanceToStep(bridge, "germanPurchase");
    assertThat(data.getSequence().getStep().getName()).isEqualTo("germanPurchase");
    final PurchaseDelegate purchaseDelegate = (PurchaseDelegate) data.getDelegate("purchase");
    purchaseDelegate.setDelegateBridgeAndPlayer(bridge);
    ai.purchase(false, startingPus, purchaseDelegate, data, germans);
    final int pusAfterPurchase = germans.getResources().getQuantity(Constants.PUS);
    assertThat(pusAfterPurchase).isLessThan(startingPus);

    advanceToStep(bridge, "germanCombatMove");
    final MoveDelegate moveDelegate = (MoveDelegate) data.getDelegate("move");
    moveDelegate.setDelegateBridgeAndPlayer(bridge);
    moveDelegate.start();
    ai.move(false, moveDelegate, data, germans);
    moveDelegate.end();

    advanceToStep(bridge, "germanCombatPurchase");
    ai.start("germanCombatPurchase");

    verify(playerBridge, never()).getRemoteDelegate();
    assertThat(germans.getResources().getQuantity(Constants.PUS)).isEqualTo(pusAfterPurchase);
  }

  @Test
  void aiTakingOverBuysAfterCombatMoveWhenThePersonSkippedTheNormalPurchase() {
    ClientSetting.setPreferences(new MemoryPreferences());
    final GameData data = TestMapGameData.WW2V3_1941.getGameData();
    CombatMovePurchase.addCombatMovePurchaseSteps(data);
    final GamePlayer germans = data.getPlayerList().getPlayerId("Germans");
    final IDelegateBridge bridge = newDelegateBridge(germans);
    final PurchaseDelegate purchaseDelegate = (PurchaseDelegate) data.getDelegate("purchase");
    purchaseDelegate.setDelegateBridgeAndPlayer(bridge);
    purchaseDelegate.leavePurchaseForCombatMove(germans);
    final PlayerBridge playerBridge = mock(PlayerBridge.class);
    when(playerBridge.getGameData()).thenReturn(data);
    when(playerBridge.getRemoteDelegate()).thenReturn(purchaseDelegate);
    final FastAi ai = new FastAi("Germans", "Fast AI");
    ai.initialize(playerBridge, germans);
    final int startingPus = germans.getResources().getQuantity(Constants.PUS);

    advanceToStep(bridge, "germanCombatPurchase");
    ai.start("germanCombatPurchase");

    assertThat(germans.getResources().getQuantity(Constants.PUS)).isLessThan(startingPus);
  }
}
