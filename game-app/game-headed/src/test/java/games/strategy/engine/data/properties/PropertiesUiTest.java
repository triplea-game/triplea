package games.strategy.engine.data.properties;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Component;
import java.awt.Container;
import java.util.List;
import java.util.stream.Stream;
import javax.swing.JLabel;
import org.junit.jupiter.api.Test;

class PropertiesUiTest {
  @Test
  void aNoteIsShownWithTheProperty() {
    final PropertiesUi ui =
        new PropertiesUi(
            List.of(
                new BooleanProperty("With", "Why", true, "Recommended", false),
                new BooleanProperty("Without", null, true)),
            true);

    assertThat(labels(ui).map(JLabel::getText).filter(text -> !text.isEmpty()))
        .containsExactlyInAnyOrder("With", "Recommended", "Without");
    assertThat(labels(ui).filter(label -> "Why".equals(label.getToolTipText())))
        .extracting(JLabel::getText)
        .containsExactlyInAnyOrder("With", "Recommended");
  }

  private static Stream<JLabel> labels(final Container container) {
    return Stream.of(container.getComponents())
        .flatMap(
            (Component component) ->
                component instanceof JLabel label
                    ? Stream.of(label)
                    : component instanceof Container inner ? labels(inner) : Stream.empty());
  }
}
