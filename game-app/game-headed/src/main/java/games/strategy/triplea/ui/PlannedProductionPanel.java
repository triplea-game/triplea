package games.strategy.triplea.ui;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.ResourceCollection;
import games.strategy.engine.framework.I18n;
import javax.swing.JFrame;
import org.triplea.java.collections.IntegerMap;

/** The purchase dialog for a later purchase, with the resources the player will have then. */
public class PlannedProductionPanel extends TabbedProductionPanel {
  private static final long serialVersionUID = 6284710394857261035L;

  private final String playerName;
  private final ResourceCollection budget;

  private PlannedProductionPanel(
      final UiContext uiContext, final String playerName, final ResourceCollection budget) {
    super(uiContext);
    this.playerName = playerName;
    this.budget = budget;
  }

  /** Shows the dialog until the player closes it, and returns what they chose. */
  public static IntegerMap<ProductionRule> getProduction(
      final GamePlayer player,
      final JFrame parent,
      final GameData data,
      final ResourceCollection budget,
      final IntegerMap<ProductionRule> initialPurchase,
      final UiContext uiContext) {
    return new PlannedProductionPanel(uiContext, player.getName(), budget)
        .show(player, parent, data, false, initialPurchase);
  }

  @Override
  protected String getTitle() {
    return I18n.text("actions.TurnPlanner.purchaseTitle", playerName);
  }

  @Override
  protected ResourceCollection getResources() {
    return budget;
  }
}
