package games.strategy.triplea.ui.panels.map;

import static games.strategy.triplea.ui.panels.map.MapCardStyle.BAD;
import static games.strategy.triplea.ui.panels.map.MapCardStyle.COUNT_FONT;
import static games.strategy.triplea.ui.panels.map.MapCardStyle.DIVIDER;
import static games.strategy.triplea.ui.panels.map.MapCardStyle.GAP_FROM_CENTER;
import static games.strategy.triplea.ui.panels.map.MapCardStyle.GOOD;
import static games.strategy.triplea.ui.panels.map.MapCardStyle.HEADLINE_FONT;
import static games.strategy.triplea.ui.panels.map.MapCardStyle.LABEL;
import static games.strategy.triplea.ui.panels.map.MapCardStyle.LABEL_FONT;
import static games.strategy.triplea.ui.panels.map.MapCardStyle.LABEL_GAP;
import static games.strategy.triplea.ui.panels.map.MapCardStyle.PADDING;
import static games.strategy.triplea.ui.panels.map.MapCardStyle.RISKY;
import static games.strategy.triplea.ui.panels.map.MapCardStyle.SEPARATOR;
import static games.strategy.triplea.ui.panels.map.MapCardStyle.STALE_TEXT;
import static games.strategy.triplea.ui.panels.map.MapCardStyle.TEXT;
import static games.strategy.triplea.ui.panels.map.MapCardStyle.drawBox;
import static games.strategy.triplea.ui.panels.map.MapCardStyle.drawLeader;
import static games.strategy.triplea.ui.panels.map.MapCardStyle.formatTuv;
import static games.strategy.triplea.ui.panels.map.MapCardStyle.keepInView;

import games.strategy.engine.data.Territory;
import games.strategy.engine.framework.I18n;
import games.strategy.triplea.delegate.battle.BattleState;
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
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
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
 * color. Above that, one short row per side gives its TUV and power, and the average units lost and
 * surviving. A thin line keeps what is expected apart from what the sides have now. The gear at the
 * end of the defender's row expands the card to show the battle options it fights with.
 */
final class BattleOddsCardDrawer {
  /** {@code pushedIntoView} is how far the card was moved to keep it on screen. */
  record PlacedCard(
      Territory territory,
      Rectangle bounds,
      Point pushedIntoView,
      Rectangle gear,
      List<OptionRow> optionRows) {

    Optional<Option> optionAt(final int x, final int y) {
      return optionRows.stream()
          .filter(row -> row.bounds().contains(x, y))
          .map(OptionRow::option)
          .findFirst();
    }
  }

  record OptionRow(Option option, Rectangle bounds) {}

  record Segment(String text, Font font, Color color) {}

  private static final Font GROUP_FONT = new Font(Font.DIALOG, Font.BOLD, 10);
  private static final String HEADLINE_GAP = "   ";
  private static final int EXPAND_GAP = 8;
  // the gear is small, so the spot that expands the card is bigger than the gear
  private static final int GEAR_HIT_MARGIN = 4;
  private static final int CHECK_BOX_SIZE = 9;
  private static final int CHECK_BOX_GAP = 5;
  private static final int OPTION_ROW_GAP = 3;
  private static final int NUMBER_BOX_PADDING = 3;
  private static final int OPTION_INDENT = 6;
  private static final int CONTROL_GAP = 12;
  private static final int MENU_ARROW_SIZE = 6;
  private static final Color NUMBER_BOX_BACKGROUND = new Color(48, 48, 56);

  private BattleOddsCardDrawer() {}

  static List<PlacedCard> draw(
      final Graphics2D g,
      final Collection<BattleOddsCard> cards,
      final Function<Territory, Point2D> territoryCenterOnScreen,
      final Function<Territory, Point> draggedOffset,
      final Predicate<Territory> expanded,
      final Dimension viewport) {
    MapCardStyle.setRenderingHints(g);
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
      final List<Segment> headline =
          headline(card, I18n.text("calc.BattleOddsCardDrawer.win"), BattleState.Side.OFFENSE);
      final int headlineWidth = widthOf(headline);
      final int factsWidth = card.hasResult() ? factsWidth() : 0;
      int width = factsWidth + headlineWidth;
      int height = headlineMetrics.getHeight();
      if (card.hasResult()) {
        width = Math.max(width, Math.max(rowWidth(card.attacker()), rowWidth(card.defender())));
        height += 2 + 3 * countMetrics.getHeight();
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
      width = Math.max(width, gearLineWidth(headlineWidth) + EXPAND_GAP + CardGear.SIZE);
      width += 2 * PADDING;
      height += 2 * PADDING;
      final int wantedLeft = (int) center.getX() + GAP_FROM_CENTER + offset.x;
      final int wantedTop = (int) center.getY() - height / 2 + offset.y;
      final int left = keepInView(wantedLeft, width, viewport.width, center.getX());
      final int top = keepInView(wantedTop, height, viewport.height, center.getY());
      if (offset.x != 0 || offset.y != 0 || left != wantedLeft || top != wantedTop) {
        drawLeader(g, center, new Rectangle(left, top, width, height));
      }

      final Color accent = card.hasResult() ? chanceColor(card.attackerWinChance()) : STALE_TEXT;
      drawBox(g, new Rectangle(left, top, width, height), card.calculating() ? STALE_TEXT : accent);

      final int x = left + PADDING;
      int y = top + PADDING;
      if (card.hasResult()) {
        drawDivider(
            x + factsWidth - LABEL_GAP,
            y,
            3 * countMetrics.getHeight() + 2 + headlineMetrics.getHeight());
        g.setFont(COUNT_FONT);
        g.setColor(card.calculating() ? STALE_TEXT : LABEL);
        g.drawString(
            I18n.text("calc.BattleOddsCardDrawer.expected"),
            x + factsWidth,
            y + countMetrics.getAscent());
        y += countMetrics.getHeight();
        drawRow(
            I18n.text("calc.BattleOddsCardDrawer.attacker"),
            card.attacker(),
            x,
            y + countMetrics.getAscent());
        y += countMetrics.getHeight();
        drawRow(
            I18n.text("calc.BattleOddsCardDrawer.defender"),
            card.defender(),
            x,
            y + countMetrics.getAscent());
        y += countMetrics.getHeight() + 2;
      }
      final int baseline = y + headlineMetrics.getAscent();
      int segmentX = x + factsWidth;
      for (final Segment segment : headline) {
        g.setFont(segment.font());
        g.setColor(card.calculating() ? STALE_TEXT : segment.color());
        g.drawString(segment.text(), segmentX, baseline);
        segmentX += widthOf(segment);
      }
      y += headlineMetrics.getHeight();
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
      final Rectangle gear = drawGear(left + width - PADDING - CardGear.SIZE, top + PADDING);
      return new PlacedCard(
          card.territory(),
          new Rectangle(left, top, width + 1, height + 1),
          new Point(left - wantedLeft, top - wantedTop),
          gear,
          List.copyOf(optionRows));
    }

    // the defender's row, or the headline while there is no result yet
    private int gearLineWidth(final int headlineWidth) {
      return card.hasResult() ? rowWidth(card.defender()) : headlineWidth;
    }

    /** Amber while the card fights with options other than the defaults. */
    private Rectangle drawGear(final int left, final int cardContentTop) {
      final int lineTop =
          card.hasResult() ? cardContentTop + 2 * countMetrics.getHeight() : cardContentTop;
      final int lineHeight =
          card.hasResult() ? countMetrics.getHeight() : headlineMetrics.getHeight();
      g.setColor(card.options().equals(defaults) ? LABEL : RISKY);
      g.fill(CardGear.centeredAt(left + CardGear.SIZE / 2.0, lineTop + lineHeight / 2.0));
      return new Rectangle(
          left - GEAR_HIT_MARGIN, lineTop, CardGear.SIZE + 2 * GEAR_HIT_MARGIN, lineHeight);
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

    private int widthOf(final Segment segment) {
      return g.getFontMetrics(segment.font()).stringWidth(segment.text());
    }

    private int rowWidth(final Side side) {
      return factsWidth() + widthOf(expectedLosses(side));
    }

    private int widthOf(final List<Segment> segments) {
      return segments.stream().mapToInt(this::widthOf).sum();
    }

    /** Up to where the expected numbers start. */
    private int factsWidth() {
      return sideLabelWidth
          + LABEL_GAP
          + columnWidth(BattleOddsCardDrawer::tuv)
          + columnWidth(BattleOddsCardDrawer::power)
          + LABEL_GAP;
    }

    private int columnWidth(final Function<Side, List<Segment>> column) {
      return Math.max(
              widthOf(column.apply(card.attacker())), widthOf(column.apply(card.defender())))
          + LABEL_GAP;
    }

    private void drawDivider(final int x, final int top, final int height) {
      g.setColor(DIVIDER);
      g.fillRect(x, top, 1, height);
    }

    private void drawRow(final String label, final Side side, final int left, final int baseline) {
      g.setFont(LABEL_FONT);
      g.setColor(card.calculating() ? STALE_TEXT : LABEL);
      g.drawString(label, left, baseline);
      final int tuvLeft = left + sideLabelWidth + LABEL_GAP;
      drawSegments(tuv(side), tuvLeft, baseline);
      drawSegments(power(side), tuvLeft + columnWidth(BattleOddsCardDrawer::tuv), baseline);
      drawSegments(expectedLosses(side), left + factsWidth(), baseline);
    }

    private void drawSegments(final List<Segment> segments, final int left, final int baseline) {
      int x = left;
      for (final Segment segment : segments) {
        g.setFont(segment.font());
        g.setColor(card.calculating() ? STALE_TEXT : segment.color());
        g.drawString(segment.text(), x, baseline);
        x += widthOf(segment);
      }
    }
  }

  private static List<Segment> tuv(final Side side) {
    return labeled("calc.BattleOddsCardDrawer.tuv", side.tuv());
  }

  private static List<Segment> power(final Side side) {
    return labeled("calc.BattleCardDrawer.power", side.power());
  }

  private static List<Segment> labeled(final String label, final int number) {
    return List.of(
        new Segment(I18n.text(label) + " ", LABEL_FONT, LABEL),
        new Segment(String.valueOf(number), COUNT_FONT, TEXT));
  }

  /** How many units a side loses and keeps on average. */
  static List<Segment> expectedLosses(final Side side) {
    // from the shown survivors, so lost and survive always add up to the units fighting
    final double surviving = Math.round(side.surviving() * 10) / 10.0;
    return List.of(
        new Segment(
            I18n.text("calc.BattleOddsCardDrawer.lost", formatCount(side.fighting() - surviving)),
            COUNT_FONT,
            BAD),
        new Segment(SEPARATOR, LABEL_FONT, LABEL),
        new Segment(
            I18n.text("calc.BattleOddsCardDrawer.surviving", formatCount(surviving)),
            COUNT_FONT,
            TEXT));
  }

  /**
   * The attacker's chances to win and capture, and their TUV swing.
   *
   * @param side whose good news is green
   */
  static List<Segment> headline(
      final BattleOddsCard card, final String winLabel, final BattleState.Side side) {
    if (!card.hasResult()) {
      return List.of(
          new Segment(
              I18n.text("calc.BattleOddsCardDrawer.calculating"), HEADLINE_FONT, STALE_TEXT));
    }
    final List<Segment> segments = new ArrayList<>(chances(card, winLabel, side));
    segments.add(
        new Segment(
            HEADLINE_GAP + I18n.text("actions.BattleDisplay.tuvSwing") + " ", LABEL_FONT, LABEL));
    segments.add(
        new Segment(
            formatTuv(card.tuvSwing()),
            HEADLINE_FONT,
            card.tuvSwing() >= 0 == (side == BattleState.Side.OFFENSE) ? GOOD : BAD));
    return segments;
  }

  /** The headline without the TUV swing. */
  static List<Segment> chances(
      final BattleOddsCard card, final String winLabel, final BattleState.Side side) {
    final List<Segment> segments = new ArrayList<>();
    segments.add(new Segment(winLabel + " ", LABEL_FONT, LABEL));
    segments.add(
        new Segment(
            formatPercent(card.attackerWinChance()),
            HEADLINE_FONT,
            chanceColor(card.attackerWinChance(), side)));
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
              chanceColor(card.captureChance(), side)));
    }
    return segments;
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

  static String groupHeading(final Option option) {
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

  private static Color chanceColor(final double attackersChance, final BattleState.Side side) {
    return chanceColor(side == BattleState.Side.OFFENSE ? attackersChance : 1 - attackersChance);
  }

  private static Color chanceColor(final double chance) {
    if (chance >= 0.7) {
      return GOOD;
    }
    return chance >= 0.4 ? RISKY : BAD;
  }
}
