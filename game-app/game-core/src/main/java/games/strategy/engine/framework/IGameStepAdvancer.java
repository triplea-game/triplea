package games.strategy.engine.framework;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.IRemote;
import games.strategy.engine.message.RemoteActionCode;
import games.strategy.engine.message.SenderRule;
import games.strategy.engine.message.wire.EntityRef;
import games.strategy.net.Messengers;
import lombok.AllArgsConstructor;

interface IGameStepAdvancer extends IRemote {
  static void registerHandlers(final Messengers messengers, final GameData gameData) {
    messengers.registerAction(
        StartPlayerStepRequest.TYPE,
        (final StartPlayerStepRequest request, final IGameStepAdvancer advancer) ->
            advancer.startPlayerStep(request.stepName, request.player.resolvePlayer(gameData)));
  }

  /**
   * A server calls this methods on client game when a player starts a certain step. The method
   * should not return until the player has finished the step.
   */
  @RemoteActionCode(0)
  void startPlayerStep(String stepName, GamePlayer player);

  /**
   * Typed request advancing the client to a step for a player. The player rides as an {@link
   * EntityRef} resolved against the receiver's game data. Blocks until the step is finished.
   */
  @AllArgsConstructor
  class StartPlayerStepRequest implements GameMessage {
    public static final GameMessageType<StartPlayerStepRequest> TYPE =
        GameMessageType.of(
            "stepAdvancer.startPlayerStepRequest", SenderRule.ENGINE, StartPlayerStepRequest.class);

    private final String stepName;
    private final EntityRef player;
  }
}
