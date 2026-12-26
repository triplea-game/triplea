package org.triplea.http.client.lobby.report;

import javax.annotation.Nullable;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;

/** A report that no moderator has closed yet. */
@Builder
@Getter
@EqualsAndHashCode
@ToString
public class PlayerReport {
  private final long id;
  private final long epochMilliDate;
  private final String reporterName;
  private final String reportedName;

  /** From the last login under the reported name, null if there was none lately. */
  @Nullable private final String reportedSystemId;

  @Nullable private final String reportedIp;
  private final String reason;
  private final String chat;
}
