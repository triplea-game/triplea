package org.triplea.awt;

import java.awt.Component;
import java.awt.Desktop;
import java.io.IOException;
import java.net.URI;
import javax.swing.JOptionPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import lombok.extern.slf4j.Slf4j;

/** A wrapper class for opening Files & URLs using the Desktop API. */
@Slf4j
public final class OpenFileUtility {
  private OpenFileUtility() {}

  /**
   * Opens the specified web page in the user's default browser.
   *
   * @param url A URL of a web page (ex: "http://www.google.com/").
   * @param action What to do if no browser can be opened.
   */
  public static void openUrl(final String url, final Runnable action) {
    if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
      try {
        Desktop.getDesktop().browse(URI.create(url));
      } catch (final IOException e) {
        log.info("Could not open URL {}", url, e);
        action.run();
      }
    } else {
      action.run();
    }
  }

  /**
   * Opens the specified web page in the user's default browser.
   *
   * @param url A URL of a web page (ex: "http://www.google.com/")
   */
  public static void openUrl(final Component parentComponent, final String url) {
    openUrl(url, () -> showUrl(parentComponent, url));
  }

  /** Shows the URL in a text field, so that the user can copy it. */
  private static void showUrl(final Component parentComponent, final String url) {
    SwingUtilities.invokeLater(
        () -> {
          final JTextField urlField = new JTextField(url);
          urlField.setEditable(false);
          JOptionPane.showMessageDialog(
              parentComponent,
              new Object[] {
                "No web browser could be opened. To visit the page, copy this address:", urlField
              },
              "Could not open web browser",
              JOptionPane.INFORMATION_MESSAGE);
        });
  }
}
