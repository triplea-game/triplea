package games.strategy.engine.framework.startup.mc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import games.strategy.engine.framework.UpdateNeededHandler;
import games.strategy.engine.framework.startup.launcher.LaunchAction;
import games.strategy.engine.framework.startup.ui.PlayerTypes;
import games.strategy.engine.framework.startup.ui.panels.main.game.selector.GameSelectorModel;
import games.strategy.net.ILoginValidator;
import games.strategy.net.TestServerMessenger;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ClientModelNetworkVersionTest extends AbstractClientSettingTestCase {
  private final ClientModelUi ui = mock(ClientModelUi.class);
  private final List<String> updateNeeded = new ArrayList<>();
  private final ClientModel clientModel =
      new ClientModel(
          new GameSelectorModel(),
          ui,
          mock(LaunchAction.class),
          () -> {},
          () -> {},
          mock(PlayerTypes.Type.class));

  @BeforeEach
  void collectExplanations() {
    UpdateNeededHandler.setHandler(updateNeeded::add);
  }

  @AfterEach
  void stopCollecting() {
    UpdateNeededHandler.setHandler(explanation -> {});
  }

  @Test
  void offersAnUpdateWhenTheHostIsNewer() {
    clientModel.showOtherNetworkVersion(2);

    assertThat(updateNeeded).singleElement().asString().contains("newer version");
    verifyNoInteractions(ui);
  }

  @Test
  void saysThatTheHostHasToUpdateWhenItIsOlder() {
    clientModel.showOtherNetworkVersion(0);

    assertThat(updateNeeded).isEmpty();
    verify(ui).showLoginFailed(contains("host has an older version"));
  }

  /** Hosts from before network versions were checked accept every client. */
  @Test
  void leavesAnOlderHostThatLetsEveryoneIn() throws Exception {
    final var host = new TestServerMessenger();
    try {
      final ILoginValidator validator = mock(ILoginValidator.class);
      when(validator.getChallengeProperties(any())).thenReturn(Map.of("Network Version", "0"));
      // null lets the client in
      when(validator.verifyConnection(any(), any(), any(), any(), any())).thenReturn(null);
      host.setLoginValidator(validator);
      host.setAcceptNewConnections(true);
      when(ui.promptForClientProps(any()))
          .thenReturn(
              Optional.of(
                  ClientModel.ClientProps.builder()
                      .host("localhost")
                      .port(host.getLocalNode().getPort())
                      .name("client")
                      .build()));

      assertThat(clientModel.createClientMessenger()).isFalse();

      verify(ui).showLoginFailed(contains("host has an older version"));
      await().untilAsserted(() -> assertThat(host.getNodes()).containsExactly(host.getLocalNode()));
    } finally {
      host.shutDown();
    }
  }
}
