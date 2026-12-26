package org.triplea.http.client.lobby.report;

import feign.RequestLine;
import java.net.URI;
import org.triplea.http.client.HttpClient;
import org.triplea.http.client.ServerPaths;
import org.triplea.http.client.lobby.AuthenticationHeaders;

/** Needs no login to the lobby, so that players can report somebody from a game. */
public interface PlayerReportClient {
  static PlayerReportClient newClient(final URI lobbyUri) {
    return HttpClient.newClient(
        PlayerReportClient.class, lobbyUri, AuthenticationHeaders.systemIdHeaders());
  }

  /** Refused with status 429 if there were too many reports from the same IP. */
  @RequestLine("POST " + ServerPaths.REPORT_PLAYER_PATH)
  void reportPlayer(ReportPlayerRequest reportPlayerRequest);
}
