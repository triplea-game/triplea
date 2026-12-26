package org.triplea.http.client.lobby.moderator;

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

  private String playerChatId;
  private InfractionLevel level;

  /** Shown to the player. */
  private String reason;

  /**
   * Number of earlier infractions the moderator was shown. The server refuses the request if there
   * are more or fewer by now, so that two moderators can't punish a player twice for one thing.
   */
  private int knownInfractionCount;
}
