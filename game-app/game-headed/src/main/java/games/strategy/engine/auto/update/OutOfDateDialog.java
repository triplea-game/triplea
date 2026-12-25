package games.strategy.engine.auto.update;

import java.awt.Component;
import javax.swing.JOptionPane;
import lombok.experimental.UtilityClass;
import org.triplea.awt.OpenFileUtility;
import org.triplea.http.client.latest.version.LatestVersionResponse;
import org.triplea.swing.JEditorPaneWithClickableLinks;

@UtilityClass
class OutOfDateDialog {
  static void showOutOfDateComponent(
      final Component parentComponent, final LatestVersionResponse serverResponse) {
    final int selectedOption =
        JOptionPane.showOptionDialog(
            parentComponent,
            new JEditorPaneWithClickableLinks(serverResponse.getUpgradeMessageHtml()),
            "Update TripleA",
            JOptionPane.DEFAULT_OPTION,
            JOptionPane.PLAIN_MESSAGE,
            null,
            new Object[] {"Open Download Page"},
            null);

    if (selectedOption == 0) {
      OpenFileUtility.openUrl(parentComponent, serverResponse.getDownloadPageUrl());
    }
  }
}
