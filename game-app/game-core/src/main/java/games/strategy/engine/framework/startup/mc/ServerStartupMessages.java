package games.strategy.engine.framework.startup.mc;

import games.strategy.engine.framework.message.PlayerListing;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.wire.BooleanResponse;
import games.strategy.engine.message.wire.VoidAck;
import games.strategy.net.INode;
import games.strategy.net.Messengers;
import java.util.List;
import lombok.AllArgsConstructor;

/** Sends the calls of a client to the host as messages, while a game is set up. */
@AllArgsConstructor
class ServerStartupMessages implements IServerStartupRemote {
  private final Messengers messengers;

  private <R extends GameMessage> R ask(
      final GameMessage request, final GameMessageType<R> replyType) {
    return messengers.invokeRemoteMessage(ServerModel.SERVER_REMOTE_NAME, request, replyType);
  }

  @Override
  public PlayerListing getPlayerListing() {
    return ask(new GetPlayerListingRequest(), GetPlayerListingResponse.TYPE).getPlayerListing();
  }

  @Override
  public void takePlayer(final INode who, final String playerName) {
    ask(new TakePlayerRequest(playerName), VoidAck.TYPE);
  }

  @Override
  public void releasePlayer(final INode who, final String playerName) {
    ask(new ReleasePlayerRequest(playerName), VoidAck.TYPE);
  }

  @Override
  public void disablePlayer(final String playerName) {
    ask(new DisablePlayerRequest(playerName), VoidAck.TYPE);
  }

  @Override
  public void enablePlayer(final String playerName) {
    ask(new EnablePlayerRequest(playerName), VoidAck.TYPE);
  }

  @Override
  public boolean isGameStarted(final INode newNode) {
    return ask(new IsGameStartedRequest(), BooleanResponse.TYPE).isValue();
  }

  @Override
  public boolean getIsServerHeadless() {
    return ask(new GetServerHeadlessRequest(), BooleanResponse.TYPE).isValue();
  }

  @Override
  public List<String> getAvailableGames() {
    return ask(new GetAvailableGamesRequest(), GetAvailableGamesResponse.TYPE).getAvailableGames();
  }

  @Override
  public void changeServerGameTo(final String gameName) {
    ask(new ChangeServerGameToRequest(gameName), VoidAck.TYPE);
  }

  @Override
  public void changeToGameSave(final byte[] bytes, final String fileName) {
    ask(new ChangeToGameSaveRequest(bytes, fileName), VoidAck.TYPE);
  }

  @Override
  public byte[] getGameOptions() {
    return ask(new GetGameOptionsRequest(), GetGameOptionsResponse.TYPE).getGameOptions();
  }

  @Override
  public void changeToGameOptions(final byte[] bytes) {
    ask(new ChangeToGameOptionsRequest(bytes), VoidAck.TYPE);
  }
}
