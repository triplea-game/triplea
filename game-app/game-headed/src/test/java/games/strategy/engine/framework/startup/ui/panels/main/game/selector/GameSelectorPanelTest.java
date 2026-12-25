package games.strategy.engine.framework.startup.ui.panels.main.game.selector;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import java.awt.Component;
import java.awt.Container;
import java.util.List;
import java.util.stream.Stream;
import javax.swing.JButton;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class GameSelectorPanelTest extends AbstractClientSettingTestCase {
  private final GameSelectorModel model = new GameSelectorModel();

  /** Without the host's map the launch fails, so a player who joined must be able to get it. */
  @Test
  void playerWhoJoinedAHostCanOnlyDownloadMaps() throws Exception {
    model.setCanSelect(false);

    assertThat(shownButtons()).containsExactly("Download Maps");
  }

  @Test
  void playerWhoPicksTheGameCanAlsoSelectOne() throws Exception {
    model.setCanSelect(true);

    assertThat(shownButtons()).containsExactly("Select Game", "Saved Game", "Download Maps");
  }

  private List<String> shownButtons() throws Exception {
    final GameSelectorPanel panel = new GameSelectorPanel(model);
    // the panel updates its buttons on the event dispatch thread
    SwingUtilities.invokeAndWait(() -> {});
    return shownDescendants(panel)
        .filter(JButton.class::isInstance)
        .map(button -> ((JButton) button).getText())
        .toList();
  }

  private static Stream<Component> shownDescendants(final Container container) {
    return Stream.of(container.getComponents())
        .filter(Component::isVisible)
        .flatMap(
            child ->
                Stream.concat(
                    Stream.of(child),
                    child instanceof Container parent ? shownDescendants(parent) : Stream.empty()));
  }
}
