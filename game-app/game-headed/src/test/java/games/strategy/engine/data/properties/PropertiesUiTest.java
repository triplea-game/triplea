package games.strategy.engine.data.properties;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import java.awt.Component;
import java.awt.FontMetrics;
import java.util.Arrays;
import java.util.List;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.Scrollable;
import org.junit.jupiter.api.Test;

final class PropertiesUiTest {
  private static final String LONG_NAME =
      "Low Luck for Technology Rolls and Rocket Attacks on Factories";

  private static PropertiesUi singleColumnOf(final IEditableProperty<?>... properties) {
    final GameData gameData = new GameData();
    for (final IEditableProperty<?> property : properties) {
      gameData.getProperties().addEditableProperty(property);
    }
    return PropertiesUi.singleColumn(gameData.getProperties(), true);
  }

  private static void layOutAt(final PropertiesUi ui, final int width) {
    ui.setSize(width, ui.getPreferredSize().height);
    ui.doLayout();
  }

  private static List<JLabel> labelsOf(final PropertiesUi ui) {
    return Arrays.stream(ui.getComponents())
        .filter(JLabel.class::isInstance)
        .map(JLabel.class::cast)
        .toList();
  }

  @Test
  void singleColumnAtMinimumWidthWrapsLongLabelsAndKeepsEditorsInside() {
    final PropertiesUi ui =
        singleColumnOf(
            new NumberProperty(LONG_NAME, "", 10, 0, 5), new NumberProperty("Bid", "", 1000, 0, 0));
    final int minimumWidth = ui.getMinimumSize().width;

    layOutAt(ui, minimumWidth);

    assertThat(minimumWidth).isLessThan(ui.getPreferredSize().width);
    assertThat(labelsOf(ui).get(0).getText()).startsWith("<html>").contains("<br>");
    assertThat(labelsOf(ui).get(1).getText()).isEqualTo("Bid");
    for (final Component component : ui.getComponents()) {
      assertThat(component.getX() + component.getWidth())
          .as(component.getClass().getSimpleName())
          .isLessThanOrEqualTo(minimumWidth);
    }
  }

  @Test
  void singleColumnAtPreferredWidthDoesNotWrap() {
    final PropertiesUi ui = singleColumnOf(new NumberProperty(LONG_NAME, "", 10, 0, 5));

    layOutAt(ui, ui.getPreferredSize().width);

    assertThat(labelsOf(ui).get(0).getText()).isEqualTo(LONG_NAME);
  }

  @Test
  void singleColumnWrappedLabelNamesItsEditorInPlainText() {
    final PropertiesUi ui = singleColumnOf(new NumberProperty(LONG_NAME, "", 10, 0, 5));

    layOutAt(ui, ui.getMinimumSize().width);

    final JLabel label = labelsOf(ui).get(0);
    assertThat(label.getText()).startsWith("<html>");
    assertThat(label.getAccessibleContext().getAccessibleName()).isEqualTo(LONG_NAME);
    assertThat(label.getLabelFor()).isInstanceOf(Component.class).isNotInstanceOf(JLabel.class);
  }

  @Test
  void singleColumnCheckBoxCarriesItsOwnName() {
    final PropertiesUi ui = singleColumnOf(new BooleanProperty(LONG_NAME, "", true));

    layOutAt(ui, ui.getMinimumSize().width);

    assertThat(labelsOf(ui)).isEmpty();
    assertThat(ui.getComponents()).singleElement().isInstanceOf(JCheckBox.class);
    final JCheckBox checkBox = (JCheckBox) ui.getComponent(0);
    assertThat(checkBox.getText()).startsWith("<html>");
    assertThat(checkBox.getAccessibleContext().getAccessibleName()).isEqualTo(LONG_NAME);
  }

  @Test
  void singleColumnTakesTheScrollPaneWidth() {
    final PropertiesUi ui = singleColumnOf(new NumberProperty(LONG_NAME, "", 10, 0, 5));

    assertThat(ui).isInstanceOf(Scrollable.class);
    assertThat(((Scrollable) ui).getScrollableTracksViewportWidth()).isTrue();
  }

  @Test
  void wrappedLinesBreakAtSpacesAndKeepLongWordsWhole() {
    final JLabel label = new JLabel();
    final FontMetrics metrics = label.getFontMetrics(label.getFont());

    final List<String> lines =
        SingleColumnLayout.lines("Low Luck for Unbreakablewordhere", metrics, 1);

    assertThat(lines).containsExactly("Low", "Luck", "for", "Unbreakablewordhere");
  }
}
