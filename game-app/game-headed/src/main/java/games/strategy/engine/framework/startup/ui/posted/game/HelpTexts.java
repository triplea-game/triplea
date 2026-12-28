package games.strategy.engine.framework.startup.ui.posted.game;

import games.strategy.engine.framework.I18n;
import lombok.experimental.UtilityClass;

/** Help texts of the PBF and PBEM screens. */
@UtilityClass
public class HelpTexts {
  public static final String GOOGLE_APP_PASSWORD_HELP_URL =
      "https://support.google.com/accounts/answer/185833";

  public static String tripleaForum() {
    return I18n.text("setup.HelpTexts.tripleaForum");
  }

  public static String axisAndAlliesForum() {
    return I18n.text("setup.HelpTexts.axisAndAlliesForum");
  }

  public static String emailDisabled() {
    return I18n.text("setup.HelpTexts.emailDisabled");
  }

  public static String genericSmtp() {
    return I18n.text("setup.HelpTexts.genericSmtp");
  }

  public static String gmailHelpText() {
    return I18n.text(
        "setup.HelpTexts.emailProvider",
        "Gmail",
        I18n.text("setup.HelpTexts.emailProvider.gmailService"),
        I18n.text("setup.HelpTexts.emailProvider.gmailPassword", GOOGLE_APP_PASSWORD_HELP_URL));
  }

  public static String hotmailHelpText() {
    return I18n.text(
        "setup.HelpTexts.emailProvider",
        "Hotmail",
        I18n.text("setup.HelpTexts.emailProvider.hotmailService"),
        I18n.text("setup.HelpTexts.emailProvider.hotmailPassword"));
  }

  public static String rememberPlayByForumPassword() {
    return I18n.text("setup.HelpTexts.rememberPlayByForumPassword");
  }

  public static String rememberPlayByEmailPassword() {
    return I18n.text("setup.HelpTexts.rememberPlayByEmailPassword");
  }
}
