package games.strategy.triplea.ui.panels.map;

import games.strategy.engine.data.Territory;
import games.strategy.engine.framework.I18n;
import games.strategy.triplea.odds.calculator.BattleOddsOptions;
import games.strategy.triplea.odds.calculator.BattleOddsOptions.Option;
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
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Draws the battle odds cards in screen pixels so they stay readable at any zoom. Win, capture and
 * TUV are spelled out, TUV with ▲/▼, as well as colored, so the card reads without relying on
 * color. Below the headline, one short row per side gives the average units lost and surviving. The
 * small arrow at the end of the defender's row expands the card to show the battle options it
 * fights with.
 */
final class BattleOddsCardDrawer {
  /** {@code pushedIntoView} is how far the card was moved to keep it on screen. */
  record PlacedCard(
      Territory territory,
      Rectangle bounds,
      Point pushedIntoView,
      Rectangle expandArrow,
      List<OptionRow> optionRows) {

    Optional<Option> optionAt(final int x, final int y) {
      return optionRows.stream()
          .filter(row -> row.bounds().contains(x, y))
          .map(OptionRow::option)
          .findFirst();
    }
  }

  record OptionRow(Option option, Rectangle bounds) {}

  private record Segment(String text, Font font, Color color) {}

  private static final Font HEADLINE_FONT = new Font(Font.DIALOG, Font.BOLD, 13);
  private static final Font LABEL_FONT = new Font(Font.DIALOG, Font.PLAIN, 10);
  private static final Font COUNT_FONT = new Font(Font.DIALOG, Font.BOLD, 11);
  private static final Font GROUP_FONT = new Font(Font.DIALOG, Font.BOLD, 10);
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
  private static final int VIEW_MARGIN = 4;
  private static final int EXPAND_GAP = 8;
  private static final int EXPAND_ARROW_SIZE = 8;
  private static final int CHEVRON_WIDTH = 10;
  // the arrow is small, so the spot that expands the card is bigger than the arrow
  private static final int EXPAND_HIT_MARGIN = 5;
  private static final int CHECK_BOX_SIZE = 9;
  private static final int CHECK_BOX_GAP = 5;
  private static final int OPTION_ROW_GAP = 3;
  private static final int NUMBER_BOX_PADDING = 3;
  private static final int OPTION_INDENT = 6;
  private static final int CONTROL_GAP = 12;
  private static final int MENU_ARROW_SIZE = EXPAND_ARROW_SIZE - 2;
  private static final Color NUMBER_BOX_BACKGROUND = new Color(48, 48, 56);

  private BattleOddsCardDrawer() {}

  static List<PlacedCard> draw(
      final Graphics2D g,
      final Collection<BattleOddsCard> cards,
      final Function<Territory, Point2D> territoryCenterOnScreen,
      final Function<Territory, Point> draggedOffset,
      final Predicate<Territory> expanded,
      final Dimension viewport) {
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setRenderingHint(
        RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    g.setRenderingHint(
        RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    final List<PlacedCard> placed = new ArrayList<>();
    // read once a paint: each read of a saved setting goes to the preferences store
    final BattleOddsOptions defaults = BattleOddsOptions.defaults();
    for (final BattleOddsCard card : cards) {
      placed.add(
          new CardPainter(g, card, defaults, expanded.test(card.territory()), viewport)
              .paint(
                  territoryCenterOnScreen.apply(card.territory()),
                  draggedOffset.apply(card.territory())));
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
    private final BattleOddsOptions defaults;
    private final boolean expanded;
    private final Dimension viewport;
    private final FontMetrics headlineMetrics;
    private final FontMetrics labelMetrics;
    private final FontMetrics countMetrics;
    private final FontMetrics groupMetrics;
    private final int sideLabelWidth;

    CardPainter(
        final Graphics2D g,
        final BattleOddsCard card,
        final BattleOddsOptions defaults,
        final boolean expanded,
        final Dimension viewport) {
      this.viewport = viewport;
      this.g = g;
      this.card = card;
      this.defaults = defaults;
      this.expanded = expanded;
      headlineMetrics = g.getFontMetrics(HEADLINE_FONT);
      labelMetrics = g.getFontMetrics(LABEL_FONT);
      countMetrics = g.getFontMetrics(COUNT_FONT);
      groupMetrics = g.getFontMetrics(GROUP_FONT);
      sideLabelWidth =
          Math.max(
              labelMetrics.stringWidth(I18n.text("calc.BattleOddsCardDrawer.attacker")),
              labelMetrics.stringWidth(I18n.text("calc.BattleOddsCardDrawer.defender")));
    }

    PlacedCard paint(final Point2D center, final Point offset) {
      final List<Segment> headline = headline();
      final int headlineWidth = headline.stream().mapToInt(this::widthOf).sum();
      int width = headlineWidth;
      int height = headlineMetrics.getHeight();
      if (card.hasResult()) {
        width = Math.max(width, Math.max(rowWidth(card.attacker()), rowWidth(card.defender())));
        height += 2 + 2 * countMetrics.getHeight();
      }
      final List<Option> options = expanded ? shownOptions() : List.of();
      if (!options.isEmpty()) {
        height += 2 * OPTION_ROW_GAP + options.size() * optionRowHeight();
        height +=
            options.stream().map(BattleOddsCardDrawer::groupHeading).distinct().count()
                * groupHeadingHeight();
        for (final Option option : options) {
          width = Math.max(width, optionRowWidth(option));
        }
      }
      width = Math.max(width, arrowLineWidth(headlineWidth) + EXPAND_GAP + CHEVRON_WIDTH);
      width += 2 * PADDING;
      height += 2 * PADDING;
      final int wantedLeft = (int) center.getX() + GAP_FROM_CENTER + offset.x;
      final int wantedTop = (int) center.getY() - height / 2 + offset.y;
      final int left = keepInView(wantedLeft, width, viewport.width, center.getX());
      final int top = keepInView(wantedTop, height, viewport.height, center.getY());
      if (offset.x != 0 || offset.y != 0 || left != wantedLeft || top != wantedTop) {
        drawLeader(center, new Rectangle(left, top, width, height));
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
        y += 2 * countMetrics.getHeight();
      }
      final List<OptionRow> optionRows = new ArrayList<>();
      if (!options.isEmpty()) {
        y += OPTION_ROW_GAP;
        g.setColor(STALE_TEXT);
        g.setStroke(new BasicStroke(1f));
        g.drawLine(x, y, left + width - PADDING, y);
        y += OPTION_ROW_GAP;
        String heading = "";
        for (final Option option : options) {
          if (!groupHeading(option).equals(heading)) {
            heading = groupHeading(option);
            drawGroupHeading(heading, x, y);
            y += groupHeadingHeight();
          }
          drawOption(option, x, left + width - PADDING, y);
          optionRows.add(new OptionRow(option, new Rectangle(left, y, width, optionRowHeight())));
          y += optionRowHeight();
        }
      }
      final Rectangle expandArrow =
          drawExpandArrow(left + width - PADDING - CHEVRON_WIDTH, top + PADDING);
      return new PlacedCard(
          card.territory(),
          new Rectangle(left, top, width + 1, height + 1),
          new Point(left - wantedLeft, top - wantedTop),
          expandArrow,
          List.copyOf(optionRows));
    }

    // the defender's row, or the headline while there is no result yet
    private int arrowLineWidth(final int headlineWidth) {
      return card.hasResult() ? rowWidth(card.defender()) : headlineWidth;
    }

    /** Amber while the card fights with options other than the defaults. */
    private Rectangle drawExpandArrow(final int left, final int cardContentTop) {
      final int lineTop =
          card.hasResult()
              ? cardContentTop + headlineMetrics.getHeight() + 2 + countMetrics.getHeight()
              : cardContentTop;
      final int lineHeight =
          card.hasResult() ? countMetrics.getHeight() : headlineMetrics.getHeight();
      final double half = CHEVRON_WIDTH / 2.0;
      final double depth = half / 2;
      final double x = left + half;
      final double y = lineTop + lineHeight / 2.0;
      final Path2D chevron = new Path2D.Double();
      if (expanded) {
        chevron(chevron, x - half, y + depth, x, y - depth, x + half, y + depth);
      } else {
        chevron(chevron, x - half, y - depth, x, y + depth, x + half, y - depth);
      }
      g.setColor(card.options().equals(defaults) ? LABEL : RISKY);
      g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      g.draw(chevron);
      return new Rectangle(
          left - EXPAND_HIT_MARGIN, lineTop, CHEVRON_WIDTH + 2 * EXPAND_HIT_MARGIN, lineHeight);
    }

    private static void chevron(
        final Path2D path,
        final double x1,
        final double y1,
        final double tipX,
        final double tipY,
        final double x2,
        final double y2) {
      path.moveTo(x1, y1);
      path.lineTo(tipX, tipY);
      path.lineTo(x2, y2);
    }

    private List<Option> shownOptions() {
      return Arrays.stream(Option.values()).filter(card.shownOptions()::contains).toList();
    }

    private int optionRowHeight() {
      return Math.max(countMetrics.getHeight(), CHECK_BOX_SIZE + 4);
    }

    private int optionRowWidth(final Option option) {
      return OPTION_INDENT
          + labelMetrics.stringWidth(optionLabel(option))
          + CONTROL_GAP
          + controlWidth(option);
    }

    private int controlWidth(final Option option) {
      if (option.isCheckBox()) {
        return CHECK_BOX_SIZE + 1;
      }
      if (isNumberField(option)) {
        return numberBoxWidth();
      }
      return countMetrics.stringWidth(optionValue(option)) + CHECK_BOX_GAP + MENU_ARROW_SIZE;
    }

    private int groupHeadingHeight() {
      return groupMetrics.getHeight();
    }

    private void drawGroupHeading(final String heading, final int left, final int top) {
      g.setFont(GROUP_FONT);
      g.setColor(LABEL);
      g.drawString(heading, left, top + groupMetrics.getAscent());
    }

    /** The label on the left and every control lined up on the right edge. */
    private void drawOption(final Option option, final int left, final int right, final int top) {
      final int baseline =
          top + (optionRowHeight() - countMetrics.getHeight()) / 2 + countMetrics.getAscent();
      g.setFont(LABEL_FONT);
      g.setColor(option.isCheckBox() && isChecked(option) ? TEXT : LABEL);
      g.drawString(optionLabel(option), left + OPTION_INDENT, baseline);
      final int controlLeft = right - controlWidth(option);
      if (option.isCheckBox()) {
        drawCheckBox(option, controlLeft, top);
      } else if (isNumberField(option)) {
        drawNumberBox(option, controlLeft, top, baseline);
      } else {
        g.setFont(COUNT_FONT);
        g.setColor(isDefaultValue(option) ? LABEL : TEXT);
        g.drawString(optionValue(option), controlLeft, baseline);
        final int arrowLeft = right - MENU_ARROW_SIZE;
        final double midY = top + optionRowHeight() / 2.0;
        final Path2D arrow = new Path2D.Double();
        arrow.moveTo(arrowLeft, midY - 2);
        arrow.lineTo(arrowLeft + MENU_ARROW_SIZE, midY - 2);
        arrow.lineTo(arrowLeft + MENU_ARROW_SIZE / 2.0, midY + 2);
        arrow.closePath();
        g.setColor(LABEL);
        g.fill(arrow);
      }
    }

    private void drawCheckBox(final Option option, final int left, final int top) {
      final int boxTop = top + (optionRowHeight() - CHECK_BOX_SIZE) / 2;
      g.setColor(LABEL);
      g.setStroke(new BasicStroke(1f));
      g.drawRect(left, boxTop, CHECK_BOX_SIZE, CHECK_BOX_SIZE);
      if (isChecked(option)) {
        final Path2D tick = new Path2D.Double();
        tick.moveTo(left + 2, boxTop + CHECK_BOX_SIZE / 2.0);
        tick.lineTo(left + CHECK_BOX_SIZE / 2.5, boxTop + CHECK_BOX_SIZE - 2);
        tick.lineTo(left + CHECK_BOX_SIZE - 1.5, boxTop + 2);
        g.setColor(GOOD);
        g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(tick);
      }
    }

    private int numberBoxWidth() {
      return countMetrics.stringWidth("000") + 2 * NUMBER_BOX_PADDING;
    }

    /** Looks like the field it opens; empty means never. */
    private void drawNumberBox(
        final Option option, final int left, final int top, final int baseline) {
      final int threshold =
          option == Option.RETREAT_AFTER_ROUND
              ? card.options().retreatAfterRound()
              : card.options().retreatWhenUnitsLeft();
      final var box = new Rectangle(left, top + 1, numberBoxWidth(), optionRowHeight() - 2);
      g.setColor(NUMBER_BOX_BACKGROUND);
      g.fill(box);
      g.setColor(LABEL);
      g.setStroke(new BasicStroke(1f));
      g.draw(box);
      if (threshold != BattleOddsOptions.NEVER) {
        g.setFont(COUNT_FONT);
        g.setColor(TEXT);
        g.drawString(String.valueOf(threshold), left + NUMBER_BOX_PADDING, baseline);
      }
    }

    private boolean isChecked(final Option option) {
      return option == Option.RETREAT_WHEN_ONLY_AIR_LEFT
          ? card.options().retreatWhenOnlyAirLeft()
          : card.options().keepOneAttackingLandUnit();
    }

    private boolean isDefaultValue(final Option option) {
      return optionValue(option).equals(BattleOddsCardDrawer.optionValue(option, defaults));
    }

    private String optionValue(final Option option) {
      return BattleOddsCardDrawer.optionValue(option, card.options());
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

    /**
     * Slides a card back inside the view when its territory is on screen; cards of off-screen
     * territories stay off screen with them.
     */
    private static int keepInView(
        final int start, final int size, final int viewSize, final double territoryCenter) {
      if (territoryCenter < 0 || territoryCenter > viewSize) {
        return start;
      }
      return Math.clamp(start, VIEW_MARGIN, Math.max(VIEW_MARGIN, viewSize - size - VIEW_MARGIN));
    }

    /** Points from a moved card back to the territory it belongs to. */
    private void drawLeader(final Point2D center, final Rectangle cardBounds) {
      final double fromX = Math.clamp(center.getX(), cardBounds.getMinX(), cardBounds.getMaxX());
      final double fromY = Math.clamp(center.getY(), cardBounds.getMinY(), cardBounds.getMaxY());
      final double length = Math.hypot(center.getX() - fromX, center.getY() - fromY);
      if (length < ARROW_SIZE) {
        return;
      }
      final double ux = (center.getX() - fromX) / length;
      final double uy = (center.getY() - fromY) / length;
      final Path2D arrowHead = new Path2D.Double();
      arrowHead.moveTo(center.getX(), center.getY());
      arrowHead.lineTo(
          center.getX() - ARROW_SIZE * ux + ARROW_SIZE * 0.5 * uy,
          center.getY() - ARROW_SIZE * uy - ARROW_SIZE * 0.5 * ux);
      arrowHead.lineTo(
          center.getX() - ARROW_SIZE * ux - ARROW_SIZE * 0.5 * uy,
          center.getY() - ARROW_SIZE * uy + ARROW_SIZE * 0.5 * ux);
      arrowHead.closePath();
      final var line =
          new Line2D.Double(
              fromX, fromY, center.getX() - ARROW_SIZE * ux, center.getY() - ARROW_SIZE * uy);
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

  static String optionLabel(final Option option) {
    return switch (option) {
      case ATTACKER_LOSS_ORDER -> I18n.text("calc.BattleOddsCardDrawer.attackerLossOrder");
      case DEFENDER_LOSS_ORDER -> I18n.text("calc.BattleOddsCardDrawer.defenderLossOrder");
      case KEEP_ONE_ATTACKING_LAND_UNIT -> I18n.text("calc.BattleOddsCardDrawer.keepOneLandUnit");
      case RETREAT_AFTER_ROUND -> I18n.text("calc.BattleOddsCardDrawer.retreatAfterRound");
      case RETREAT_WHEN_UNITS_LEFT -> I18n.text("calc.BattleOddsCardDrawer.retreatWhenUnitsLeft");
      case RETREAT_WHEN_ONLY_AIR_LEFT ->
          I18n.text("calc.BattleOddsCardDrawer.retreatWhenOnlyAirLeft");
    };
  }

  static String optionValue(final Option option, final BattleOddsOptions options) {
    return switch (option) {
      case RETREAT_AFTER_ROUND -> thresholdText(options.retreatAfterRound());
      case RETREAT_WHEN_UNITS_LEFT -> thresholdText(options.retreatWhenUnitsLeft());
      case ATTACKER_LOSS_ORDER -> options.attackerLossOrder().text();
      case DEFENDER_LOSS_ORDER -> options.defenderLossOrder().text();
      default -> "";
    };
  }

  private static String groupHeading(final Option option) {
    return I18n.text(
        option.isRetreat()
            ? "calc.BattleOddsCardDrawer.retreatHeading"
            : "calc.BattleOddsCardDrawer.lossesHeading");
  }

  private static boolean isNumberField(final Option option) {
    return option == Option.RETREAT_AFTER_ROUND || option == Option.RETREAT_WHEN_UNITS_LEFT;
  }

  static String thresholdText(final int threshold) {
    return threshold == BattleOddsOptions.NEVER
        ? I18n.text("calc.BattleOddsCardDrawer.never")
        : String.valueOf(threshold);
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
