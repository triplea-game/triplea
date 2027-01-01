package games.strategy.triplea.ui;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.RepairRule;
import games.strategy.engine.data.Unit;
import games.strategy.engine.framework.I18n;
import games.strategy.triplea.ui.panels.map.MapPanel;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;
import javax.swing.Box;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import org.triplea.java.collections.IntegerMap;
import org.triplea.swing.SwingComponents;

class RepairPanel extends ActionPanel {
  private static final long serialVersionUID = 3045997038627313714L;
  private Map<Unit, IntegerMap<RepairRule>> repair;
  private boolean bid;
  private Collection<GamePlayer> allowedPlayersToRepair;
  private @Nullable String note;
  private final SimpleUnitPanel unitsPanel;
  private final JLabel repairedSoFar = createIndentedLabel();
  private final JButton buyButton;

  private final ActionListener purchaseAction =
      new ActionListener() {
        @Override
        public void actionPerformed(final ActionEvent e) {
          final GamePlayer player = getCurrentPlayer();
          final GameData data = getData();
          repair =
              ProductionRepairPanel.getProduction(
                  player,
                  allowedPlayersToRepair,
                  (JFrame) getTopLevelAncestor(),
                  data,
                  bid,
                  repair,
                  CombatMovePurchasePlan.costOfUnitsPlannedBeforeRepairs(data),
                  note,
                  getMap().getUiContext());
          unitsPanel.setUnitsFromRepairRuleMap(repair, player, data);
          final int totalValues = getTotalValues(repair);
          if (totalValues == 0) {
            repairedSoFar.setText("");
            buyButton.setText(I18n.text("actions.RepairPanel.repair"));
          } else {
            buyButton.setText(I18n.text("actions.RepairPanel.change"));
            repairedSoFar.setText(
                totalValues == 1
                    ? I18n.text("actions.RepairPanel.toBeRepaired.one", totalValues)
                    : I18n.text("actions.RepairPanel.toBeRepaired.many", totalValues));
          }
        }
      };

  RepairPanel(final GameData data, final MapPanel map) {
    super(data, map);
    unitsPanel = new SimpleUnitPanel(map.getUiContext());
    buyButton = new JButton(I18n.text("actions.RepairPanel.repair"));
    buyButton.addActionListener(purchaseAction);
  }

  @Override
  public void display(final GamePlayer gamePlayer) {
    super.display(gamePlayer);
    repair = new HashMap<>();
    SwingUtilities.invokeLater(
        () -> {
          removeAll();
          actionLabel.setText(I18n.text("actions.RepairPanel.title", gamePlayer.getName()));
          add(SwingComponents.leftBox(actionLabel));

          buyButton.setText(I18n.text("actions.RepairPanel.repair"));
          add(createButtonsPanel(buyButton, createDoneButton()));

          repairedSoFar.setText("");
          add(Box.createVerticalStrut(9));
          add(repairedSoFar);
          add(Box.createVerticalStrut(4));
          unitsPanel.setUnitsFromRepairRuleMap(Map.of(), gamePlayer, getData());
          add(unitsPanel);
          add(Box.createVerticalGlue());
          refresh.run();
        });
  }

  @Override
  public void performDone() {
    final boolean hasPurchased = getTotalValues(repair) != 0;
    if (!hasPurchased) {
      final int selectedOption =
          JOptionPane.showConfirmDialog(
              JOptionPane.getFrameForComponent(RepairPanel.this),
              I18n.text("actions.RepairPanel.confirmNoRepair"),
              I18n.text("actions.RepairPanel.confirmTitle"),
              JOptionPane.YES_NO_OPTION);
      if (selectedOption != JOptionPane.YES_OPTION) {
        return;
      }
    }
    release();
  }

  Map<Unit, IntegerMap<RepairRule>> waitForRepair(
      final boolean bid, final Collection<GamePlayer> allowedPlayersToRepair) {
    this.bid = bid;
    this.allowedPlayersToRepair = allowedPlayersToRepair;
    this.note = null;
    return waitForRepair();
  }

  /** Shows {@code note} above the units to repair. */
  Map<Unit, IntegerMap<RepairRule>> waitForRepair(
      final Collection<GamePlayer> allowedPlayersToRepair, final String note) {
    this.bid = false;
    this.allowedPlayersToRepair = allowedPlayersToRepair;
    this.note = note;
    return waitForRepair();
  }

  private Map<Unit, IntegerMap<RepairRule>> waitForRepair() {
    // automatically "click" the buy button for us!
    SwingUtilities.invokeLater(
        () -> {
          refreshActionLabelText();
          purchaseAction.actionPerformed(null);
        });
    waitForRelease();
    return repair;
  }

  private void refreshActionLabelText() {
    actionLabel.setText(
        bid
            ? I18n.text("actions.RepairPanel.bidTitle", getCurrentPlayer().getName())
            : I18n.text("actions.RepairPanel.title", getCurrentPlayer().getName()));
  }

  // Spin through the territories to get this.
  private static int getTotalValues(final Map<Unit, IntegerMap<RepairRule>> repair) {
    return repair.values().stream().mapToInt(IntegerMap::totalValues).sum();
  }

  @Override
  public String toString() {
    return "RepairPanel";
  }
}
