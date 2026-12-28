package games.strategy.engine.lobby.client.ui;

import games.strategy.engine.framework.I18n;
import java.awt.Window;
import javax.swing.BorderFactory;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import org.triplea.swing.JButtonBuilder;
import org.triplea.swing.JDialogBuilder;
import org.triplea.swing.JLabelBuilder;
import org.triplea.swing.jpanel.JPanelBuilder;

/**
 * A non-blocking dialog shown while the lobby connection is being re-established. It displays the
 * current reconnect attempt number and offers a "Disconnect &amp; Exit" button that aborts the
 * reconnect and shuts down the lobby frame.
 */
class ReconnectOverlay {

  private final JDialog dialog;
  private final JLabel messageLabel;

  ReconnectOverlay(final Window owner, final Runnable onDisconnect) {
    messageLabel =
        new JLabelBuilder().border(BorderFactory.createEmptyBorder(16, 24, 8, 24)).build();

    final var buttonPanel =
        new JPanelBuilder()
            .flowLayout()
            .add(
                new JButtonBuilder(I18n.text("lobby.ReconnectOverlay.disconnectAndExit"))
                    .actionListener(onDisconnect)
                    .build())
            .build();

    final var content =
        new JPanelBuilder().borderLayout().addCenter(messageLabel).addSouth(buttonPanel).build();

    dialog =
        new JDialogBuilder()
            .parent(owner)
            .title(I18n.text("lobby.ReconnectOverlay.title"))
            .alwaysOnTop()
            .add(content)
            .build();
    dialog.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
    // Switch focus to the overaly, so that a user does not activate the 'disconnect' button
    // by pressing space (which is easy when chatting).
    SwingUtilities.invokeLater(() -> dialog.getRootPane().requestFocusInWindow());
  }

  /** Shows (or updates) the overlay for the given 1-based reconnect attempt number. */
  void show(final int attempt) {
    SwingUtilities.invokeLater(
        () -> {
          messageLabel.setText(I18n.text("lobby.ReconnectOverlay.message", attempt));
          dialog.pack();
          if (!dialog.isVisible()) {
            dialog.setVisible(true);
          }
        });
  }

  /** Dismisses the overlay after a successful reconnect. */
  void dismiss() {
    SwingUtilities.invokeLater(dialog::dispose);
  }
}
