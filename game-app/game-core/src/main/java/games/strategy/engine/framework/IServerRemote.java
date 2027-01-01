package games.strategy.engine.framework;

import com.google.gson.annotations.JsonAdapter;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.IRemote;
import games.strategy.engine.message.RemoteActionCode;
import games.strategy.engine.message.SenderRule;
import games.strategy.engine.message.wire.Base64Bytes;
import games.strategy.net.Messengers;
import lombok.AllArgsConstructor;
import lombok.Getter;

interface IServerRemote extends IRemote {
  static void registerHandlers(final Messengers messengers) {
    messengers.registerMessageHandler(
        GetSavedGameRequest.TYPE,
        (final GetSavedGameRequest request, final IServerRemote server) ->
            new GetSavedGameResponse(server.getSavedGame()));
  }

  @RemoteActionCode(0)
  byte[] getSavedGame();

  /** Typed request for the current game serialized to bytes. */
  class GetSavedGameRequest implements GameMessage {
    public static final GameMessageType<GetSavedGameRequest> TYPE =
        GameMessageType.of(
            "server.getSavedGameRequest", SenderRule.ANYONE, GetSavedGameRequest.class);
  }

  /** Typed response carrying the serialized game. */
  @AllArgsConstructor
  class GetSavedGameResponse implements GameMessage {
    public static final GameMessageType<GetSavedGameResponse> TYPE =
        GameMessageType.of(
            "server.getSavedGameResponse", SenderRule.REPLY, GetSavedGameResponse.class);

    @JsonAdapter(Base64Bytes.class)
    @Getter
    private final byte[] savedGame;
  }
}
