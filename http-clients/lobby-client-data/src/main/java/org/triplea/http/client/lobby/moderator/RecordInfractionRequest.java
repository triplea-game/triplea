package org.triplea.http.client.lobby.moderator;

import javax.annotation.Nullable;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.ToString;

@Builder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode
@ToString
@Getter
public class RecordInfractionRequest {
  public static final int MAX_REASON_LENGTH = 200;

  /** Identifies a player who is in the lobby. */
  @Nullable private String playerChatId;

  /** Name, system id and IP identify a player who may have left, if there is no chat id. */
  @Nullable private String username;

  @Nullable private String systemId;
  @Nullable private String ip;

  /** One of the levels that the server offers in {@link PlayerSummary#getPenalties()}. */
  private String level;

  /** Shown to the player. */
  private String reason;

  /**
   * Number of earlier infractions the moderator was shown. The server refuses the request if there
   * are more or fewer by now, so that two moderators can't punish a player twice for one thing.
   */
  private int knownInfractionCount;
}
