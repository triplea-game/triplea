package games.strategy.engine.framework.startup.login;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.framework.startup.login.ClientLoginValidator.ErrorMessages;
import games.strategy.net.IServerMessenger;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.Map;
import org.jetbrains.annotations.NonNls;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

final class ClientLoginValidatorTest {
  @NonNls private static final String PASSWORD = "password";
  @NonNls private static final String OTHER_PASSWORD = "otherPassword";

  @ExtendWith(MockitoExtension.class)
  @Nested
  final class AuthenticateTest {
    @Test
    void shouldReturnNoErrorWhenHmacSha512AuthenticationSucceeded() throws Exception {
      final Map<String, String> challenge = HmacSha512Authenticator.newChallenge();
      final Map<String, String> response = HmacSha512Authenticator.newResponse(PASSWORD, challenge);

      final String errorMessage = ClientLoginValidator.authenticate(challenge, response, PASSWORD);

      assertThat(errorMessage).isEqualTo(ErrorMessages.NO_ERROR);
    }

    @Test
    void shouldReturnErrorWhenHmacSha512AuthenticationFailed() throws Exception {
      final Map<String, String> challenge = HmacSha512Authenticator.newChallenge();
      final Map<String, String> response =
          HmacSha512Authenticator.newResponse(OTHER_PASSWORD, challenge);

      final String errorMessage = ClientLoginValidator.authenticate(challenge, response, PASSWORD);

      assertThat(errorMessage).isEqualTo(ErrorMessages.INVALID_PASSWORD);
    }
  }

  @ExtendWith(MockitoExtension.class)
  @Nested
  final class NetworkVersionTest {
    @Mock private IServerMessenger serverMessenger;

    @Test
    void acceptsClientThatAnswersWithTheSameVersion() {
      assertThat(connect(Map.of("Network Version", "1"))).isEqualTo(ErrorMessages.NO_ERROR);
    }

    @Test
    void acceptsClientFromBeforeVersionsWereSent() {
      assertThat(connect(Map.of())).isEqualTo(ErrorMessages.NO_ERROR);
    }

    @Test
    void tellsAnOlderClientToUpdate() {
      assertThat(connect(Map.of("Network Version", "0")))
          .isEqualTo(ErrorMessages.CLIENT_IS_OUTDATED);
    }

    @Test
    void tellsANewerClientThatTheHostIsOutdated() {
      assertThat(connect(Map.of("Network Version", "2")))
          .isEqualTo(ClientLoginValidator.HOST_IS_OUTDATED);
    }

    private String connect(final Map<String, String> clientProperties) {
      final var validator = new ClientLoginValidator(serverMessenger, null);
      return validator.verifyConnection(
          validator.getChallengeProperties("player"),
          clientProperties,
          "player",
          "mac",
          new InetSocketAddress(InetAddress.getLoopbackAddress(), 1234));
    }
  }
}
