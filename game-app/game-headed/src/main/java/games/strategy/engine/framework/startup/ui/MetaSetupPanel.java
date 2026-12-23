package games.strategy.engine.framework.startup.ui;

import games.strategy.engine.auto.update.EngineVersionCheck;
import games.strategy.engine.framework.HtmlUtils;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.map.download.DownloadMapsWindow;
import games.strategy.engine.framework.startup.ui.panels.main.HeadedServerSetupModel;
import games.strategy.triplea.UrlConstants;
import games.strategy.triplea.settings.SettingsWindow;
import java.awt.Component;
import java.awt.Frame;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JOptionPane;
import org.triplea.swing.JButtonBuilder;
import org.triplea.swing.SwingComponents;
import tools.map.making.ui.MapCreator;

/** The welcome screen: choose local or multiplayer play, or open a tool. */
public class MetaSetupPanel extends MenuPanel {
  private static final long serialVersionUID = 3926503672972937677L;

  public MetaSetupPanel(final HeadedServerSetupModel model) {
    super(buildPrimaryButtons(model), buildSecondaryButtons());
  }

  private static List<JButton> buildPrimaryButtons(final HeadedServerSetupModel model) {
    return List.of(
        new JButtonBuilder(I18n.text("startup.SetupPanelModel.btn.StartLocalGame.Lbl"))
            .toolTipText(
                HtmlUtils.getHtml(I18n.text("startup.SetupPanelModel.btn.StartLocalGame.Tltp")))
            .actionListener(model::showLocal)
            .build(),
        new JButtonBuilder(I18n.text("startup.SetupPanelModel.btn.Multiplayer.Lbl"))
            .toolTipText(
                HtmlUtils.getHtml(I18n.text("startup.SetupPanelModel.btn.Multiplayer.Tltp")))
            .actionListener(model::showMultiplayer)
            .build());
  }

  private static List<JButton> buildSecondaryButtons() {
    return List.of(
        new JButtonBuilder(I18n.text("startup.SetupPanelModel.btn.DownloadMaps.Lbl"))
            .actionListener(DownloadMapsWindow::showDownloadMapsWindow)
            .build(),
        new JButtonBuilder(I18n.text("startup.SetupPanelModel.btn.EnginePreferences.Lbl"))
            .toolTipText(I18n.text("startup.SetupPanelModel.btn.EnginePreferences.Tltp"))
            .actionListener(c -> SettingsWindow.INSTANCE.open(frameOf(c)))
            .build(),
        new JButtonBuilder(I18n.text("startup.SetupPanelModel.btn.MapCreatorTools.Lbl"))
            .actionListener(MapCreator::openMapCreatorWindow)
            .build(),
        new JButtonBuilder(I18n.text("startup.SetupPanelModel.btn.CheckForUpdates.Lbl"))
            .actionListener(c -> EngineVersionCheck.checkNow(frameOf(c)))
            .build(),
        new JButtonBuilder(I18n.text("startup.SetupPanelModel.btn.UserGuideHelp.Lbl"))
            .actionListener(
                c ->
                    SwingComponents.newOpenUrlConfirmationDialog(
                        frameOf(c), UrlConstants.USER_GUIDE))
            .build());
  }

  private static Frame frameOf(final Component component) {
    return JOptionPane.getFrameForComponent(component);
  }
}
