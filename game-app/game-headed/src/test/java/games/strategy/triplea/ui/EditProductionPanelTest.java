package games.strategy.triplea.ui;

import static games.strategy.triplea.Constants.UNIT_ATTACHMENT_NAME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.UnitType;
import games.strategy.triplea.attachments.UnitAttachment;
import java.awt.Component;
import java.awt.Container;
import java.util.stream.Stream;
import javax.swing.ImageIcon;
import javax.swing.JLabel;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.MockMakers;
import org.triplea.java.collections.IntegerMap;

/**
 * Lives in game-headed because the arrow button images are assets that only this module has on its
 * classpath.
 */
final class EditProductionPanelTest {
  private final GameData gameData = new GameData();
  private final GamePlayer player = new GamePlayer("player", gameData);

  @Test
  void addUnitsWindowShowsHowManyLimitedUnitsThePlayerOwns() {
    final UnitType tank = new UnitType("tank", gameData);
    final UnitAttachment attachment = mock(UnitAttachment.class);
    when(attachment.getMaxBuiltPerPlayer()).thenReturn(8);
    when(attachment.getConsumesUnits()).thenReturn(new IntegerMap<>());
    tank.addAttachment(UNIT_ATTACHMENT_NAME, attachment);
    player.getUnitCollection().addAll(tank.create(1, player));
    final ProductionRule buyTank = new ProductionRule("buyTank", gameData);
    buyTank.addCost(new Resource("PUs", gameData), 1);
    buyTank.addResult(tank, 1);

    final UiContext uiContext = mock(UiContext.class, RETURNS_DEEP_STUBS);
    final var tooltips = mock(TooltipProperties.class, withSettings().mockMaker(MockMakers.INLINE));
    when(uiContext.getTooltipProperties()).thenReturn(tooltips);
    when(uiContext.getUnitImageFactory().getIcon(any())).thenReturn(new ImageIcon());
    when(uiContext
            .getResourceImageFactory()
            .getLabel(any(), ArgumentMatchers.<IntegerMap<Resource>>any()))
        .thenReturn(new JLabel());
    final EditProductionPanel panel = new EditProductionPanel(uiContext);
    panel.data = gameData;
    panel.gamePlayer = player;
    final ProductionPanel.Rule rule = panel.new Rule(buyTank, player);
    panel.rules.add(rule);

    final Container component = rule.getPanelComponent();
    panel.calculateLimits();

    assertThat(labelTexts(component))
        .contains("<html>Owned: 1/8</html>")
        .doesNotContain("<html>Owned: 8/8</html>");
  }

  private static Stream<String> labelTexts(final Component component) {
    if (component instanceof JLabel label) {
      return Stream.ofNullable(label.getText());
    }
    return component instanceof Container container
        ? Stream.of(container.getComponents()).flatMap(EditProductionPanelTest::labelTexts)
        : Stream.empty();
  }
}
