package org.triplea.http.client.latest.version;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LatestVersionClientTest {
  private final List<String> requests = new ArrayList<>();
  private HttpServer server;
  private URI serverUri;

  @BeforeEach
  void startServer() throws IOException {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext(
        "/",
        exchange -> {
          requests.add(exchange.getRequestURI().toString());
          final byte[] body =
              "{\"recommendedUpdateAction\": \"NO_UPDATE\"}".getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(200, body.length);
          exchange.getResponseBody().write(body);
          exchange.close();
        });
    server.start();
    serverUri = URI.create("http://localhost:" + server.getAddress().getPort());
  }

  @AfterEach
  void stopServer() {
    server.stop(0);
  }

  @Test
  void asksForTheVersionThatEveryPlayerShouldHave() {
    final var response = LatestVersionClient.fetchLatestVersion(serverUri, "2026-12.16.16032");

    assertThat(requests).containsExactly("/support/latest-version?clientVersion=2026-12.16.16032");
    assertThat(response.orElseThrow().getRecommendedUpdateAction()).isEqualTo("NO_UPDATE");
  }

  @Test
  void asksForAnyNewerBuild() {
    LatestVersionClient.fetchLatestBuild(serverUri, "2026-12.16.16032");

    assertThat(requests)
        .containsExactly("/support/latest-version?clientVersion=2026-12.16.16032&everyBuild=true");
  }

  @Test
  void updateDescriptorIsOnTheSameServer() {
    assertThat(LatestVersionClient.getUpdateDescriptorUrl(serverUri))
        .isEqualTo(serverUri + "/support/latest-version/updates.xml");
  }
}
