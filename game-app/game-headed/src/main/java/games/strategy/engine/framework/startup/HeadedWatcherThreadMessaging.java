package games.strategy.engine.framework.startup;

import games.strategy.engine.framework.I18n;
import games.strategy.triplea.UrlConstants;
import java.awt.Component;
import java.awt.Frame;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import lombok.AllArgsConstructor;
import org.triplea.awt.OpenFileUtility;
import org.triplea.util.ExitStatus;

/** Shows UI notifications to the user. */
@AllArgsConstructor
public class HeadedWatcherThreadMessaging implements WatcherThreadMessaging {
  private final Component parent;

  @Override
  public void handleCurrentGameHostNotReachable() {
    SwingUtilities.invokeLater(
        () -> {
          final Frame parentComponent = JOptionPane.getFrameForComponent(parent);
          if (JOptionPane.showConfirmDialog(
                  parentComponent,
                  I18n.text("setup.WatcherThreadMessaging.notReachable")
                      + "\n"
                      + I18n.text("setup.WatcherThreadMessaging.viewUserGuide"),
                  I18n.text("setup.WatcherThreadMessaging.viewUserGuide.title"),
                  JOptionPane.YES_NO_OPTION)
              == JOptionPane.YES_OPTION) {
            OpenFileUtility.openUrl(parentComponent, UrlConstants.USER_GUIDE);
          }
          ExitStatus.FAILURE.exit();
        });
  }
}
