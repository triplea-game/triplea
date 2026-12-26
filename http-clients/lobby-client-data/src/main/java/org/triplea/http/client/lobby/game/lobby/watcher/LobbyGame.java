package org.triplea.http.client.lobby.game.lobby.watcher;

import javax.annotation.Nullable;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.With;

/** Data structure representing a game in the lobby. */
@Builder(toBuilder = true)
@ToString
@EqualsAndHashCode
@NoArgsConstructor
@AllArgsConstructor
@Getter
public class LobbyGame {
  private String hostAddress;
  private Integer hostPort;
  private String hostName;
  private String mapName;
  private Integer playerCount;
  private Integer gameRound;
  private Long epochMilliTimeStarted;
  private Boolean passworded;
  private String status;
  @With private String comments;

  /**
   * Players can join only if their version of the game has the same number. Null, meaning 1, from
   * hosts and lobbies that don't know this field.
   */
  @Nullable private Integer networkVersion;

  /**
   * Set by the lobby. True if the game runs over a relay server; the host address and port are then
   * the relay's, and joining takes a pass from the lobby. Null, meaning false, from older lobbies.
   */
  @Nullable private Boolean relayed;
}
