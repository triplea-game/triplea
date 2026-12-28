package org.triplea.http.client.lobby.report;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.ToString;

/** Tells the moderators about the behavior of a player, in the lobby or in a game. */
@Builder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode
@ToString
@Getter
public class ReportPlayerRequest {
  public static final int MAX_REASON_LENGTH = 200;
  public static final int MAX_CHAT_LENGTH = 6000;

  private String reporterName;
  private String reportedName;
  private String reason;

  /** The last lines of chat the reporter saw. Nobody has checked them, they could be made up. */
  private String chat;
}
