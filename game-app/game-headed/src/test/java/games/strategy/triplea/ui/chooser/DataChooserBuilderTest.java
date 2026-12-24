package games.strategy.triplea.ui.chooser;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import java.util.List;
import javax.swing.JOptionPane;
import org.junit.jupiter.api.Test;

final class DataChooserBuilderTest {
  private final GamePlayer player = new GamePlayer("player", new GameData());

  @Test
  void okWithNothingSelectedReturnsEmpty() {
    final var chooser = new DataChooserBuilder<>(List.of(player), null, value -> null);

    chooser.optionPane.setValue(JOptionPane.OK_OPTION);

    assertThat(chooser.getSelected()).isEmpty();
  }

  @Test
  void okReturnsTheSelectedEntry() {
    final var chooser = new DataChooserBuilder<>(List.of(player), player, value -> null);

    chooser.optionPane.setValue(JOptionPane.OK_OPTION);

    assertThat(chooser.getSelected()).contains(player);
  }
}
