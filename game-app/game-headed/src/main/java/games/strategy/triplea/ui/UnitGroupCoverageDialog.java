package games.strategy.triplea.ui;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.UnitType;
import games.strategy.triplea.image.UnitGroups;
import games.strategy.triplea.image.UnitImageFactory;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingConstants;
import lombok.experimental.UtilityClass;

/**
 * Shows every nation's pieces as they will look with a unit group that doesn't cover the whole map,
 * before the player switches to it.
 */
@UtilityClass
class UnitGroupCoverageDialog {
  private static final int MIN_CELL_WIDTH = 86;
  private static final int MIN_CELL_HEIGHT = 56;
  private static final int GAP = 2;
  private static final int MAX_VIEW_WIDTH = 900;
  private static final int MAX_VIEW_HEIGHT = 440;
  private static final Color MAP_IMAGE_BACKGROUND = new Color(255, 236, 179);

  enum Choice {
    USE_GROUP,
    MAP_DEFAULT,
    CANCEL
  }

  static Choice ask(
      final Component parent,
      final UiContext uiContext,
      final GameData data,
      final String group,
      final int percent) {
    final JPanel panel = new JPanel(new BorderLayout(0, 8));
    panel.add(
        new JLabel(
            "<html>"
                + group
                + " has images for "
                + percent
                + "% of the pieces below: each nation's units, and the damaged version of units"
                + " that take more than one hit.<br>"
                + "Shaded pieces are missing from it, so the map's own image is used.</html>"),
        BorderLayout.NORTH);
    panel.add(newGrid(uiContext, data, group), BorderLayout.CENTER);

    final String use = "Use " + group;
    final String keep = "Keep Map Default";
    final int choice =
        JOptionPane.showOptionDialog(
            parent,
            panel,
            group,
            JOptionPane.DEFAULT_OPTION,
            JOptionPane.PLAIN_MESSAGE,
            null,
            new Object[] {use, keep},
            use);
    return switch (choice) {
      case 0 -> Choice.USE_GROUP;
      case 1 -> Choice.MAP_DEFAULT;
      default -> Choice.CANCEL;
    };
  }

  /**
   * Units across, nations down, each cell the piece as it will look; blank if the nation has none.
   */
  private static JScrollPane newGrid(
      final UiContext uiContext, final GameData data, final String group) {
    final Map<String, List<String>> pieces = UnitGroups.getPieces(data);
    final Map<String, List<String>> missing = UnitGroups.getMissingImages(group, data);
    final UnitImageFactory groupImages =
        new UnitImageFactory(uiContext.getResourceLoader(), 1.0, uiContext.getMapData(), group);
    // Big enough for the map's unit art, so large pieces aren't cut off.
    final Dimension cellSize =
        new Dimension(
            Math.max(MIN_CELL_WIDTH, groupImages.getUnitImageWidth() + 8),
            Math.max(MIN_CELL_HEIGHT, groupImages.getUnitImageHeight() + 8));

    final List<Column> units;
    final List<GamePlayer> nations;
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      units =
          data.getUnitTypeList().stream()
              .flatMap(type -> UnitGroups.getPieceNames(type).map(name -> new Column(type, name)))
              .filter(column -> pieces.values().stream().anyMatch(l -> l.contains(column.name())))
              .toList();
      // Nations the group draws come first; those it leaves out entirely follow.
      nations =
          data.getPlayerList().stream()
              .filter(player -> pieces.containsKey(player.getName()))
              .sorted(
                  Comparator.comparing(
                      (GamePlayer player) ->
                          missing.getOrDefault(player.getName(), List.of()).size()
                              == pieces.get(player.getName()).size()))
              .toList();
    }

    final JPanel cells = new JPanel(new GridLayout(nations.size(), units.size(), GAP, GAP));
    final JPanel columnHeader = new JPanel(new GridLayout(1, units.size(), GAP, 0));
    final JPanel rowHeader = new JPanel(new GridLayout(nations.size(), 1, 0, GAP));
    units.forEach(
        unit ->
            columnHeader.add(
                headerLabel(
                    unit.name(), SwingConstants.CENTER, new Dimension(cellSize.width, 20))));
    for (final GamePlayer nation : nations) {
      rowHeader.add(
          headerLabel(nation.getName(), SwingConstants.LEFT, new Dimension(0, cellSize.height)));
      final List<String> nationPieces = pieces.get(nation.getName());
      final List<String> nationMissing = missing.getOrDefault(nation.getName(), List.of());
      for (final Column unit : units) {
        final JLabel cell =
            nationPieces.contains(unit.name())
                ? cell(groupImages, nation, unit, cellSize)
                : new JLabel();
        if (nationMissing.contains(unit.name())) {
          cell.setOpaque(true);
          cell.setBackground(MAP_IMAGE_BACKGROUND);
        }
        cells.add(cell);
      }
    }

    final JScrollPane scroll = new JScrollPane(cells);
    scroll.setColumnHeaderView(columnHeader);
    scroll.setRowHeaderView(rowHeader);
    scroll.getVerticalScrollBar().setUnitIncrement(cellSize.height / 2);
    scroll.getHorizontalScrollBar().setUnitIncrement(cellSize.width / 2);
    final Dimension grid = cells.getPreferredSize();
    scroll
        .getViewport()
        .setPreferredSize(
            new Dimension(
                Math.min(grid.width, MAX_VIEW_WIDTH), Math.min(grid.height, MAX_VIEW_HEIGHT)));
    return scroll;
  }

  private static JLabel headerLabel(final String text, final int alignment, final Dimension size) {
    final JLabel label = new JLabel(text, alignment);
    label.setPreferredSize(
        new Dimension(
            size.width > 0 ? size.width : label.getPreferredSize().width + 8,
            Math.max(size.height, label.getPreferredSize().height)));
    label.setFont(label.getFont().deriveFont(10f));
    label.setToolTipText(text);
    label.setBorder(BorderFactory.createEmptyBorder(2, 4, 2, 4));
    return label;
  }

  private static JLabel cell(
      final UnitImageFactory images,
      final GamePlayer player,
      final Column column,
      final Dimension size) {
    final JLabel cell =
        new JLabel(
            images.getIcon(
                UnitImageFactory.ImageKey.builder()
                    .player(player)
                    .type(column.type())
                    .damaged(column.isDamaged())
                    .build()));
    cell.setPreferredSize(size);
    cell.setToolTipText(player.getName() + " " + column.name());
    return cell;
  }

  // A unit, or its damaged version, named as UnitGroups names its pieces.
  private record Column(UnitType type, String name) {
    boolean isDamaged() {
      return !name.equals(type.getName());
    }
  }
}
