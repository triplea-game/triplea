package games.strategy.triplea.ai.pro;

import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.player.PlayerBridge;
import games.strategy.triplea.Constants;
import games.strategy.triplea.ai.AiRandom;
import games.strategy.triplea.ai.fast.FastAi;
import games.strategy.triplea.attachments.PoliticalActionAttachment;
import games.strategy.triplea.delegate.PoliticsDelegate;
import games.strategy.triplea.delegate.PurchaseDelegate;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.Collection;
import java.util.Random;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The AI plans its politics while it purchases, on a copy of the game, and carries the plan out in
 * the politics step. As late as in round 30 it always declares war.
 */
class AbstractProAiPoliticsTest extends AbstractClientSettingTestCase {
  private final GameData gameData = TestMapGameData.GLOBAL1940.getGameData();
  private final GamePlayer japanese = gameData.getPlayerList().getPlayerId("Japanese");
  private final Collection<PoliticalActionAttachment> actions =
      PoliticalActionAttachment.getPoliticalActionAttachments(japanese);

  private final IDelegateBridge bridge = newDelegateBridge(japanese);
  private final FastAi ai = new FastAi("Japanese", "Fast AI");

  @BeforeEach
  void initializeAi() {
    final Random random = new Random(42);
    AiRandom.setSource(() -> random);
    gameData.getSequence().setRoundOffset(29);
    final PlayerBridge playerBridge = mock(PlayerBridge.class);
    when(playerBridge.getGameData()).thenReturn(gameData);
    ai.initialize(playerBridge, japanese);
  }

  @AfterEach
  void restoreDefaults() {
    AiRandom.setSource(null);
  }

  @Test
  void plannedActionIsAttemptedInThePoliticsStepOnly() {
    purchase();

    assertThat(actions).isNotEmpty().allMatch(PoliticalActionAttachment::hasAttemptsLeft);

    doPolitics();

    assertThat(actions).anyMatch(action -> !action.hasAttemptsLeft());
  }

  /** The game skips the politics step of a player without a valid action. */
  @Test
  void planOfSkippedPoliticsStepDoesNotReplaceTheNextPlan() {
    actions.forEach(action -> action.useAttempt(bridge));
    purchase();

    actions.forEach(action -> action.resetAttempts(bridge));
    purchase();
    doPolitics();

    assertThat(actions).anyMatch(action -> !action.hasAttemptsLeft());
  }

  private void purchase() {
    advanceToStep(bridge, "japanesePurchase");
    final var purchaseDelegate = (PurchaseDelegate) gameData.getDelegate("purchase");
    purchaseDelegate.setDelegateBridgeAndPlayer(bridge);
    final int pus = japanese.getResources().getQuantity(Constants.PUS);
    ai.purchase(false, pus, purchaseDelegate, gameData, japanese);
  }

  private void doPolitics() {
    advanceToStep(bridge, "japanesePolitics");
    final var politicsDelegate = (PoliticsDelegate) gameData.getDelegate("politics");
    politicsDelegate.setDelegateBridgeAndPlayer(bridge);
    ai.politicalActions();
  }
}
