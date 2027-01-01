package games.strategy.triplea.ui.panels.map;

import games.strategy.engine.data.Territory;
import games.strategy.engine.framework.I18n;
import games.strategy.triplea.ui.panels.map.BattleOddsCard.Side;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;

/**
 * Draws the battle odds cards in screen pixels so they stay readable at any zoom. Win, capture and
 * TUV are spelled out, TUV with ▲/▼, as well as colored, so the card reads without relying on
 * color. Below the headline, one short row per side gives the average units lost and surviving.
 */
final class BattleOddsCardDrawer {
  /**
   * {@code pushedIntoView} is how far the card was moved to keep it on screen, or to a spot where
   * it hides no units.
   */
  record PlacedCard(Territory territory, Rectangle bounds, Point pushedIntoView) {}

  private record Segment(String text, Font font, Color color) {}

  private static final Font HEADLINE_FONT = new Font(Font.DIALOG, Font.BOLD, 13);
  private static final Font LABEL_FONT = new Font(Font.DIALOG, Font.PLAIN, 10);
  private static final Font COUNT_FONT = new Font(Font.DIALOG, Font.BOLD, 11);
  private static final Color BACKGROUND = new Color(22, 22, 26, 225);
  private static final Color TEXT = new Color(240, 240, 240);
  private static final Color LABEL = new Color(175, 175, 175);
  private static final Color STALE_TEXT = new Color(150, 150, 150);
  private static final Color GOOD = new Color(110, 215, 110);
  private static final Color RISKY = new Color(245, 195, 70);
  private static final Color BAD = new Color(245, 105, 95);
  private static final int PADDING = 6;
  private static final int GAP_FROM_CENTER = 22;
  private static final int LABEL_GAP = 8;
  private static final String SEPARATOR = " · ";
  private static final String HEADLINE_GAP = "   ";
  private static final int ARROW_SIZE = 9;

  private BattleOddsCardDrawer() {}

  static List<PlacedCard> draw(
      final Graphics2D g,
      final Collection<BattleOddsCard> cards,
      final Function<Territory, BattleOddsCardPlacer.Site> siteOnMap,
      final Function<Territory, Point2D> territoryCenterOnScreen,
      final Function<Territory, Point> draggedOffset,
      final Dimension viewport) {
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setRenderingHint(
        RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    g.setRenderingHint(
        RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    final List<PlacedCard> placed = new ArrayList<>();
    final List<Rectangle> cardsOnScreen = new ArrayList<>();
    for (final BattleOddsCard card : cards) {
      placed.add(
          new CardPainter(g, card, viewport)
              .paint(
                  siteOnMap.apply(card.territory()),
                  territoryCenterOnScreen.apply(card.territory()),
                  draggedOffset.apply(card.territory()),
                  cardsOnScreen));
    }
    return placed;
  }

  static Optional<PlacedCard> cardAt(final List<PlacedCard> placed, final int x, final int y) {
    // last drawn is on top
    for (int i = placed.size() - 1; i >= 0; i--) {
      if (placed.get(i).bounds().contains(x, y)) {
        return Optional.of(placed.get(i));
      }
    }
    return Optional.empty();
  }

  private static final class CardPainter {
    private final Graphics2D g;
    private final BattleOddsCard card;
    private final Dimension viewport;
    private final FontMetrics headlineMetrics;
    private final FontMetrics labelMetrics;
    private final FontMetrics countMetrics;
    private final int sideLabelWidth;

    CardPainter(final Graphics2D g, final BattleOddsCard card, final Dimension viewport) {
      this.viewport = viewport;
      this.g = g;
      this.card = card;
      headlineMetrics = g.getFontMetrics(HEADLINE_FONT);
      labelMetrics = g.getFontMetrics(LABEL_FONT);
      countMetrics = g.getFontMetrics(COUNT_FONT);
      sideLabelWidth =
          Math.max(
              labelMetrics.stringWidth(I18n.text("calc.BattleOddsCardDrawer.attacker")),
              labelMetrics.stringWidth(I18n.text("calc.BattleOddsCardDrawer.defender")));
    }

    PlacedCard paint(
        final BattleOddsCardPlacer.Site site,
        final Point2D center,
        final Point offset,
        final List<Rectangle> cardsOnScreen) {
      final List<Segment> headline = headline();
      int width = headline.stream().mapToInt(this::widthOf).sum();
      int height = headlineMetrics.getHeight();
      if (card.hasResult()) {
        width = Math.max(width, Math.max(rowWidth(card.attacker()), rowWidth(card.defender())));
        height += 2 + 2 * countMetrics.getHeight();
      }
      width += 2 * PADDING;
      height += 2 * PADDING;
      final Dimension size = new Dimension(width, height);
      final int wantedLeft = (int) center.getX() + GAP_FROM_CENTER + offset.x;
      final int wantedTop = (int) center.getY() - height / 2 + offset.y;
      final boolean dragged = offset.x != 0 || offset.y != 0;
      // from the map to the screen
      final int dx = (int) Math.round(center.getX() - site.center().getX());
      final int dy = (int) Math.round(center.getY() - site.center().getY());
      final Rectangle view = new Rectangle(-dx, -dy, viewport.width, viewport.height);
      final Rectangle onMap;
      if (dragged) {
        final Point wanted = new Point(wantedLeft - dx, wantedTop - dy);
        onMap =
            new Rectangle(BattleOddsCardPlacer.keepInView(wanted, size, view, site.center()), size);
      } else {
        // on a map that repeats, cards side by side on screen can be a whole map apart
        final List<Rectangle> otherCards =
            cardsOnScreen.stream()
                .map(other -> new Rectangle(other.x - dx, other.y - dy, other.width, other.height))
                .toList();
        onMap = new Rectangle(BattleOddsCardPlacer.place(size, site, otherCards, view), size);
        // not for a dragged card, or the others would dodge it
        cardsOnScreen.add(new Rectangle(onMap.x + dx, onMap.y + dy, width, height));
      }
      final int left = onMap.x + dx;
      final int top = onMap.y + dy;
      if (dragged || !site.outline().contains(onMap)) {
        final Rectangle battle = new Rectangle(site.battle());
        battle.translate(dx, dy);
        drawLeader(battle, new Rectangle(left, top, width, height));
      }

      final Color accent = card.hasResult() ? chanceColor(card.attackerWinChance()) : STALE_TEXT;
      final var shape = new RoundRectangle2D.Double(left, top, width, height, 10, 10);
      g.setColor(BACKGROUND);
      g.fill(shape);
      g.setStroke(new BasicStroke(2f));
      g.setColor(card.calculating() ? STALE_TEXT : accent);
      g.draw(shape);

      final int x = left + PADDING;
      int y = top + PADDING;
      final int baseline = y + headlineMetrics.getAscent();
      int segmentX = x;
      for (final Segment segment : headline) {
        g.setFont(segment.font());
        g.setColor(card.calculating() ? STALE_TEXT : segment.color());
        g.drawString(segment.text(), segmentX, baseline);
        segmentX += widthOf(segment);
      }
      y += headlineMetrics.getHeight();
      if (card.hasResult()) {
        y += 2;
        drawRow(
            I18n.text("calc.BattleOddsCardDrawer.attacker"),
            card.attacker(),
            x,
            y + countMetrics.getAscent());
        drawRow(
            I18n.text("calc.BattleOddsCardDrawer.defender"),
            card.defender(),
            x,
            y + countMetrics.getHeight() + countMetrics.getAscent());
      }
      return new PlacedCard(
          card.territory(),
          new Rectangle(left, top, width + 1, height + 1),
          new Point(left - wantedLeft, top - wantedTop));
    }

    private List<Segment> headline() {
      if (!card.hasResult()) {
        return List.of(
            new Segment(
                I18n.text("calc.BattleOddsCardDrawer.calculating"), HEADLINE_FONT, STALE_TEXT));
      }
      final List<Segment> segments = new ArrayList<>();
      segments.add(
          new Segment(I18n.text("calc.BattleOddsCardDrawer.win") + " ", LABEL_FONT, LABEL));
      segments.add(
          new Segment(
              formatPercent(card.attackerWinChance()),
              HEADLINE_FONT,
              chanceColor(card.attackerWinChance())));
      if (card.hasCaptureChance()) {
        segments.add(
            new Segment(
                HEADLINE_GAP + I18n.text("calc.BattleOddsCardDrawer.capture") + " ",
                LABEL_FONT,
                LABEL));
        segments.add(
            new Segment(
                formatPercent(card.captureChance()),
                HEADLINE_FONT,
                chanceColor(card.captureChance())));
      }
      segments.add(
          new Segment(
              HEADLINE_GAP + I18n.text("calc.BattleOddsCardDrawer.tuv") + " ", LABEL_FONT, LABEL));
      segments.add(
          new Segment(
              formatTuv(card.tuvSwing()), HEADLINE_FONT, card.tuvSwing() >= 0 ? GOOD : BAD));
      return segments;
    }

    private int widthOf(final Segment segment) {
      return g.getFontMetrics(segment.font()).stringWidth(segment.text());
    }

    /** Points from a card to the edge of the units it belongs to, unless it is right there. */
    private void drawLeader(final Rectangle battle, final Rectangle cardBounds) {
      final double fromX =
          Math.clamp(battle.getCenterX(), cardBounds.getMinX(), cardBounds.getMaxX());
      final double fromY =
          Math.clamp(battle.getCenterY(), cardBounds.getMinY(), cardBounds.getMaxY());
      final Point2D tip =
          new Point2D.Double(
              Math.clamp(fromX, battle.getMinX(), battle.getMaxX()),
              Math.clamp(fromY, battle.getMinY(), battle.getMaxY()));
      final double length = tip.distance(fromX, fromY);
      if (length < ARROW_SIZE) {
        return;
      }
      final double ux = (tip.getX() - fromX) / length;
      final double uy = (tip.getY() - fromY) / length;
      final Path2D arrowHead = new Path2D.Double();
      arrowHead.moveTo(tip.getX(), tip.getY());
      arrowHead.lineTo(
          tip.getX() - ARROW_SIZE * ux + ARROW_SIZE * 0.5 * uy,
          tip.getY() - ARROW_SIZE * uy - ARROW_SIZE * 0.5 * ux);
      arrowHead.lineTo(
          tip.getX() - ARROW_SIZE * ux - ARROW_SIZE * 0.5 * uy,
          tip.getY() - ARROW_SIZE * uy + ARROW_SIZE * 0.5 * ux);
      arrowHead.closePath();
      final var line =
          new Line2D.Double(
              fromX, fromY, tip.getX() - ARROW_SIZE * ux, tip.getY() - ARROW_SIZE * uy);
      // dark outline first so the leader shows on light and dark map colors
      g.setColor(BACKGROUND);
      g.setStroke(new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      g.draw(line);
      g.draw(arrowHead);
      g.setColor(TEXT);
      g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      g.draw(line);
      g.fill(arrowHead);
    }

    private int rowWidth(final Side side) {
      return sideLabelWidth
          + LABEL_GAP
          + countMetrics.stringWidth(lost(side))
          + labelMetrics.stringWidth(SEPARATOR)
          + countMetrics.stringWidth(surviving(side));
    }

    private void drawRow(final String label, final Side side, final int left, final int baseline) {
      int x = left;
      g.setFont(LABEL_FONT);
      g.setColor(card.calculating() ? STALE_TEXT : LABEL);
      g.drawString(label, x, baseline);
      x += sideLabelWidth + LABEL_GAP;
      g.setFont(COUNT_FONT);
      g.setColor(card.calculating() ? STALE_TEXT : BAD);
      g.drawString(lost(side), x, baseline);
      x += countMetrics.stringWidth(lost(side));
      g.setFont(LABEL_FONT);
      g.setColor(card.calculating() ? STALE_TEXT : LABEL);
      g.drawString(SEPARATOR, x, baseline);
      x += labelMetrics.stringWidth(SEPARATOR);
      g.setFont(COUNT_FONT);
      g.setColor(card.calculating() ? STALE_TEXT : TEXT);
      g.drawString(surviving(side), x, baseline);
    }

    private static String lost(final Side side) {
      // from the shown survivors, so lost and survive always add up to the units fighting
      return I18n.text(
          "calc.BattleOddsCardDrawer.lost", formatCount(side.fighting() - shownSurviving(side)));
    }

    private static String surviving(final Side side) {
      return I18n.text("calc.BattleOddsCardDrawer.surviving", formatCount(shownSurviving(side)));
    }

    private static double shownSurviving(final Side side) {
      return Math.round(side.surviving() * 10) / 10.0;
    }
  }

  private static String formatCount(final double units) {
    return String.format(Locale.ROOT, "%.1f", units);
  }

  private static String formatPercent(final double chance) {
    return String.format(Locale.ROOT, "%.0f%%", chance * 100);
  }

  private static String formatTuv(final double swing) {
    return String.format(Locale.ROOT, "%s %+.0f", swing >= 0 ? "▲" : "▼", swing);
  }

  private static Color chanceColor(final double chance) {
    if (chance >= 0.7) {
      return GOOD;
    }
    return chance >= 0.4 ? RISKY : BAD;
  }
}
