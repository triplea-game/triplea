package games.strategy.engine.framework.startup.login;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ClientLoginTest {
  private final ClientLoginUi ui = mock(ClientLoginUi.class);
  private final ClientLogin login = new ClientLogin(ui);

  @Test
  void tellsTheHostItsVersion() {
    final Map<String, String> response = login.getProperties(Map.of("Network Version", "1"));

    assertThat(response).isEqualTo(Map.of("Network Version", "1"));
    assertThat(login.getHostNetworkVersion()).isEqualTo(1);
  }

  @Test
  void hostFromBeforeVersionsWereSentHasTheFirstVersion() {
    login.getProperties(Map.of("Password Required", "false"));

    assertThat(login.getHostNetworkVersion()).isEqualTo(1);
  }

  @ParameterizedTest
  @ValueSource(ints = {0, 2})
  void doesNotAskForThePasswordOfAGameThatItCannotJoin(final int hostVersion) {
    login.getProperties(
        Map.of("Network Version", String.valueOf(hostVersion), "Password Required", "true"));

    assertThat(login.getHostNetworkVersion()).isEqualTo(hostVersion);
    verify(ui, never()).promptForPassword();
  }
}
