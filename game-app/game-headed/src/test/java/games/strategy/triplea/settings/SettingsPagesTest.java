package games.strategy.triplea.settings;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.event.ActionEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import javax.swing.JList;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

final class SettingsPagesTest extends AbstractClientSettingTestCase {
  @ParameterizedTest
  @EnumSource(SettingsSection.class)
  void everySectionHasSettings(final SettingsSection section) {
    assertThat(ClientSettingSwingUiBinding.values())
        .extracting(ClientSettingSwingUiBinding::getSection)
        .contains(section);
  }

  @Test
  void sectionsOfAPageHaveHeadingsIfThereIsMoreThanOne() {
    Arrays.stream(SettingsSection.values())
        .collect(Collectors.groupingBy(SettingsSection::getPage))
        .forEach(
            (page, sections) ->
                assertThat(sections)
                    .as("sections of %s", page)
                    .allMatch(section -> section.getHeading().isBlank() == (sections.size() == 1)));
  }

  @Test
  void eachSettingHasOnlyOneRow() throws Exception {
    final List<GameSetting<?>> settings = new ArrayList<>();
    SwingUtilities.invokeAndWait(
        () -> {
          for (final ClientSettingSwingUiBinding row : ClientSettingSwingUiBinding.values()) {
            settings.addAll(row.newSelectionComponent().getSettings());
          }
        });

    assertThat(settings).doesNotHaveDuplicates();
  }

  @Test
  void arrowKeysSkipTheHeadingsOfTheSideList() throws Exception {
    final List<SettingsPage> shown = new ArrayList<>();
    SwingUtilities.invokeAndWait(
        () -> {
          final SettingsSidebar sidebar = new SettingsSidebar(shown::add);
          final JList<?> list = (JList<?>) sidebar.getComponent().getComponent(0);

          sidebar.select(SettingsPage.TURN_REPORTS);
          press(list, "selectNextRow");
          press(list, "selectPreviousRow");
          press(list, "selectFirstRow");
          press(list, "selectPreviousRow");
        });

    assertThat(shown)
        .containsExactly(
            SettingsPage.TURN_REPORTS,
            SettingsPage.APPEARANCE,
            SettingsPage.TURN_REPORTS,
            SettingsPage.MAP);
  }

  @Test
  void aPageStaysSelectedWhenItIsDeselected() throws Exception {
    final List<SettingsPage> shown = new ArrayList<>();
    SwingUtilities.invokeAndWait(
        () -> {
          final SettingsSidebar sidebar = new SettingsSidebar(shown::add);
          final JList<?> list = (JList<?>) sidebar.getComponent().getComponent(0);
          sidebar.select(SettingsPage.BATTLES);

          // what Ctrl+click on the selected page does
          list.removeSelectionInterval(list.getSelectedIndex(), list.getSelectedIndex());
          press(list, "clearSelection");

          assertThat(sidebar.getSelected()).isEqualTo(SettingsPage.BATTLES);
        });

    assertThat(shown).containsExactly(SettingsPage.BATTLES);
  }

  private static void press(final JList<?> list, final String action) {
    list.getActionMap()
        .get(action)
        .actionPerformed(new ActionEvent(list, ActionEvent.ACTION_PERFORMED, action));
  }
}
