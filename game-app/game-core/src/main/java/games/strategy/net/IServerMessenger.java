package games.strategy.net;

import static com.google.common.base.Preconditions.checkNotNull;

import java.net.InetSocketAddress;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import javax.annotation.Nullable;
import org.triplea.domain.data.UserName;

/** A server messenger. Additional methods for accepting new connections. */
public interface IServerMessenger extends IMessenger {
  void setAcceptNewConnections(boolean accept);

  void setLoginValidator(ILoginValidator loginValidator);

  ILoginValidator getLoginValidator();

  /** Remove the node from the network. */
  void removeConnection(INode node);

  /** Disconnects the player with that name, if there is one. */
  default void disconnectPlayer(final String playerName) {
    findNode(playerName).ifPresent(this::removeConnection);
  }

  private Optional<INode> findNode(final String playerName) {
    return getNodes().stream().filter(node -> node.getName().equals(playerName)).findAny();
  }

  /** Whether the given node may boot and ban players. */
  default boolean isModerator(final INode node) {
    return false;
  }

  /** The names of the players whom {@link #toggleMute} has muted. */
  default Set<String> getMutedPlayers() {
    return Set.of();
  }

  /** Whether a moderator of this game has muted the player in the game's chat. */
  default boolean isMuted(final INode node) {
    return getMutedPlayers().contains(node.getName());
  }

  /**
   * Mutes a player, or lets them talk again if they are muted.
   *
   * @return True if the player is muted now, empty if there is no such player or it is a moderator.
   */
  default Optional<Boolean> toggleMute(final String playerName) {
    return findNode(playerName)
        .filter(node -> !isModerator(node))
        .map(node -> !getMutedPlayers().remove(playerName) && getMutedPlayers().add(playerName));
  }

  /** The address that players connect to. */
  default InetSocketAddress getHostingAddress() {
    return getLocalNode().getSocketAddress();
  }

  /**
   * Whether the game runs over a relay server. Nobody connects to this computer then, and the lobby
   * keeps the game's password.
   */
  default boolean isOnRelayServer() {
    return false;
  }

  /** Get a list of nodes. */
  Set<INode> getNodes();

  default Collection<String> getPlayerNames() {
    return getNodes().stream()
        .map(INode::getPlayerUserName)
        .map(UserName::getValue)
        .collect(Collectors.toList());
  }

  /**
   * Notifies the server that the specified IP address and MAC should be banned.
   *
   * @param ip The IP address to ban.
   * @param mac The hashed MAC address to ban.
   */
  void banPlayer(String ip, String mac);

  /** Bans and disconnects the player with that name, if there is one. */
  default void banPlayer(final String playerName) {
    findNode(playerName)
        .ifPresent(
            node -> {
              banPlayer(node.getIpAddress(), getPlayerMac(node.getPlayerUserName()));
              removeConnection(node);
            });
  }

  /**
   * Returns the hashed MAC address for the user with the specified name or {@code null} if unknown.
   */
  @Nullable
  String getPlayerMac(UserName name);

  boolean isPlayerBanned(String ip, String mac);

  /**
   * Returns the real username for the specified (possibly unique) username.
   *
   * <p>Node usernames may contain a " (n)" suffix when the same user is logged in multiple times.
   * This method removes such a suffix yielding the original (real) username.
   */
  static String getRealName(final String name) {
    checkNotNull(name);

    final int spaceIndex = name.indexOf(' ');
    return (spaceIndex != -1) ? name.substring(0, spaceIndex) : name;
  }
}
