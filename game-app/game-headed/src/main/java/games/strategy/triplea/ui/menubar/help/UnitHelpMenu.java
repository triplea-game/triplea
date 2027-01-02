package games.strategy.triplea.ui.menubar.help;

import games.strategy.engine.data.GameData;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.ui.background.BackgroundTaskRunner;
import games.strategy.triplea.ui.UiContext;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import javax.swing.Action;
import javax.swing.BorderFactory;
import javax.swing.JEditorPane;
import javax.swing.JScrollPane;
import lombok.experimental.UtilityClass;
import org.triplea.swing.SwingAction;

@UtilityClass
class UnitHelpMenu {
  Action buildMenu(final GameData gameData, final UiContext uiContext) {
    return SwingAction.of(
        title(),
        event -> {
          try {
            BackgroundTaskRunner.runInBackgroundAndReturn(
                UnitHelpMenu::showDialog,
                I18n.text("game.UnitHelpMenu.calculating"),
                () -> UnitStatsTable.getUnitStatsTable(gameData, uiContext));
          } catch (InterruptedException e) {
            // Nothing to do.
          }
        });
  }

  private static void showDialog(String text) {
    final JEditorPane editorPane =
        new JEditorPane() {
          private static final long serialVersionUID = 2706953187442018367L;

          @Override
          protected void paintComponent(final Graphics g) {
            ((Graphics2D) g)
                .setRenderingHint(
                    RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            super.paintComponent(g);
          }
        };
    editorPane.setContentType("text/html");
    editorPane.setEditable(false);
    // Render CSS lengths per W3C spec instead of Swing's legacy ~1.33x inflation. Issue #6157.
    editorPane.putClientProperty(JEditorPane.W3C_LENGTH_UNITS, Boolean.TRUE);
    final JScrollPane scroll = new JScrollPane(editorPane);
    scroll.setBorder(BorderFactory.createEmptyBorder());
    editorPane.setText(text);
    editorPane.setCaretPosition(0);
    InformationDialog.createDialog(scroll, title()).setVisible(true);
  }

  private static String title() {
    return I18n.text("game.UnitHelpMenu.unitHelp");
  }
}
