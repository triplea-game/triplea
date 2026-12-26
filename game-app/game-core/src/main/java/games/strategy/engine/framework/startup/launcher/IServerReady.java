package games.strategy.engine.framework.startup.launcher;

import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.IRemote;
import games.strategy.engine.message.RemoteActionCode;
import games.strategy.engine.message.SenderRule;
import games.strategy.net.Messengers;

/**
 * Allows for the server to wait for all clients to finish initialization before starting the game.
 */
public interface IServerReady extends IRemote {
  static void registerHandlers(final Messengers messengers) {
    messengers.registerAction(
        ClientReadyRequest.TYPE,
        (final ClientReadyRequest request, final IServerReady server) -> server.clientReady());
  }

  @RemoteActionCode(0)
  void clientReady();

  /** Typed request signalling that the client has finished initialization. */
  class ClientReadyRequest implements GameMessage {
    public static final GameMessageType<ClientReadyRequest> TYPE =
        GameMessageType.of(
            "serverReady.clientReadyRequest", SenderRule.ANYONE, ClientReadyRequest.class);
  }
}
