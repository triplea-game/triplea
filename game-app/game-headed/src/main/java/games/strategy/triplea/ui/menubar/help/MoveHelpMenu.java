package games.strategy.triplea.ui.menubar.help;

import games.strategy.engine.framework.I18n;
import javax.swing.Action;
import javax.swing.JEditorPane;
import javax.swing.JOptionPane;
import javax.swing.JScrollPane;
import lombok.experimental.UtilityClass;
import org.triplea.swing.SwingAction;

@UtilityClass
class MoveHelpMenu {

  Action buildMenu() {
    return SwingAction.of(
        I18n.text("game.MoveHelpMenu.movementSelection"),
        e -> {
          // html formatted string
          final JEditorPane editorPane = new JEditorPane();
          editorPane.setEditable(false);
          editorPane.setContentType("text/html");
          // Render CSS lengths per W3C spec instead of Swing's legacy ~1.33x inflation. Issue
          // #6157.
          editorPane.putClientProperty(JEditorPane.W3C_LENGTH_UNITS, Boolean.TRUE);
          final String hints =
              I18n.text("game.MoveHelpMenu.selectingHtml")
                  + I18n.text("game.MoveHelpMenu.deselectingHtml")
                  + I18n.text("game.MoveHelpMenu.movingHtml")
                  + I18n.text("game.MoveHelpMenu.movingMapHtml")
                  + I18n.text("game.MoveHelpMenu.zoomHtml")
                  + I18n.text("game.MoveHelpMenu.tipsHtml")
                  + I18n.text("game.MoveHelpMenu.battleOddsCardsHtml");
          editorPane.setText(hints);
          final JScrollPane scroll = new JScrollPane(editorPane);
          JOptionPane.showMessageDialog(
              null, scroll, I18n.text("game.MoveHelpMenu.dialogTitle"), JOptionPane.PLAIN_MESSAGE);
        });
  }
}
