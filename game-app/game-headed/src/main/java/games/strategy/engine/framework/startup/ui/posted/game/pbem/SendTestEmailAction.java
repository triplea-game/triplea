package games.strategy.engine.framework.startup.ui.posted.game.pbem;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.ClientFileSystemHelper;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.startup.ui.posted.game.HelpTexts;
import games.strategy.engine.posted.game.pbem.IEmailSender;
import games.strategy.triplea.settings.ClientSetting;
import jakarta.mail.AuthenticationFailedException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import lombok.extern.slf4j.Slf4j;
import org.triplea.java.StringUtils;
import org.triplea.java.ThreadRunner;
import org.triplea.swing.ProgressWindow;

@Slf4j
public class SendTestEmailAction {

  /** Tests the email sender. This must be called from the swing event thread */
  void send(final String to) {
    SwingUtilities.invokeLater(() -> sendWithProgressWindow(to));
  }

  private void sendWithProgressWindow(final String to) {
    final ProgressWindow progressWindow =
        new ProgressWindow(
            JOptionPane.getFrameForComponent(null), I18n.text("setup.SendTestEmailAction.sending"));
    progressWindow.setVisible(true);
    ThreadRunner.runInNewThread(
        () -> {
          // initialize variables to error state, override if successful
          String message = I18n.text("setup.SendTestEmailAction.unknownError");
          int messageType = JOptionPane.ERROR_MESSAGE;
          try {
            final Path dummy =
                ClientFileSystemHelper.getUserRootFolder().resolve("test-attachment.txt");
            dummy.toFile().deleteOnExit();
            Files.writeString(dummy, "This file would normally be a save game");
            final String html =
                "<html><body><h1>Success</h1><p>This was a test email "
                    + "sent by TripleA<p></body></html>";

            IEmailSender.newInstance("", to).sendEmail("TripleA Test", html, dummy, "dummy.txt");
            // email was sent, or an exception would have been thrown
            message = I18n.text("setup.SendTestEmailAction.sent");
            messageType = JOptionPane.INFORMATION_MESSAGE;
          } catch (final IOException ioe) {
            message = failureMessage(ioe, ClientSetting.emailServerHost.getValue().orElse(""));
            // Wrong credentials are the user's to fix; a warning or error would open the bug report
            // dialog.
            log.info("Unable to send email, check SMTP server credentials", ioe);
          } finally {
            // now that we have a result, marshall it back unto the swing thread
            final String finalMessage = message;
            final int finalMessageType = messageType;
            SwingUtilities.invokeLater(
                () ->
                    JOptionPane.showMessageDialog(
                        null,
                        finalMessage,
                        I18n.text("setup.SendTestEmailAction.title"),
                        finalMessageType));
            progressWindow.setVisible(false);
          }
        });
  }

  @VisibleForTesting
  static String failureMessage(final IOException exception, final String smtpServer) {
    final String error = StringUtils.truncate(exception.getMessage(), 200);
    final boolean gmailRejectedLogin =
        exception.getCause() instanceof AuthenticationFailedException
            && smtpServer.equals(EmailProviderPreset.GMAIL.getServer());
    return gmailRejectedLogin
        ? I18n.text(
            "setup.SendTestEmailAction.failed.gmail", error, HelpTexts.GOOGLE_APP_PASSWORD_HELP_URL)
        : I18n.text("setup.SendTestEmailAction.failed", error);
  }
}
