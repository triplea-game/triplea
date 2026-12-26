package org.triplea.http.client;

import lombok.experimental.UtilityClass;

@UtilityClass
public class HttpHeaders {
  public static final String VERSION_HEADER = "Triplea-Version";
  public static final String SYSTEM_ID_HEADER = "System-Id";

  /** Proves to the lobby that a relay server is one of ours. */
  public static final String RELAY_SECRET_HEADER = "Relay-Secret";
}
