package games.strategy.triplea.ui;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.RepairRule;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.ResourceCollection;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.framework.I18n;
import games.strategy.triplea.Constants;
import games.strategy.triplea.Properties;
import games.strategy.triplea.attachments.TechAbilityAttachment;
import games.strategy.triplea.delegate.CombatMovePurchase;
import games.strategy.triplea.delegate.GameStepPropertiesHelper;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.TechTracker;
import games.strategy.triplea.image.UnitImageFactory.ImageKey;
import games.strategy.ui.ScrollableTextField;
import games.strategy.ui.ScrollableTextFieldListener;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import javax.annotation.Nullable;
import javax.swing.Action;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.border.EtchedBorder;
import org.jetbrains.annotations.NonNls;
import org.triplea.java.collections.CollectionUtils;
import org.triplea.java.collections.IntegerMap;
import org.triplea.swing.SwingAction;
import org.triplea.swing.key.binding.KeyCode;
import org.triplea.swing.key.binding.SwingKeyBinding;

class ProductionRepairPanel extends JPanel {
  private static final long serialVersionUID = -6344711064699083729L;
  private JDialog dialog;
  private final UiContext uiContext;
  private final List<Rule> rules = new ArrayList<>();
  private final JLabel left = new JLabel();
  private JButton done;
  private GamePlayer gamePlayer;
  private boolean bid;
  private Collection<GamePlayer> allowedPlayersToRepair;
  private GameData data;

  private Supplier<IntegerMap<Resource>> spentOnUnits = IntegerMap::new;
  private UnitsHint unitsHint = UnitsHint.NONE;
  // repairs already made this combat move: shown as not done, and paid back if lowered
  private IntegerMap<Unit> repaired = new IntegerMap<>();
  private IntegerMap<Resource> refund = new IntegerMap<>();
  private IntegerMap<Resource> unspendable = new IntegerMap<>();
  private @Nullable Runnable onChange;
  private @Nullable String note;

  final Action doneAction =
      SwingAction.of(I18n.text("actions.ActionPanel.done"), e -> dialog.setVisible(false));
  private final ScrollableTextFieldListener listener =
      stf -> {
        calculateLimits();
        if (onChange != null) {
          onChange.run();
        }
      };

  ProductionRepairPanel(final UiContext uiContext) {
    this.uiContext = uiContext;
  }

  static Map<Unit, IntegerMap<RepairRule>> getProduction(
      final GamePlayer gamePlayer,
      final Collection<GamePlayer> allowedPlayersToRepair,
      final JFrame parent,
      final GameData data,
      final boolean bid,
      final Map<Unit, IntegerMap<RepairRule>> initialPurchase,
      final UiContext uiContext) {
    return getProduction(
        gamePlayer,
        allowedPlayersToRepair,
        parent,
        data,
        bid,
        initialPurchase,
        new IntegerMap<>(),
        null,
        uiContext);
  }

  /**
   * {@code spentOnUnits} is left out of what repairs can use, and {@code note}, if any, is shown
   * above the units.
   */
  static Map<Unit, IntegerMap<RepairRule>> getProduction(
      final GamePlayer gamePlayer,
      final Collection<GamePlayer> allowedPlayersToRepair,
      final JFrame parent,
      final GameData data,
      final boolean bid,
      final Map<Unit, IntegerMap<RepairRule>> initialPurchase,
      final IntegerMap<Resource> spentOnUnits,
      final @Nullable String note,
      final UiContext uiContext) {
    final ProductionRepairPanel panel = new ProductionRepairPanel(uiContext);
    panel.note = note;
    final IntegerMap<Resource> units = new IntegerMap<>(spentOnUnits);
    panel.spentOnUnits = () -> units;
    if (!bid) {
      panel.unspendable = CombatMovePurchasePlan.gainedDuringCombatMove(data);
    }
    return panel.show(gamePlayer, allowedPlayersToRepair, parent, data, bid, initialPurchase);
  }

  /**
   * Returns the repair panel for a tab of the purchase window, or nothing if no unit can be
   * repaired. Repairs share the budget with the units picked in that window.
   */
  static Optional<ProductionRepairPanel> forPurchaseTab(
      final GamePlayer gamePlayer,
      final Collection<GamePlayer> allowedPlayersToRepair,
      final GameData data,
      final Map<Unit, IntegerMap<RepairRule>> initialRepair,
      final IntegerMap<Unit> repaired,
      final IntegerMap<Resource> refund,
      final IntegerMap<Resource> unspendable,
      final Supplier<IntegerMap<Resource>> spentOnUnits,
      final Runnable onChange,
      final UiContext uiContext) {
    if (gamePlayer.getRepairFrontier() == null || allowedPlayersToRepair.isEmpty()) {
      return Optional.empty();
    }
    final ProductionRepairPanel panel = new ProductionRepairPanel(uiContext);
    panel.data = data;
    panel.spentOnUnits = spentOnUnits;
    panel.unitsHint = UnitsHint.BUY_FEWER_ON_BUY_TAB;
    panel.repaired = repaired;
    panel.refund = refund;
    panel.unspendable = unspendable;
    panel.initRules(gamePlayer, allowedPlayersToRepair, data, initialRepair);
    if (panel.rules.isEmpty()) {
      return Optional.empty();
    }
    panel.initRulesLayout(
        I18n.text(
            "actions.ProductionRepairPanel.repairDamaged",
            panel.rules.stream()
                .map(rule -> rule.getUnit().getType().getName())
                .distinct()
                .collect(Collectors.joining(", "))));
    panel.add(
        panel.left,
        new GridBagConstraints(
            0,
            3,
            30,
            1,
            1,
            1,
            GridBagConstraints.WEST,
            GridBagConstraints.NONE,
            new Insets(8, 8, 8, 12),
            0,
            0));
    panel.calculateLimits();
    panel.onChange = onChange;
    return Optional.of(panel);
  }

  Map<Unit, IntegerMap<RepairRule>> getProduction() {
    final Map<Unit, IntegerMap<RepairRule>> prod = new HashMap<>();
    for (final Rule rule : rules) {
      final int quantity = rule.getQuantity();
      if (quantity != 0) {
        final IntegerMap<RepairRule> repairRule = new IntegerMap<>();
        final Unit unit = rule.getUnit();
        repairRule.put(rule.getProductionRule(), quantity);
        prod.put(unit, repairRule);
      }
    }
    return prod;
  }

  /** Shows the production panel, and returns a map of selected rules. */
  Map<Unit, IntegerMap<RepairRule>> show(
      final GamePlayer gamePlayer,
      final Collection<GamePlayer> allowedPlayersToRepair,
      final JFrame parent,
      final GameData data,
      final boolean bid,
      final Map<Unit, IntegerMap<RepairRule>> initialPurchase) {
    if (parent != null) {
      dialog = null;
    }
    if (dialog == null) {
      initDialog(parent);
    }
    this.bid = bid;
    this.allowedPlayersToRepair = allowedPlayersToRepair;
    this.data = data;
    this.initRules(gamePlayer, allowedPlayersToRepair, data, initialPurchase);
    this.initLayout();
    this.calculateLimits();
    dialog.pack();
    dialog.setLocationRelativeTo(parent);
    SwingUtilities.invokeLater(() -> done.requestFocusInWindow());
    dialog.setVisible(true);
    dialog.dispose();
    return getProduction();
  }

  private void initDialog(final JFrame root) {
    dialog = new JDialog(root, I18n.text("actions.ProductionRepairPanel.title"), true);
    dialog.getContentPane().add(this);
    SwingKeyBinding.addKeyBinding(dialog, KeyCode.ESCAPE, () -> dialog.setVisible(false));
  }

  private void initRules(
      final GamePlayer player,
      final Collection<GamePlayer> allowedPlayersToRepair,
      final GameData data,
      final Map<Unit, IntegerMap<RepairRule>> initialPurchase) {
    if (!Properties.getDamageFromBombingDoneToUnitsInsteadOfTerritories(data.getProperties())) {
      return;
    }
    try (GameData.Unlocker ignored = this.data.acquireReadLock()) {
      this.gamePlayer = player;
      this.allowedPlayersToRepair = allowedPlayersToRepair;
      Predicate<Unit> myDamagedUnits =
          Matches.unitIsOwnedByAnyOf(this.allowedPlayersToRepair)
              .and(Matches.unitHasTakenSomeBombingUnitDamage());
      if (GameStepPropertiesHelper.isOnlyRepairIfDisabled(data)) {
        myDamagedUnits = myDamagedUnits.and(Matches.unitIsDisabled());
      }
      if (GameStepPropertiesHelper.isCombatMove(data)) {
        myDamagedUnits = myDamagedUnits.and(CombatMovePurchase.repairableDuringCombatMove());
      }
      myDamagedUnits =
          myDamagedUnits.or(
              Matches.unitIsOwnedByAnyOf(this.allowedPlayersToRepair)
                  .and(unit -> repaired.getInt(unit) > 0));
      final Collection<Territory> terrsWithPotentiallyDamagedUnits =
          CollectionUtils.getMatches(
              data.getMap().getTerritories(), Matches.territoryHasUnitsThatMatch(myDamagedUnits));
      for (final RepairRule repairRule : player.getRepairFrontier()) {
        for (final Territory terr : terrsWithPotentiallyDamagedUnits) {
          for (final Unit unit : CollectionUtils.getMatches(terr.getUnits(), myDamagedUnits)) {
            if (!repairRule.getAnyResultKey().equals(unit.getType())) {
              continue;
            }
            final Rule rule = new Rule(repairRule, unit, terr);
            int initialQuantity = 0;
            if (initialPurchase.get(unit) != null) {
              initialQuantity = initialPurchase.get(unit).getInt(repairRule);
            }
            rule.setQuantity(initialQuantity);
            rule.setMax(unit.getHowMuchCanThisUnitBeRepaired(terr) + repaired.getInt(unit));
            rule.setName(unit.toString());
            rules.add(rule);
          }
        }
      }
    }
  }

  private void initLayout() {
    final String legend = I18n.text("actions.ProductionRepairPanel.legend");
    initRulesLayout(note == null ? legend : "<html>" + legend + "<br><br>" + note + "</html>");
    add(
        left,
        new GridBagConstraints(
            0,
            3,
            30,
            1,
            1,
            1,
            GridBagConstraints.WEST,
            GridBagConstraints.NONE,
            new Insets(8, 8, 0, 12),
            0,
            0));
    done = new JButton(doneAction);
    add(
        done,
        new GridBagConstraints(
            0,
            4,
            30,
            1,
            1,
            1,
            GridBagConstraints.CENTER,
            GridBagConstraints.NONE,
            new Insets(0, 0, 8, 0),
            0,
            0));
  }

  private void initRulesLayout(final String legend) {
    final Insets nullInsets = new Insets(0, 0, 0, 0);
    this.removeAll();
    this.setLayout(new GridBagLayout());
    final JLabel legendLabel = new JLabel(legend);
    add(
        legendLabel,
        new GridBagConstraints(
            0,
            0,
            30,
            1,
            1,
            1,
            GridBagConstraints.EAST,
            GridBagConstraints.HORIZONTAL,
            new Insets(8, 8, 8, 0),
            0,
            0));
    for (int x = 0; x < rules.size(); x++) {
      final boolean even = (x / 2) * 2 == x;
      add(
          rules.get(x),
          new GridBagConstraints(
              x / 2,
              even ? 1 : 2,
              1,
              1,
              1,
              1,
              GridBagConstraints.EAST,
              GridBagConstraints.HORIZONTAL,
              nullInsets,
              0,
              0));
    }
  }

  protected void setLeft(final ResourceCollection left) {
    this.left.setText(
        "<html>"
            + leftText(
                left, bid ? getResources() : getOwnResources(), spentOnUnits.get(), unitsHint)
            + "</html>");
  }

  // The total is what the player owns, so units planned elsewhere don't make it read "nothing".
  static String leftText(
      final ResourceCollection left,
      final ResourceCollection total,
      final IntegerMap<Resource> spentOnUnits,
      final UnitsHint unitsHint) {
    if (spentOnUnits.totalValues() <= 0) {
      return I18n.text("actions.ProductionRepairPanel.resourcesLeft", left, total);
    }
    final ResourceCollection units = new ResourceCollection(total.getData(), spentOnUnits);
    final boolean unitsTakeAll =
        CombatMovePurchase.leftAfter(total.getResourcesCopy(), spentOnUnits).allValuesEqual(0);
    if (!unitsTakeAll) {
      return I18n.text("actions.ProductionRepairPanel.resourcesLeftAfterUnits", left, total, units);
    }
    return I18n.text("actions.ProductionRepairPanel.unitsTakeAll", total)
        + (unitsHint == UnitsHint.BUY_FEWER_ON_BUY_TAB
            ? "<br>" + I18n.text("actions.ProductionRepairPanel.buyFewerToRepair")
            : "");
  }

  /** Whether the units planned can be lowered next to the repairs. */
  enum UnitsHint {
    NONE,
    BUY_FEWER_ON_BUY_TAB
  }

  protected void calculateLimits() {
    // final IntegerMap<Resource> cost;
    final ResourceCollection resources = getResources();
    final ResourceCollection spent = new ResourceCollection(data);
    for (final Rule current : rules) {
      spent.add(current.getCost(), current.getQuantity());
    }

    final double discount =
        TechAbilityAttachment.getRepairDiscount(
            TechTracker.getCurrentTechAdvances(gamePlayer, data.getTechnologyFrontier()));
    if (discount != 1.0D) {
      spent.discount(discount);
    }
    final ResourceCollection leftToSpend = resources.difference(spent);
    setLeft(leftToSpend);
    for (final Rule current : rules) {
      int max = leftToSpend.fitsHowOften(current.getCost());
      if (discount != 1.0F) {
        max = (int) (max / discount);
      }
      max += current.getQuantity();
      current.setMax(max);
    }
  }

  private ResourceCollection getResources() {
    if (bid) {
      // TODO bid only allows you to add PU's to the bid... maybe upgrading Bids so multiple
      // resources can be given?
      // (actually, bids should not cover repairing at all...)
      final String propertyName = gamePlayer.getName() + " bid";
      final int bid = data.getProperties().get(propertyName, 0);
      final ResourceCollection bidCollection = new ResourceCollection(data);
      try (GameData.Unlocker ignored = data.acquireReadLock()) {
        bidCollection.addResource(data.getResourceList().getResourceOrThrow(Constants.PUS), bid);
      }
      return bidCollection;
    }

    return new ResourceCollection(
        data,
        CombatMovePurchase.leftAfter(getOwnResources().getResourcesCopy(), spentOnUnits.get()));
  }

  private ResourceCollection getOwnResources() {
    final IntegerMap<Resource> own = gamePlayer.getResources().getResourcesCopy();
    own.add(refund);
    return new ResourceCollection(data, CombatMovePurchase.leftAfter(own, unspendable));
  }

  private class Rule extends JPanel {
    private static final long serialVersionUID = -6781214135310064908L;
    private final ScrollableTextField text = new ScrollableTextField(0, Integer.MAX_VALUE);
    private final IntegerMap<Resource> cost;
    private final RepairRule rule;
    private final Unit unit;
    private final int maxRepairAmount;
    private final int repairResults;

    Rule(final RepairRule rule, final Unit repairUnit, final Territory territoryUnitIsIn) {
      setLayout(new GridBagLayout());
      this.unit = repairUnit;
      this.rule = rule;
      cost = rule.getCosts();
      final UnitType type = (UnitType) rule.getAnyResultKey();
      if (!type.equals(repairUnit.getType())) {
        throw new IllegalStateException(
            "Rule unit type "
                + type.getName()
                + " does not match "
                + repairUnit
                + ".  Please make sure your maps are up to date!");
      }
      repairResults = rule.getResults().getInt(type);
      @NonNls
      final String text = "<html> x " + ResourceCollection.toStringForHtml(cost, data) + "</html>";

      final ImageIcon icon = uiContext.getUnitImageFactory().getIcon(ImageKey.of(repairUnit));
      final JLabel label = new JLabel(text, icon, SwingConstants.LEFT);
      final JLabel info = new JLabel(territoryUnitIsIn.getName());
      maxRepairAmount =
          repairUnit.getHowMuchCanThisUnitBeRepaired(territoryUnitIsIn)
              + repaired.getInt(repairUnit);
      final JLabel remaining =
          new JLabel(I18n.text("actions.ProductionRepairPanel.damageLeft", maxRepairAmount));
      final int space = 8;
      this.add(
          new JLabel(type.getName()),
          new GridBagConstraints(
              0,
              0,
              1,
              1,
              1,
              1,
              GridBagConstraints.CENTER,
              GridBagConstraints.NONE,
              new Insets(2, 0, 0, 0),
              0,
              0));
      this.add(
          label,
          new GridBagConstraints(
              0,
              1,
              1,
              1,
              1,
              1,
              GridBagConstraints.CENTER,
              GridBagConstraints.NONE,
              new Insets(5, space, space, space),
              0,
              0));
      this.add(
          info,
          new GridBagConstraints(
              0,
              2,
              1,
              1,
              1,
              1,
              GridBagConstraints.CENTER,
              GridBagConstraints.NONE,
              new Insets(5, space, space, space),
              0,
              0));
      this.add(
          remaining,
          new GridBagConstraints(
              0,
              3,
              1,
              1,
              1,
              1,
              GridBagConstraints.CENTER,
              GridBagConstraints.NONE,
              new Insets(5, space, space, space),
              0,
              0));
      this.add(
          this.text,
          new GridBagConstraints(
              0,
              4,
              1,
              1,
              1,
              1,
              GridBagConstraints.CENTER,
              GridBagConstraints.NONE,
              new Insets(10, space, space, space),
              0,
              0));
      this.text.addChangeListener(listener);
      setBorder(new EtchedBorder());
    }

    IntegerMap<Resource> getCost() {
      return cost;
    }

    int getQuantity() {
      return text.getValue();
    }

    void setQuantity(final int quantity) {
      text.setValue(quantity);
    }

    RepairRule getProductionRule() {
      return rule;
    }

    void setMax(final int max) {
      text.setMax(
          (int) Math.ceil(((double) Math.min(max, maxRepairAmount) / (double) repairResults)));
    }

    Unit getUnit() {
      return unit;
    }
  }
}
