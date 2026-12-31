package games.strategy.triplea.ui.panels.map;

import static games.strategy.triplea.ui.panels.map.BattleCardDrawer.ANSWER_GAP;
import static games.strategy.triplea.ui.panels.map.BattleCardDrawer.ANSWER_HEIGHT;
import static games.strategy.triplea.ui.panels.map.BattleCardDrawer.ROW_GAP;
import static games.strategy.triplea.ui.panels.map.MapCardStyle.COUNT_FONT;
import static games.strategy.triplea.ui.panels.map.MapCardStyle.GOOD;
import static games.strategy.triplea.ui.panels.map.MapCardStyle.HEADLINE_FONT;
import static games.strategy.triplea.ui.panels.map.MapCardStyle.LABEL_FONT;
import static games.strategy.triplea.ui.panels.map.MapCardStyle.LABEL_GAP;
import static games.strategy.triplea.ui.panels.map.MapCardStyle.PADDING;
import static games.strategy.triplea.ui.panels.map.MapCardStyle.RISKY;
import static games.strategy.triplea.ui.panels.map.MapCardStyle.STALE_TEXT;
import static games.strategy.triplea.ui.panels.map.MapCardStyle.TEXT;

import games.strategy.engine.data.Unit;
import games.strategy.engine.framework.I18n;
import games.strategy.triplea.delegate.battle.BattleState.Side;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.image.UnitImageFactory.ImageKey;
import games.strategy.triplea.ui.panels.map.BattleCardDrawer.Hint;
import games.strategy.triplea.ui.panels.map.BattleCardDrawer.Line;
import games.strategy.triplea.ui.panels.map.BattleCardDrawer.Piece;
import games.strategy.triplea.ui.panels.map.WaitingBattles.Look;
import games.strategy.triplea.util.UnitOwner;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Draws the card of a battle that waits to be fought: who fights in it, and the way to start it.
 */
final class WaitingBattleDrawer {
  private static final String WIN = "calc.BattleOddsCardDrawer.win";
  private static final int MOST_UNITS_WIDTH = 230;
  private static final int MOST_UNIT_ROWS = 3;
  private static final int LEAST_WIDTH = 110;

  private final Graphics2D g;
  private final BattleCardDrawer cardDrawer;
  private final List<Hint> hints = new ArrayList<>();

  WaitingBattleDrawer(final Graphics2D g, final BattleCardDrawer cardDrawer) {
    this.g = g;
    this.cardDrawer = cardDrawer;
  }

  /** About the units of the cards drawn so far. */
  List<Hint> getHints() {
    return List.copyOf(hints);
  }

  Dimension sizeOf(final WaitingBattle battle) {
    final List<Line> lines = lines(battle);
    final int width = lines.stream().mapToInt(Line::width).reduce(LEAST_WIDTH, Math::max);
    return new Dimension(
        width + 2 * PADDING,
        BattleCardDrawer.heightOf(lines)
            + (battle.startedElsewhere() ? 0 : ANSWER_GAP + ANSWER_HEIGHT)
            + 2 * PADDING);
  }

  void draw(
      final WaitingBattle battle, final Look look, final Rectangle bounds, final Point2D pointsAt) {
    if (look.scale() <= 0) {
      return;
    }
    final AffineTransform transform = g.getTransform();
    g.translate(bounds.getCenterX(), bounds.getCenterY());
    g.scale(look.scale(), look.scale());
    g.translate(-bounds.getCenterX(), -bounds.getCenterY());

    MapCardStyle.drawLeader(g, pointsAt, bounds);
    MapCardStyle.drawBox(g, bounds, battle.isReady() ? RISKY : STALE_TEXT);
    if (look.next()) {
      BattleCardDrawer.drawHighlight(g, bounds);
    }
    int y = bounds.y + PADDING;
    for (final Line line : lines(battle)) {
      y += line.gapAbove();
      int x = bounds.x + PADDING;
      for (final Piece piece : line.pieces()) {
        piece.painter().paint(x, y + line.height() / 2);
        x += piece.width();
      }
      y += line.height();
    }
    final Rectangle button =
        new Rectangle(
            bounds.x + PADDING,
            bounds.y + bounds.height - PADDING - ANSWER_HEIGHT,
            bounds.width - 2 * PADDING,
            ANSWER_HEIGHT);
    if (battle.isReady() && !battle.startedElsewhere()) {
      cardDrawer.drawControl(
          button, I18n.text("calc.WaitingBattleDrawer.fight"), GOOD, look.canStart());
    } else if (!battle.isReady()) {
      cardDrawer
          .text(waitsFor(battle), COUNT_FONT, RISKY)
          .painter()
          .paint(button.x, (int) button.getCenterY());
    }
    g.setTransform(transform);
  }

  private String waitsFor(final WaitingBattle battle) {
    return cardDrawer.shorten(
        I18n.text("calc.WaitingBattleDrawer.after", battle.foughtFirst().getName()),
        COUNT_FONT,
        MOST_UNITS_WIDTH);
  }

  private List<Line> lines(final WaitingBattle battle) {
    final List<Line> lines = new ArrayList<>();
    final String name =
        cardDrawer.shorten(battle.territory().getName(), HEADLINE_FONT, MOST_UNITS_WIDTH);
    lines.add(new Line(List.of(cardDrawer.text(name, HEADLINE_FONT, TEXT)), 0));
    if (battle.type() != BattleType.NORMAL) {
      lines.add(
          new Line(List.of(cardDrawer.text(battle.type().toDisplayText(), LABEL_FONT, TEXT)), 0));
    }
    addUnits(Side.OFFENSE, battle.attackers(), lines);
    addUnits(Side.DEFENSE, battle.defenders(), lines);
    if (battle.odds() != null) {
      final int width = cardDrawer.widestOdds(WIN);
      cardDrawer
          .odds(battle.odds(), WIN, battle.goodFor())
          .ifPresent(
              odds -> {
                lines.add(new Line(odds, 2 * ROW_GAP));
                // the button stays where it is when the odds are known
                lines.add(new Line(List.of(BattleCardDrawer.space(width)), 0));
              });
    }
    if (!battle.isReady()) {
      // the name of a territory can be wider than the units
      final int width = cardDrawer.text(waitsFor(battle), COUNT_FONT, RISKY).width();
      lines.add(new Line(List.of(BattleCardDrawer.space(width)), 0));
    }
    return lines;
  }

  private void addUnits(final Side side, final List<Unit> units, final List<Line> lines) {
    if (units.isEmpty()) {
      return;
    }
    final Map<UnitOwner, Integer> counts = new LinkedHashMap<>();
    units.forEach(unit -> counts.merge(new UnitOwner(unit), 1, Integer::sum));
    final Piece label = cardDrawer.sideLabel(BattleCardDrawer.sideName(side));
    List<Piece> row = new ArrayList<>(List.of(label));
    int rows = 1;
    for (final Map.Entry<UnitOwner, Integer> entry : counts.entrySet()) {
      final Piece picture =
          cardDrawer.withHint(
              cardDrawer.framedUnit(ImageKey.of(entry.getKey())),
              entry.getKey(),
              entry.getValue(),
              hints);
      final Piece count = cardDrawer.text("×" + entry.getValue(), COUNT_FONT, TEXT);
      final int width = picture.width() + 2 + count.width() + LABEL_GAP;
      if (new Line(row, 0).width() + width > MOST_UNITS_WIDTH) {
        if (rows == MOST_UNIT_ROWS) {
          row.add(cardDrawer.text("…", LABEL_FONT, TEXT));
          break;
        }
        lines.add(new Line(row, 2 * ROW_GAP));
        row = new ArrayList<>(List.of(BattleCardDrawer.space(label.width())));
        rows++;
      }
      row.add(picture);
      row.add(BattleCardDrawer.space(2));
      row.add(count);
      row.add(BattleCardDrawer.space(LABEL_GAP));
    }
    lines.add(new Line(row, 2 * ROW_GAP));
  }
}
