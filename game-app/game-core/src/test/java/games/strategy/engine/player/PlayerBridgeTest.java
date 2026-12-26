package games.strategy.engine.player;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.GameOverException;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GameStep;
import games.strategy.engine.delegate.IDelegate;
import games.strategy.engine.framework.IGame;
import games.strategy.engine.framework.ServerGame;
import games.strategy.engine.message.ConnectionLostException;
import games.strategy.engine.message.IRemote;
import games.strategy.engine.message.RemoteName;
import games.strategy.net.LocalNoOpMessenger;
import games.strategy.net.Messengers;
import games.strategy.triplea.delegate.EndTurnDelegate;
import games.strategy.triplea.delegate.PurchaseDelegate;
import games.strategy.triplea.delegate.TestDelegate;
import games.strategy.triplea.delegate.remote.DelegateMessages;
import games.strategy.triplea.delegate.remote.IAbstractForumPosterDelegate;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * Pins {@link PlayerBridge}'s live game-sequence reads: {@code getStepName} must report the
 * sequence's current step at call time, and {@code getRemoteDelegate} must resolve whichever step's
 * delegate the sequence has already advanced to, both without polling.
 */
class PlayerBridgeTest {
  private final GameData gameData = new GameData();

  private GameStep newStep(final String name) {
    final IDelegate delegate = new TestDelegate();
    delegate.initialize(name + "Delegate", name + "DelegateDisplay");
    return newStepUsing(name, delegate);
  }

  private GameStep newStepUsing(final String name, final IDelegate delegate) {
    return new GameStep(name, name + "Display", null, delegate, gameData, new Properties());
  }

  private PlayerBridge newBridgeReadingLiveData() {
    final IGame game = mock(IGame.class);
    when(game.getData()).thenReturn(gameData);
    return new PlayerBridge(game);
  }

  @Test
  void getStepNameTracksTheSequenceStepLiveRatherThanCaching() {
    final PlayerBridge bridge = newBridgeReadingLiveData();
    gameData.getSequence().addStep(newStep("stepA"));
    gameData.getSequence().addStep(newStep("stepB"));

    assertThat(bridge.getStepName()).isEqualTo("stepA");

    gameData.getSequence().next();

    assertThat(bridge.getStepName())
        .as("advancing the sequence must change what getStepName reports")
        .isEqualTo("stepB");
  }

  @Test
  void getRemoteDelegateResolvesWhicheverStepTheSequenceHasAlreadyAdvancedToBeforeTheCall() {
    // ServerGame/ClientGame advance the live sequence before calling Player.start(stepName), so a
    // read taken right after an advance must already resolve the new step's delegate.
    final IDelegate delegateA = new TestDelegate();
    delegateA.initialize("delegateA", "delegateADisplay");
    final IDelegate delegateB = new TestDelegate();
    delegateB.initialize("delegateB", "delegateBDisplay");
    gameData.addDelegate(delegateA);
    gameData.addDelegate(delegateB);
    gameData.getSequence().addStep(newStepUsing("stepA", delegateA));
    gameData.getSequence().addStep(newStepUsing("stepB", delegateB));

    final IGame game = mock(IGame.class);
    when(game.getData()).thenReturn(gameData);
    final Messengers messengers = mock(Messengers.class);
    when(game.getMessengers()).thenReturn(messengers);
    when(messengers.getRemote(any(RemoteName.class))).thenReturn(mock(IRemote.class));
    final PlayerBridge bridge = new PlayerBridge(game);
    final ArgumentCaptor<RemoteName> requestedRemote = ArgumentCaptor.forClass(RemoteName.class);

    bridge.getRemoteDelegate();
    gameData.getSequence().next();
    bridge.getRemoteDelegate();

    verify(messengers, times(2)).getRemote(requestedRemote.capture());
    assertThat(requestedRemote.getAllValues())
        .as("getRemoteDelegate must resolve the step the sequence has advanced to, in order")
        .extracting(RemoteName::getName)
        .containsExactly(
            ServerGame.getRemoteName(delegateA).getName(),
            ServerGame.getRemoteName(delegateB).getName());
  }

  @Test
  void getRemoteDelegateThrowsGameOverWhenGameIsOver() {
    final IGame game = mock(IGame.class);
    when(game.isGameOver()).thenReturn(true);
    final PlayerBridge bridge = new PlayerBridge(game);

    assertThrows(GameOverException.class, bridge::getRemoteDelegate);
  }

  /** A player can end the turn while another thread is still posting its summary. */
  @Test
  void remoteDelegateIsTheOneItWasMadeForAfterTheStepHasEnded() {
    final EndTurnDelegate endTurn = new EndTurnDelegate();
    endTurn.initialize("endTurn", "End Turn");
    final PurchaseDelegate purchase = new PurchaseDelegate();
    purchase.initialize("purchase", "Purchase");
    gameData.addDelegate(endTurn);
    gameData.addDelegate(purchase);
    gameData.getSequence().addStep(newStepUsing("germanEndTurn", endTurn));
    gameData.getSequence().addStep(newStepUsing("russianPurchase", purchase));
    final Messengers messengers = new Messengers(new LocalNoOpMessenger());
    DelegateMessages.registerHandlers(messengers, gameData);
    messengers.registerRemote(endTurn, ServerGame.getRemoteName(endTurn));
    messengers.registerRemote(purchase, ServerGame.getRemoteName(purchase));
    final IGame game = mock(IGame.class);
    when(game.getData()).thenReturn(gameData);
    when(game.getMessengers()).thenReturn(messengers);
    final var forumPoster =
        (IAbstractForumPosterDelegate) new PlayerBridge(game).getRemoteDelegate();

    gameData.getSequence().next();
    forumPoster.setHasPostedTurnSummary(true);

    assertThat(endTurn.getHasPostedTurnSummary()).isTrue();
    assertThat(purchase.getHasPostedTurnSummary()).isFalse();
  }

  @Test
  void gameOverAfterALostConnectionNamesTheLostConnection() {
    final EndTurnDelegate endTurn = new EndTurnDelegate();
    endTurn.initialize("endTurn", "End Turn");
    gameData.addDelegate(endTurn);
    gameData.getSequence().addStep(newStepUsing("germanEndTurn", endTurn));
    final Messengers messengers = mock(Messengers.class);
    when(messengers.invokeRemoteMessage(any(), any(), any()))
        .thenThrow(
            new RuntimeException(
                "Exception on remote", new ConnectionLostException("Connection to Bot42 lost")));
    final IGame game = mock(IGame.class);
    when(game.getData()).thenReturn(gameData);
    when(game.getMessengers()).thenReturn(messengers);
    final var forumPoster =
        (IAbstractForumPosterDelegate) new PlayerBridge(game).getRemoteDelegate();

    assertThatThrownBy(forumPoster::getHasPostedTurnSummary)
        .isInstanceOf(GameOverException.class)
        .hasRootCauseMessage("Connection to Bot42 lost");
  }
}
