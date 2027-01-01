package org.triplea.http.client;

import lombok.experimental.UtilityClass;

/** Class to hold constants that need to be shared between multiple different http-clients. */
@UtilityClass
public class HttpClientConstants {
  /**
   * Client version controls which server we will be connecting to. This is used in NGINX routing to
   * send requests to the correct server.
   */
  public static final String CLIENT_VERSION = "2.7";

  /**
   * Arbitrary length to prevent titles from being too large and cluttering up the issue display.
   */
  public static final int TITLE_MAX_LENGTH = 125;

  /** Max length for github issue body text. */
  public static final int REPORT_BODY_MAX_LENGTH = 65_536;
}
