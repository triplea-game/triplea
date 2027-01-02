package games.strategy.triplea.ui;

import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.framework.I18n;
import games.strategy.triplea.image.UnitImageFactory.ImageKey;
import games.strategy.triplea.ui.panels.map.MapPanel;
import games.strategy.ui.ScrollableTextField;
import games.strategy.ui.SmoothImageIcon;
import games.strategy.ui.Util;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagLayout;
import java.awt.Image;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import org.triplea.swing.jpanel.GridBagConstraintsAnchor;
import org.triplea.swing.jpanel.GridBagConstraintsBuilder;

/**
 * Asks how many ships of each type in a sea zone bombard each territory: a row per territory, a
 * column per ship type.
 */
class BombardmentComponent extends JPanel {
  private static final long serialVersionUID = 1L;
  private static final int MAP_IMAGE_SIZE = 130;
  private static final double MAX_SCREEN_HEIGHT_RATIO = 0.7;

  private final transient BombardmentAllocation allocation;
  private final transient List<Runnable> refreshers = new ArrayList<>();
  private final JPanel grid = new JPanel(new GridBagLayout());

  BombardmentComponent(
      final Territory seaZone,
      final Collection<Unit> ships,
      final Collection<Territory> targets,
      final Map<Territory, Integer> shipLimits,
      final Map<Unit, Territory> chosenTargets,
      final MapPanel mapPanel) {
    super(new BorderLayout(0, 10));
    allocation = new BombardmentAllocation(ships, targets, shipLimits, chosenTargets);

    add(new JLabel(getInstructions(seaZone, shipLimits)), BorderLayout.NORTH);
    addShipTypeRow(ships, mapPanel);
    allocation.getTargets().forEach(target -> addTargetRow(target, seaZone, mapPanel));
    addUnassignedRow();
    refresh();

    final JScrollPane scroll = new JScrollPane(grid);
    scroll.setBorder(BorderFactory.createEmptyBorder());
    final Dimension size = scroll.getPreferredSize();
    final Dimension screenSize = Util.getScreenSize(SwingUtilities.getWindowAncestor(mapPanel));
    final int maxHeight = (int) (screenSize.height * MAX_SCREEN_HEIGHT_RATIO);
    if (size.height > maxHeight) {
      final int scrollBarWidth = scroll.getVerticalScrollBar().getPreferredSize().width;
      scroll.setPreferredSize(new Dimension(size.width + scrollBarWidth, maxHeight));
    }
    add(scroll, BorderLayout.CENTER);
  }

  Map<Unit, Territory> getShipTargets() {
    return allocation.toShipTargets();
  }

  private static String getInstructions(
      final Territory seaZone, final Map<Territory, Integer> shipLimits) {
    final String question = I18n.text("actions.BombardmentComponent.question", seaZone.getName());
    return shipLimits.isEmpty()
        ? question
        : "<html>"
            + question
            + "<br>"
            + I18n.text("actions.BombardmentComponent.limit")
            + "</html>";
  }

  private void addShipTypeRow(final Collection<Unit> ships, final MapPanel mapPanel) {
    for (final UnitType type : allocation.getShipTypes()) {
      final Unit ship =
          ships.stream().filter(s -> s.getType().equals(type)).findAny().orElseThrow();
      final JLabel label = mapPanel.getUiContext().newUnitImageLabel(ImageKey.of(ship));
      label.setText(type.getName() + " ×" + allocation.getShipCount(type));
      label.setHorizontalTextPosition(SwingConstants.CENTER);
      label.setVerticalTextPosition(SwingConstants.BOTTOM);
      addToGrid(label, getColumn(type), 0);
    }
    addToGrid(new JLabel(I18n.text("actions.BombardmentComponent.total")), getTotalColumn(), 0);
  }

  private void addTargetRow(
      final Territory target, final Territory seaZone, final MapPanel mapPanel) {
    final int row = 1 + List.copyOf(allocation.getTargets()).indexOf(target);
    final Image mapImage =
        mapPanel
            .getTerritoryImage(target, seaZone)
            .getScaledInstance(MAP_IMAGE_SIZE, MAP_IMAGE_SIZE, Image.SCALE_SMOOTH);
    final JLabel targetLabel =
        new JLabel(target.getName(), new SmoothImageIcon(mapImage), SwingConstants.LEFT);
    targetLabel.setIconTextGap(10);
    grid.add(
        targetLabel, new GridBagConstraintsBuilder(0, row).weightX(1).insets(5, 0, 5, 15).build());

    for (final UnitType type : allocation.getShipTypes()) {
      final ScrollableTextField field =
          new ScrollableTextField(0, allocation.getMaxAssignable(target, type));
      field.setValue(allocation.getAssigned(target, type));
      field.addChangeListener(
          changed -> {
            allocation.setAssigned(target, type, changed.getValue());
            refresh();
          });
      refreshers.add(() -> field.setMax(allocation.getMaxAssignable(target, type)));
      addToGrid(field, getColumn(type), row);
    }

    final JLabel total = new JLabel();
    refreshers.add(() -> total.setText(getTotalText(target)));
    addToGrid(total, getTotalColumn(), row);
  }

  private String getTotalText(final Territory target) {
    final int total = allocation.getTotalAssigned(target);
    return allocation
        .getShipLimit(target)
        .map(limit -> I18n.text("actions.BombardmentComponent.totalOfMax", total, limit))
        .orElse(String.valueOf(total));
  }

  private void addUnassignedRow() {
    final int row = 1 + allocation.getTargets().size();
    grid.add(
        new JLabel(I18n.text("actions.BombardmentComponent.notBombarding")),
        new GridBagConstraintsBuilder(0, row).insets(5, 0, 5, 15).build());
    for (final UnitType type : allocation.getShipTypes()) {
      final JLabel unassigned = new JLabel();
      unassigned.setFont(unassigned.getFont().deriveFont(Font.BOLD));
      refreshers.add(() -> unassigned.setText(String.valueOf(allocation.getUnassigned(type))));
      addToGrid(unassigned, getColumn(type), row);
    }
  }

  private void refresh() {
    refreshers.forEach(Runnable::run);
  }

  private int getColumn(final UnitType type) {
    return 1 + List.copyOf(allocation.getShipTypes()).indexOf(type);
  }

  private int getTotalColumn() {
    return 1 + allocation.getShipTypes().size();
  }

  private void addToGrid(final Component component, final int column, final int row) {
    grid.add(
        component,
        new GridBagConstraintsBuilder(column, row)
            .anchor(row == 0 ? GridBagConstraintsAnchor.SOUTH : GridBagConstraintsAnchor.CENTER)
            .insets(5, 10, 5, 10)
            .build());
  }
}
