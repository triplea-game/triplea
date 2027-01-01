package games.strategy.triplea.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.awt.Component;
import java.awt.Container;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JLabel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

final class BottomBarTest extends AbstractClientSettingTestCase {
  @Test
  @DisplayName("After a skin change the bar follows the player of the new context")
  void showsThePlayerOfTheReplacedContext() {
    final GameData data = TestMapGameData.REVISED.getGameData();
    final BottomBar bottomBar = new BottomBar(contextWithPlayer(data, "Russians"), data, false);
    bottomBar.updateFromCurrentPlayer();

    bottomBar.setUiContext(contextWithPlayer(data, "Germans"));
    bottomBar.updateFromCurrentPlayer();

    assertThat(labelTexts(bottomBar)).contains("Germans").doesNotContain("Russians");
  }

  private static UiContext contextWithPlayer(final GameData data, final String name) {
    final GamePlayer player = data.getPlayerList().getPlayerId(name);
    final UiContext uiContext = mock(UiContext.class, RETURNS_DEEP_STUBS);
    when(uiContext.getCurrentPlayer()).thenReturn(player);
    when(uiContext.getFlagImageFactory().getFlag(player))
        .thenReturn(new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB));
    return uiContext;
  }

  private static List<String> labelTexts(final Container container) {
    final List<String> texts = new ArrayList<>();
    for (final Component child : container.getComponents()) {
      if (child instanceof JLabel label) {
        texts.add(label.getText());
      } else if (child instanceof Container nested) {
        texts.addAll(labelTexts(nested));
      }
    }
    return texts;
  }
}
