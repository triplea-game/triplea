package games.strategy.engine.framework.startup.ui;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.properties.NumberProperty;
import games.strategy.engine.framework.startup.ui.panels.main.game.selector.GameSelectorModel;
import games.strategy.triplea.settings.ClientSetting;
import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JButton;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.sonatype.goodies.prefs.memory.MemoryPreferences;
import org.triplea.swing.IntTextField;

class SetupPanelTest {
  private final GameSelectorModel gameSelectorModel = new GameSelectorModel();

  @BeforeEach
  void initializeClientSettingPreferences() {
    ClientSetting.setPreferences(new MemoryPreferences());
  }

  @AfterEach
  void uninitializeClientSettingPreferences() {
    ClientSetting.resetPreferences();
  }

  @Test
  void collapsedToggleCountsPlayersWhoseIncomeDiffers() {
    final GameData data = new GameData();
    addPlayer(data, "Germans", 150, 0);
    addPlayer(data, "Russians", 100, 0);
    addPlayer(data, "Japanese", 100, 10);
    addPlayer(data, "Americans", 100, 0);
    gameSelectorModel.setGameData(data);
    final LocalSetupPanel panel = new LocalSetupPanel(gameSelectorModel);
    collapse(panel);

    assertThat(incomeAdjustmentsToggle(panel).getText()).endsWith("Income adjustments (2 differ)");
    assertThat(incomeAdjustmentsToggle(panel).getAccessibleContext().getAccessibleName())
        .isEqualTo("Income adjustments (2 differ), collapsed");
  }

  @Test
  void expandedToggleShowsNoCount() {
    final GameData data = new GameData();
    addPlayer(data, "Germans", 150, 0);
    gameSelectorModel.setGameData(data);
    final LocalSetupPanel panel = new LocalSetupPanel(gameSelectorModel);
    collapse(panel);

    incomeAdjustmentsToggle(panel).doClick();

    assertThat(incomeAdjustmentsToggle(panel).getText()).endsWith(" Income adjustments");
    assertThat(incomeAdjustmentsToggle(panel).getAccessibleContext().getAccessibleName())
        .isEqualTo("Income adjustments, expanded");
  }

  @Test
  void expandedColumnsStayShownWhenThePlayerTableIsRebuilt() throws Exception {
    final GameData data = new GameData();
    addPlayer(data, "Germans", 100, 0);
    gameSelectorModel.setGameData(data);
    final LocalSetupPanel panel = new LocalSetupPanel(gameSelectorModel);
    collapse(panel);
    incomeAdjustmentsToggle(panel).doClick();

    SwingUtilities.invokeAndWait(() -> gameSelectorModel.setGameData(data));

    assertThat(incomeEditors(panel)).isNotEmpty().allMatch(Component::isVisible);
  }

  private static void addPlayer(
      final GameData data, final String name, final int incomePercentage, final int puBonus) {
    data.getPlayerList().addPlayerId(new GamePlayer(name, data));
    data.getProperties()
        .addPlayerProperty(
            new NumberProperty(name + " Income Percentage", null, 999, 0, incomePercentage));
    data.getProperties()
        .addPlayerProperty(new NumberProperty(name + " PU Income Bonus", null, 999, 0, puBonus));
  }

  /** The shown state lasts for the whole run, so a test that needs it collapsed must say so. */
  private static void collapse(final Container panel) {
    if (incomeEditors(panel).get(0).isVisible()) {
      incomeAdjustmentsToggle(panel).doClick();
    }
  }

  private static JButton incomeAdjustmentsToggle(final Container panel) {
    return descendants(panel).stream()
        .filter(JButton.class::isInstance)
        .map(JButton.class::cast)
        .filter(button -> button.getText().contains("Income adjustments"))
        .findFirst()
        .orElseThrow();
  }

  private static List<Component> incomeEditors(final Container panel) {
    return descendants(panel).stream().filter(IntTextField.class::isInstance).toList();
  }

  private static List<Component> descendants(final Container container) {
    final List<Component> descendants = new ArrayList<>();
    for (final Component child : container.getComponents()) {
      descendants.add(child);
      if (child instanceof Container childContainer) {
        descendants.addAll(descendants(childContainer));
      }
    }
    return descendants;
  }
}
