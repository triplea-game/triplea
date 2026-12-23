package games.strategy.triplea.ui.menubar.help;

import games.strategy.engine.data.GameData;
import games.strategy.engine.framework.I18n;
import games.strategy.triplea.UrlConstants;
import games.strategy.triplea.ui.UiContext;
import java.awt.Component;
import javax.swing.JMenu;
import lombok.experimental.UtilityClass;
import org.triplea.swing.JMenuBuilder;
import org.triplea.swing.JMenuItemBuilder;
import org.triplea.swing.SwingComponents;
import org.triplea.swing.key.binding.KeyCode;

@UtilityClass
public final class HelpMenu {

  public static JMenu buildMenu(
      final Component parentComponent, final UiContext uiContext, final GameData gameData) {
    final String gameNotes = gameData.loadGameNotes(uiContext.getMapLocation());
    return new JMenuBuilder(I18n.text("game.HelpMenu.help"), KeyCode.H)
        .addMenuItem(new JMenuItemBuilder(MoveHelpMenu.buildMenu(), KeyCode.M))
        .addMenuItem(new JMenuItemBuilder(UnitHelpMenu.buildMenu(gameData, uiContext), KeyCode.U))
        .addMenuItemIf(
            !gameNotes.isBlank(),
            () ->
                new JMenuItemBuilder(
                        GameNotesMenu.buildMenu(gameNotes, uiContext.getMapLocation()), KeyCode.N)
                    .build())
        .addSeparator()
        .addMenuItem(
            new JMenuItemBuilder(I18n.text("game.HelpMenu.license"), KeyCode.I)
                .actionListener(
                    () ->
                        SwingComponents.newOpenUrlConfirmationDialog(
                            parentComponent, UrlConstants.LICENSE_NOTICE)))
        .addMenuItem(
            new JMenuItemBuilder(I18n.text("game.HelpMenu.sendBugReport"), KeyCode.B)
                .actionListener(
                    () ->
                        SwingComponents.newOpenUrlConfirmationDialog(
                            parentComponent, UrlConstants.GITHUB_ISSUES)))
        .addSeparator()
        .addMenuItem(
            new JMenuItemBuilder(I18n.text("game.HelpMenu.userGuide"), KeyCode.H)
                .actionListener(
                    () ->
                        SwingComponents.newOpenUrlConfirmationDialog(
                            parentComponent, UrlConstants.USER_GUIDE)))
        .addMenuItem(
            new JMenuItemBuilder(I18n.text("game.HelpMenu.forum"), KeyCode.W)
                .actionListener(
                    () ->
                        SwingComponents.newOpenUrlConfirmationDialog(
                            parentComponent, UrlConstants.TRIPLEA_FORUM)))
        .addMenuItem(
            new JMenuItemBuilder(I18n.text("game.HelpMenu.donate"), KeyCode.O)
                .actionListener(
                    () ->
                        SwingComponents.newOpenUrlConfirmationDialog(
                            parentComponent, UrlConstants.PAYPAL_DONATE)))
        .build();
  }
}
