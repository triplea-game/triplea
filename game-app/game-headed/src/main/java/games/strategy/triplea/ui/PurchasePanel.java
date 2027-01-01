package games.strategy.triplea.ui;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.NamedAttachable;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.data.properties.GameProperties;
import games.strategy.engine.delegate.IDelegate;
import games.strategy.engine.framework.I18n;
import games.strategy.triplea.Properties;
import games.strategy.triplea.UnitUtils;
import games.strategy.triplea.attachments.RulesAttachment;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.PurchaseDelegate;
import games.strategy.triplea.ui.panels.map.MapPanel;
import java.awt.event.ActionEvent;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import javax.swing.AbstractAction;
import javax.swing.Box;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import lombok.Setter;
import org.triplea.java.collections.CollectionUtils;
import org.triplea.java.collections.IntegerMap;
import org.triplea.swing.SwingComponents;

/** The action panel displayed during the purchase action. */
public class PurchasePanel extends ActionPanel {
  private static final long serialVersionUID = -6121756876868623355L;

  private IntegerMap<ProductionRule> purchase = new IntegerMap<>();
  private boolean bid;
  private final SimpleUnitPanel purchasedPreviousRoundsUnits;
  private final JLabel purchasedPreviousRoundsLabel;
  private final SimpleUnitPanel purchasedUnits;
  private final JLabel purchasedLabel = createIndentedLabel();
  private final JButton buyButton;
  @Setter private boolean keepCurrentPurchase;

  private final AbstractAction purchaseAction =
      new AbstractAction() {
        private static final long serialVersionUID = -2931438906267249990L;

        @Override
        public void actionPerformed(final ActionEvent e) {
          final GamePlayer player = getCurrentPlayer();
          final GameData data = getData();

          // Restore pending production that was loaded from the save game.
          // Use the delegate from the step, since it may not actually be named 'purchase'.
          final IDelegate delegate = data.getSequence().getStep().getDelegate();
          if (delegate instanceof PurchaseDelegate purchaseDelegate) {
            final var savedPurchase = purchaseDelegate.getPendingProductionRules();
            if (savedPurchase != null) {
              purchase = savedPurchase;
            }
          }

          purchase =
              TabbedProductionPanel.getProduction(
                  player,
                  (JFrame) getTopLevelAncestor(),
                  data,
                  bid,
                  purchase,
                  getMap().getUiContext());

          if (delegate instanceof PurchaseDelegate purchaseDelegate) {
            // Set pending production on the PurchaseDelegate for saving the game.
            purchaseDelegate.setPendingProductionRules(purchase);
          }

          showPurchase(player);
        }
      };

  public PurchasePanel(final GameData data, final MapPanel map) {
    super(data, map);
    purchasedPreviousRoundsUnits = new SimpleUnitPanel(map.getUiContext());
    purchasedUnits = new SimpleUnitPanel(map.getUiContext());
    buyButton = new JButton(I18n.text("actions.PurchasePanel.buy"));
    buyButton.addActionListener(purchaseAction);
    purchasedPreviousRoundsLabel = new JLabel(I18n.text("actions.PurchasePanel.unplaced"));
  }

  @Override
  public void display(final GamePlayer gamePlayer) {
    super.display(gamePlayer);
    // If keepCurrentPurchase is true, we're trying after showing an error to the user about their
    // current selection. Don't clear everything and let the user correct it instead.
    if (keepCurrentPurchase) {
      keepCurrentPurchase = false;
    } else {
      purchase.clear();
    }
    // Show units already picked in this step, such as in a loaded save game, so that they are kept
    // rather than lost when the player presses Done without opening the purchase window again.
    CombatMovePurchasePlan.pendingOfCurrentStep(getData())
        .filter(pending -> purchase.totalValues() == 0)
        .ifPresent(pending -> purchase = new IntegerMap<>(pending));
    SwingUtilities.invokeLater(
        () -> {
          removeAll();
          actionLabel.setText(I18n.text("actions.PurchasePanel.title", gamePlayer.getName()));
          add(SwingComponents.leftBox(actionLabel));

          add(createButtonsPanel(buyButton, createDoneButton()));

          add(Box.createVerticalStrut(9));

          add(SwingComponents.leftBox(purchasedLabel));

          add(Box.createVerticalStrut(4));

          showPurchase(gamePlayer);
          add(SwingComponents.leftBox(purchasedUnits));

          final Collection<Unit> playerUnits;
          try (GameData.Unlocker ignored = getData().acquireReadLock()) {
            playerUnits = List.copyOf(gamePlayer.getUnits());
          }
          purchasedPreviousRoundsUnits.setUnits(playerUnits);
          add(Box.createVerticalStrut(4));
          if (!playerUnits.isEmpty()) {
            add(SwingComponents.leftBox(purchasedPreviousRoundsLabel));
          }
          add(SwingComponents.leftBox(purchasedPreviousRoundsUnits));
          add(Box.createVerticalGlue());
          refresh.run();
        });
  }

  @Override
  public void performDone() {
    final boolean hasPurchased = purchase.totalValues() != 0;
    if (!hasPurchased) {
      final int selectedOption =
          JOptionPane.showConfirmDialog(
              JOptionPane.getFrameForComponent(PurchasePanel.this),
              I18n.text("actions.PurchasePanel.confirmNoPurchase"),
              I18n.text("actions.PurchasePanel.confirmTitle"),
              JOptionPane.YES_NO_OPTION);
      if (selectedOption != JOptionPane.YES_OPTION) {
        return;
      }
    }
    final GameData data = getData();
    final Optional<String> tooMany =
        bid ? Optional.empty() : tooManyToPlaceWarning(data, getCurrentPlayer(), purchase);
    if (tooMany.isPresent()
        && JOptionPane.showConfirmDialog(
                JOptionPane.getFrameForComponent(PurchasePanel.this),
                tooMany.get(),
                I18n.text("actions.PurchasePanel.confirmTitle"),
                JOptionPane.YES_NO_OPTION)
            != JOptionPane.YES_OPTION) {
      return;
    }
    // When closing the panel, clear the pending production.
    final IDelegate delegate = data.getSequence().getStep().getDelegate();
    if (delegate instanceof PurchaseDelegate purchaseDelegate) {
      purchaseDelegate.setPendingProductionRules(null);
    }
    release();
  }

  @VisibleForTesting
  static String getOverbuyWarning(
      final int purchasedCount, final int placeableCount, final GameProperties properties) {
    return Properties.getUnplacedUnitsLive(properties)
        ? I18n.text("actions.PurchasePanel.confirmTooMany.kept", purchasedCount, placeableCount)
        : I18n.text("actions.PurchasePanel.confirmTooMany.lost", purchasedCount, placeableCount);
  }

  private void showPurchase(final GamePlayer player) {
    purchasedUnits.setUnitsFromProductionRuleMap(purchase, player);
    if (purchase.totalValues() == 0) {
      purchasedLabel.setText("");
      buyButton.setText(I18n.text("actions.PurchasePanel.buy"));
    } else {
      buyButton.setText(I18n.text("actions.PurchasePanel.change"));
      final int totalUnits = totalUnitNumberPurchased(purchase);
      purchasedLabel.setText(
          totalUnits == 1
              ? I18n.text("actions.PurchasePanel.toBeProduced.one", totalUnits)
              : I18n.text("actions.PurchasePanel.toBeProduced.many", totalUnits));
    }
  }

  private void refreshActionLabelText() {
    SwingUtilities.invokeLater(
        () ->
            actionLabel.setText(
                bid
                    ? I18n.text("actions.PurchasePanel.bidTitle", getCurrentPlayer().getName())
                    : I18n.text("actions.PurchasePanel.title", getCurrentPlayer().getName())));
  }

  IntegerMap<ProductionRule> waitForPurchase(final boolean bid) {
    this.bid = bid;
    refreshActionLabelText();
    // automatically "click" the buy button for us!
    SwingUtilities.invokeLater(() -> purchaseAction.actionPerformed(null));
    waitForRelease();
    return purchase;
  }

  private static int totalUnitNumberPurchased(final IntegerMap<ProductionRule> purchase) {
    int totalUnits = 0;
    final Collection<ProductionRule> rules = purchase.keySet();
    for (final ProductionRule current : rules) {
      totalUnits += purchase.getInt(current) * current.getResults().totalValues();
    }
    return totalUnits;
  }

  /** Returns a question to ask if {@code purchase} is more than {@code player} can place. */
  static Optional<String> tooManyToPlaceWarning(
      final GameData data, final GamePlayer player, final IntegerMap<ProductionRule> purchase) {
    final GameProperties properties = data.getProperties();
    if (!Properties.getWW2V2(properties)
        && !Properties.getPlacementRestrictedByFactory(properties)) {
      return Optional.empty();
    }
    int totalProd = 0;
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      final var predicate = Matches.territoryHasOwnedIsFactoryOrCanProduceUnits(player);
      final var territories = CollectionUtils.getMatches(data.getMap().getTerritories(), predicate);
      for (final Territory t : CollectionUtils.getMatches(territories, predicate)) {
        totalProd +=
            UnitUtils.getProductionPotentialOfTerritory(t.getUnits(), t, player, true, true);
      }
    }
    // sum production for all units except factories
    int totalProduced = 0;
    for (final ProductionRule rule : purchase.keySet()) {
      final NamedAttachable resourceOrUnit = rule.getAnyResultKey();
      if (resourceOrUnit instanceof UnitType unitType
          && !Matches.unitTypeIsConstruction().test(unitType)) {
        totalProduced += purchase.getInt(rule) * rule.getResults().totalValues();
      }
    }
    final Collection<Unit> unitsNeedingFactory =
        CollectionUtils.getMatches(player.getUnits(), Matches.unitIsNotConstruction());
    if (totalProduced + unitsNeedingFactory.size() <= totalProd || isUnlimitedProduction(player)) {
      return Optional.empty();
    }
    return Optional.of(
        getOverbuyWarning(totalProduced + unitsNeedingFactory.size(), totalProd, properties));
  }

  private static boolean isUnlimitedProduction(final GamePlayer player) {
    final RulesAttachment ra = player.getRulesAttachment();
    return ra != null && ra.getUnlimitedProduction();
  }

  @Override
  public String toString() {
    return "PurchasePanel";
  }
}
