package games.strategy.engine.framework.startup.ui.posted.game.pbem;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.framework.startup.ui.posted.game.HelpTexts;
import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.MessagingException;
import java.io.IOException;
import org.junit.jupiter.api.Test;

class SendTestEmailActionTest {
  private static final IOException LOGIN_REJECTED =
      new IOException(new AuthenticationFailedException("535 Username and Password not accepted"));

  @Test
  void loginRejectedByGmailPointsToAppPasswords() {
    assertThat(SendTestEmailAction.failureMessage(LOGIN_REJECTED, "smtp.gmail.com"))
        .contains("535 Username and Password not accepted")
        .contains(HelpTexts.GOOGLE_APP_PASSWORD_HELP_URL);
  }

  @Test
  void loginRejectedByAnotherServerDoesNotMentionGoogle() {
    assertThat(SendTestEmailAction.failureMessage(LOGIN_REJECTED, "smtp.example.com"))
        .contains("535 Username and Password not accepted")
        .doesNotContain("Google");
  }

  @Test
  void gmailFailureThatIsNotAboutTheLoginDoesNotMentionAppPasswords() {
    final IOException timeout = new IOException(new MessagingException("connect timed out"));

    assertThat(SendTestEmailAction.failureMessage(timeout, "smtp.gmail.com"))
        .contains("connect timed out")
        .doesNotContain("app password");
  }
}
