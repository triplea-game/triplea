package org.triplea.http.client.lobby.moderator.toolbox.banned.user;

import javax.annotation.Nullable;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;
import org.triplea.http.client.lobby.moderator.InfractionLevel;

/** JSON data object to pass user ban information from the server to the front-end. */
@Builder
@Getter
@EqualsAndHashCode
@AllArgsConstructor
@ToString
public class UserBanData {
  private final String banId;
  private final String username;
  private final Long banDate;
  private final String ip;
  private final String hashedMac;
  private final Long banExpiry;

  /** The infraction the ban is for, null if a moderator chose the duration by hand. */
  @Nullable private final InfractionLevel level;

  @Nullable private final String reason;
  @Nullable private final String moderatorName;

  /** Set while the ban waits for a second moderator: when it will expire if one confirms it. */
  @Nullable private final Long banExpiryIfConfirmed;
}
