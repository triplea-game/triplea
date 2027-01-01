package games.strategy.engine.framework.startup.mc;

import com.google.gson.annotations.JsonAdapter;
import games.strategy.engine.framework.message.PlayerListing;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.IRemote;
import games.strategy.engine.message.MessageContext;
import games.strategy.engine.message.RemoteActionCode;
import games.strategy.engine.message.SenderRule;
import games.strategy.engine.message.wire.Base64Bytes;
import games.strategy.engine.message.wire.BooleanResponse;
import games.strategy.net.INode;
import games.strategy.net.Messengers;
import java.util.List;
import javax.annotation.Nullable;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * Allows client nodes to access various information from the server node during network game setup.
 */
public interface IServerStartupRemote extends IRemote {
  static void registerHandlers(final Messengers messengers) {
    messengers.registerMessageHandler(
        GetPlayerListingRequest.TYPE,
        (final GetPlayerListingRequest request, final IServerStartupRemote server) ->
            new GetPlayerListingResponse(server.getPlayerListing()));
    messengers.registerAction(
        TakePlayerRequest.TYPE,
        (final TakePlayerRequest request, final IServerStartupRemote server) ->
            server.takePlayer(MessageContext.getSender(), request.getPlayerName()));
    messengers.registerAction(
        ReleasePlayerRequest.TYPE,
        (final ReleasePlayerRequest request, final IServerStartupRemote server) ->
            server.releasePlayer(MessageContext.getSender(), request.getPlayerName()));
    messengers.registerAction(
        DisablePlayerRequest.TYPE,
        (final DisablePlayerRequest request, final IServerStartupRemote server) ->
            server.disablePlayer(request.getPlayerName()));
    messengers.registerAction(
        EnablePlayerRequest.TYPE,
        (final EnablePlayerRequest request, final IServerStartupRemote server) ->
            server.enablePlayer(request.getPlayerName()));
    messengers.registerMessageHandler(
        IsGameStartedRequest.TYPE,
        (final IsGameStartedRequest request, final IServerStartupRemote server) ->
            new BooleanResponse(server.isGameStarted(MessageContext.getSender())));
    messengers.registerMessageHandler(
        GetServerHeadlessRequest.TYPE,
        (final GetServerHeadlessRequest request, final IServerStartupRemote server) ->
            new BooleanResponse(server.getIsServerHeadless()));
    messengers.registerMessageHandler(
        GetAvailableGamesRequest.TYPE,
        (final GetAvailableGamesRequest request, final IServerStartupRemote server) ->
            new GetAvailableGamesResponse(server.getAvailableGames()));
    messengers.registerAction(
        ChangeServerGameToRequest.TYPE,
        (final ChangeServerGameToRequest request, final IServerStartupRemote server) ->
            server.changeServerGameTo(request.getGameName()));
    if (messengers.sendsJson()) {
      // The others hold Java objects, and are for bots, which host over sockets only
      return;
    }
    messengers.registerAction(
        ChangeToGameSaveRequest.TYPE,
        (final ChangeToGameSaveRequest request, final IServerStartupRemote server) ->
            server.changeToGameSave(request.getBytes(), request.getFileName()));
    messengers.registerMessageHandler(
        GetGameOptionsRequest.TYPE,
        (final GetGameOptionsRequest request, final IServerStartupRemote server) ->
            new GetGameOptionsResponse(server.getGameOptions()));
    messengers.registerAction(
        ChangeToGameOptionsRequest.TYPE,
        (final ChangeToGameOptionsRequest request, final IServerStartupRemote server) ->
            server.changeToGameOptions(request.getBytes()));
  }

  /** Returns a listing of the players in the game. */
  @RemoteActionCode(9)
  PlayerListing getPlayerListing();

  /** Typed request asking for the current player listing. */
  class GetPlayerListingRequest implements GameMessage {
    public static final GameMessageType<GetPlayerListingRequest> TYPE =
        GameMessageType.of(
            "gameSetup.getPlayerListingRequest", SenderRule.ANYONE, GetPlayerListingRequest.class);
  }

  /** Typed reply carrying the current player listing. */
  @AllArgsConstructor
  class GetPlayerListingResponse implements GameMessage {
    public static final GameMessageType<GetPlayerListingResponse> TYPE =
        GameMessageType.of(
            "gameSetup.getPlayerListingResponse", SenderRule.REPLY, GetPlayerListingResponse.class);

    @Getter @Nullable private final PlayerListing playerListing;
  }

  /** The host goes by the connection of the player who asks. 'who' is there for older versions. */
  @RemoteActionCode(13)
  void takePlayer(INode who, String playerName);

  /** Typed request to assign a player to the node that sends it. */
  @AllArgsConstructor
  class TakePlayerRequest implements GameMessage {
    public static final GameMessageType<TakePlayerRequest> TYPE =
        GameMessageType.of(
            "gameSetup.takePlayerRequest", SenderRule.ANYONE, TakePlayerRequest.class);

    @Getter private final String playerName;
  }

  /** As with {@link #takePlayer}, 'who' is there for older versions. */
  @RemoteActionCode(12)
  void releasePlayer(INode who, String playerName);

  /** Typed request to release a player held by the node that sends it. */
  @AllArgsConstructor
  class ReleasePlayerRequest implements GameMessage {
    public static final GameMessageType<ReleasePlayerRequest> TYPE =
        GameMessageType.of(
            "gameSetup.releasePlayerRequest", SenderRule.ANYONE, ReleasePlayerRequest.class);

    @Getter private final String playerName;
  }

  @RemoteActionCode(4)
  void disablePlayer(String playerName);

  /** Typed request to disable a player. */
  @AllArgsConstructor
  class DisablePlayerRequest implements GameMessage {
    public static final GameMessageType<DisablePlayerRequest> TYPE =
        GameMessageType.of(
            "gameSetup.disablePlayerRequest", SenderRule.MODERATOR, DisablePlayerRequest.class);

    @Getter private final String playerName;
  }

  @RemoteActionCode(5)
  void enablePlayer(String playerName);

  /** Typed request to enable a player. */
  @AllArgsConstructor
  class EnablePlayerRequest implements GameMessage {
    public static final GameMessageType<EnablePlayerRequest> TYPE =
        GameMessageType.of(
            "gameSetup.enablePlayerRequest", SenderRule.MODERATOR, EnablePlayerRequest.class);

    @Getter private final String playerName;
  }

  /**
   * Has the game already started? If true, the server will call our ObserverWaitingToJoin to start
   * the game. Note, the return value may come back after our ObserverWaitingToJoin has been created
   */
  @RemoteActionCode(11)
  boolean isGameStarted(INode newNode);

  /**
   * Typed request asking whether the game has already started. If it has, the node that sends this
   * joins as an observer.
   */
  class IsGameStartedRequest implements GameMessage {
    public static final GameMessageType<IsGameStartedRequest> TYPE =
        GameMessageType.of(
            "gameSetup.isGameStartedRequest", SenderRule.ANYONE, IsGameStartedRequest.class);
  }

  @RemoteActionCode(8)
  boolean getIsServerHeadless();

  /** Typed request asking whether the server node is a headless (bot) host. */
  class GetServerHeadlessRequest implements GameMessage {
    public static final GameMessageType<GetServerHeadlessRequest> TYPE =
        GameMessageType.of(
            "gameSetup.getServerHeadlessRequest",
            SenderRule.ANYONE,
            GetServerHeadlessRequest.class);
  }

  @RemoteActionCode(6)
  List<String> getAvailableGames();

  /** Typed request asking for the games available on the server. */
  class GetAvailableGamesRequest implements GameMessage {
    public static final GameMessageType<GetAvailableGamesRequest> TYPE =
        GameMessageType.of(
            "gameSetup.getAvailableGamesRequest",
            SenderRule.ANYONE,
            GetAvailableGamesRequest.class);
  }

  /** Typed reply listing the games available on the server. */
  @AllArgsConstructor
  class GetAvailableGamesResponse implements GameMessage {
    public static final GameMessageType<GetAvailableGamesResponse> TYPE =
        GameMessageType.of(
            "gameSetup.getAvailableGamesResponse",
            SenderRule.REPLY,
            GetAvailableGamesResponse.class);

    @Getter private final List<String> availableGames;
  }

  @RemoteActionCode(0)
  void changeServerGameTo(String gameName);

  /** Typed request to change the server's selected game. */
  @AllArgsConstructor
  class ChangeServerGameToRequest implements GameMessage {
    public static final GameMessageType<ChangeServerGameToRequest> TYPE =
        GameMessageType.of(
            "gameSetup.changeServerGameToRequest",
            SenderRule.MODERATOR,
            ChangeServerGameToRequest.class);

    @Getter private final String gameName;
  }

  @RemoteActionCode(2)
  void changeToGameSave(byte[] bytes, String fileName);

  /** Typed request to load a save game across the network. */
  @AllArgsConstructor
  class ChangeToGameSaveRequest implements GameMessage {
    public static final GameMessageType<ChangeToGameSaveRequest> TYPE =
        GameMessageType.of(
            "gameSetup.changeToGameSaveRequest",
            SenderRule.MODERATOR,
            ChangeToGameSaveRequest.class);

    @JsonAdapter(Base64Bytes.class)
    @Getter
    private final byte[] bytes;

    @Getter private final String fileName;
  }

  @RemoteActionCode(7)
  byte[] getGameOptions();

  /** Typed request asking for the current game options bytes. */
  class GetGameOptionsRequest implements GameMessage {
    public static final GameMessageType<GetGameOptionsRequest> TYPE =
        GameMessageType.of(
            "gameSetup.getGameOptionsRequest", SenderRule.ANYONE, GetGameOptionsRequest.class);
  }

  /** Typed reply carrying the current game options bytes. */
  @AllArgsConstructor
  class GetGameOptionsResponse implements GameMessage {
    public static final GameMessageType<GetGameOptionsResponse> TYPE =
        GameMessageType.of(
            "gameSetup.getGameOptionsResponse", SenderRule.REPLY, GetGameOptionsResponse.class);

    @JsonAdapter(Base64Bytes.class)
    @Getter
    private final byte[] gameOptions;
  }

  @RemoteActionCode(1)
  void changeToGameOptions(byte[] bytes);

  /** Typed request to apply new game options across the network. */
  @AllArgsConstructor
  class ChangeToGameOptionsRequest implements GameMessage {
    public static final GameMessageType<ChangeToGameOptionsRequest> TYPE =
        GameMessageType.of(
            "gameSetup.changeToGameOptionsRequest",
            SenderRule.MODERATOR,
            ChangeToGameOptionsRequest.class);

    @JsonAdapter(Base64Bytes.class)
    @Getter
    private final byte[] bytes;
  }

  interface ServerModelView {
    PlayerListing getPlayerListing();

    void takePlayer(final String playerName);

    void releasePlayer(final String playerName);

    void disablePlayer(final String playerName);

    void enablePlayer(final String playerName);

    boolean isGameStarted(final INode newNode);

    byte[] getGameOptions();
  }
}
