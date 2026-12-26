package games.strategy.net.websocket.transport;

import games.strategy.net.ILoginValidator;
import games.strategy.net.INode;
import games.strategy.net.IObjectStreamFactory;
import games.strategy.net.IServerMessenger;
import games.strategy.net.IpFinder;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.Set;
import javax.annotation.Nullable;
import lombok.Getter;
import lombok.Setter;
import org.triplea.domain.data.UserName;

/**
 * The game host's messenger. It dials out to the relay like any client. It is the game's host
 * because it is the first to join or, on a relay server, because its pass from the lobby says so.
 *
 * <p>The relay admits everyone who is not banned and has a pass if one is needed: the login
 * validator (and so the game password) and the accept-new-connections flag are not enforced.
 */
public class WebsocketServerMessenger extends RelayMessenger implements IServerMessenger {

  @Getter(onMethod_ = {@Override})
  @Setter(onMethod_ = {@Override})
  @Nullable
  private volatile ILoginValidator loginValidator;

  /** The relay's address; the local node's own address is synthetic. */
  @Getter(onMethod_ = {@Override})
  private final InetSocketAddress hostingAddress;

  public WebsocketServerMessenger(
      final URI relayUri,
      final String gameId,
      final String playerName,
      final IObjectStreamFactory objectStreamFactory)
      throws IOException {
    super(relayUri, gameId, playerName, objectStreamFactory);
    hostingAddress = new InetSocketAddress(IpFinder.findInetAddress(), relayUri.getPort());
  }

  /** Hosts a game on a relay server, with a host's pass from the lobby. */
  public WebsocketServerMessenger(
      final URI relayUri,
      final RelayCredentials credentials,
      final IObjectStreamFactory objectStreamFactory)
      throws IOException {
    super(relayUri, credentials, objectStreamFactory);
    // Synthetic too, because nobody connects to this computer.
    hostingAddress = getLocalNode().getSocketAddress();
  }

  @Override
  public boolean isServer() {
    return true;
  }

  @Override
  public boolean isModerator(final INode node) {
    return node.equals(getLocalNode());
  }

  @Override
  public Set<INode> getNodes() {
    return currentNodes();
  }

  @Override
  public void removeConnection(final INode node) {
    if (node.equals(getLocalNode())) {
      throw new IllegalArgumentException("Can't remove yourself!");
    }
    sendBoot(node, false);
  }

  /** The given IP is a node's synthetic address; the relay bans the real one behind it. */
  @Override
  public void banPlayer(final String ip, final String mac) {
    getNodes().stream()
        .filter(node -> node.getIpAddress().equals(ip))
        .findAny()
        .ifPresent(node -> sendBoot(node, true));
  }

  /** The relay turns banned players away itself, so none can reach the host. */
  @Override
  public boolean isPlayerBanned(final String ip, final String mac) {
    return false;
  }

  @Override
  public void setAcceptNewConnections(final boolean accept) {}

  @Override
  @Nullable
  public String getPlayerMac(final UserName name) {
    return null;
  }
}
