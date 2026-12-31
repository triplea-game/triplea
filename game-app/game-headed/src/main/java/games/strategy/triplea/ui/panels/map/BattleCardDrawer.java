package games.strategy.triplea.ui.panels.map;

import static games.strategy.triplea.ui.panels.map.MapCardStyle.BAD;
import static games.strategy.triplea.ui.panels.map.MapCardStyle.COUNT_FONT;
import static games.strategy.triplea.ui.panels.map.MapCardStyle.DIVIDER;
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
import static games.strategy.triplea.ui.panels.map.MapCardStyle.VIEW_MARGIN;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.framework.I18n;
import games.strategy.triplea.delegate.Die;
import games.strategy.triplea.delegate.Die.DieType;
import games.strategy.triplea.delegate.battle.BattleState.Side;
import games.strategy.triplea.image.UnitImageFactory.ImageKey;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.ui.MapUnitTooltipManager;
import games.strategy.triplea.ui.UiContext;
import games.strategy.triplea.ui.panels.map.BattleCard.DiceRow;
import games.strategy.triplea.ui.panels.map.BattleCard.LargestRoll;
import games.strategy.triplea.ui.panels.map.BattleCard.Phase;
import games.strategy.triplea.ui.panels.map.BattleCard.Phase.Kind;
import games.strategy.triplea.ui.panels.map.BattleCard.Roll;
import games.strategy.triplea.ui.panels.map.BattleCard.Support;
import games.strategy.triplea.ui.panels.map.BattleCard.UnitStrength;
import games.strategy.triplea.ui.panels.map.BattleCardSpot.Fight;
import games.strategy.triplea.ui.panels.map.BattleQuestion.Answer;
import games.strategy.triplea.ui.panels.map.BattleQuestion.AnswerKind;
import games.strategy.triplea.ui.panels.map.LossSelection.RowSupport;
import games.strategy.triplea.util.UnitCategory;
import games.strategy.triplea.util.UnitOwner;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.geom.QuadCurve2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.IntSummaryStatistics;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.swing.ImageIcon;
import javax.swing.JLabel;

/**
 * Draws the cards of running battles in screen pixels, in the look of the battle odds cards. The
 * round, the TUV swing and both sides stay in place while the battle plays; dice, messages and
 * questions go below.
 */
final class BattleCardDrawer {
  /** The game's usual text about a unit, in HTML without the tag around it. */
  interface UnitTooltip {
    String getText(UnitType type, GamePlayer owner, int count);
  }

  /** Where to find what the map being played has for its dice and units. */
  record Pictures(
      BiFunction<Integer, DieType, Image> die,
      BiPredicate<Integer, DieType> dieDrawnAsLines,
      Function<ImageKey, Image> unit,
      Function<String, Image> flag,
      UnitTooltip unitTooltip) {
    static Pictures of(final UiContext uiContext, final GameData data) {
      return new Pictures(
          (value, type) ->
              ((ImageIcon) uiContext.getDiceImageFactory().getDieIcon(value, type)).getImage(),
          (value, type) -> uiContext.getDiceImageFactory().isDrawnAsLines(value, type),
          unit -> uiContext.getUnitImageFactory().getImage(orUndamaged(unit, uiContext)),
          player ->
              uiContext
                  .getFlagImageFactory()
                  .getSmallFlag(data.getPlayerList().getPlayerId(player)),
          (type, owner, count) ->
              MapUnitTooltipManager.getTooltipTextForUnit(type, owner, count, uiContext));
    }

    /** Not every map has pictures of damaged units. */
    private static ImageKey orUndamaged(final ImageKey unit, final UiContext uiContext) {
      return uiContext.getUnitImageFactory().hasImage(unit)
          ? unit
          : ImageKey.builder()
              .type(unit.getType())
              .player(unit.getPlayer())
              .disabled(unit.isDisabled())
              .build();
    }
  }

  /** {@code key} is equal for the same button when the card is drawn again. */
  record CardButton(Rectangle bounds, Object key, Runnable action) {}

  /** Tells more about the picture that the mouse is on. */
  record Hint(Rectangle bounds, Supplier<String> html, Optional<Runnable> picture) {
    Hint(final Rectangle bounds, final Supplier<String> html) {
      this(bounds, html, Optional.empty());
    }
  }

  /** A list of units that only shows some of its lines. */
  record ScrolledLosses(LossSelection losses, int lastFirstLine) {
    void scroll(final int lines) {
      final int firstLineShown = Math.min(losses.getFirstLine(), lastFirstLine);
      losses.setFirstLine(Math.clamp((long) firstLineShown + lines, 0, lastFirstLine));
    }
  }

  /** Places on the card for the mouse. */
  record PlacedCard(
      BattleCard card,
      Rectangle bounds,
      Rectangle back,
      Rectangle forward,
      List<CardButton> buttons,
      List<Hint> hints,
      List<ScrolledLosses> scrolledLosses) {}

  record LossButton(BattleQuestion question, int row, boolean more) {}

  private record DestinationButton(BattleQuestion question) {}

  /** Decides something in the battle; {@code answer} is what tells it from the others. */
  record AnswerButton(Object answer) {}

  record FoldButton(BattleCard card) {}

  record CloseButton(BattleCard card) {}

  record OptionsButton(BattleCard card) {}

  record NewestButton(BattleCard card) {}

  record OldestButton(BattleCard card) {}

  record ListedBattle(BattleCard card) {}

  record ScrollButton(BattleQuestion question, boolean down) {}

  private static final String TUV_LEFT = "calc.BattleOddsCardDrawer.tuv";
  private static final String POWER_LEFT = "calc.BattleCardDrawer.power";
  private static final String ATTACKER_WINS = "calc.BattleOddsCardDrawer.win";
  private static final BattleOddsCard WIDEST_ODDS =
      new BattleOddsCard(
          null,
          1,
          1,
          new BattleOddsCard.Side(0, 0, 0, 0),
          new BattleOddsCard.Side(0, 0, 0, 0),
          -100,
          false,
          null,
          Set.of());
  private static final Font HINT_FONT = COUNT_FONT.deriveFont(Font.PLAIN);
  private static final Color DIE_BACKGROUND = new Color(240, 240, 240);
  private static final Color BAR_BACKGROUND = new Color(70, 70, 78);
  private static final Color HIDDEN = new Color(0, true);
  private static final Color BUTTON = new Color(84, 84, 96);
  private static final int FEW_DICE = 8;
  private static final int DIE_SIZE = 25;
  private static final int SMALL_DIE_SIZE = 20;
  private static final int DIE_GAP = 2;
  private static final int SPIN_FRAME_MS = 35;
  private static final double REAL_FACE_FROM = 0.55;
  private static final double SIZE_AT_START = 0.35;
  private static final int BAR_WIDTH = 60;
  private static final int BAR_HEIGHT = 6;
  private static final int WIDEST_FLAG = 26;
  static final int UNIT_LINE_GAP = 2;
  private static final int NUMBER_DIE_SIZE = 16;
  private static final int NUMBER_WIDTH = NUMBER_DIE_SIZE + 6;
  private static final int BOX_DIE_SIZE = 12;
  private static final int BOX_PADDING = 5;
  private static final int BOX_TOP_PADDING = BOX_DIE_SIZE / 2;
  private static final int BOX_GAP = 6;
  private static final Color BOX_BORDER = new Color(150, 145, 140);
  private static final int HINT_GAP = 6;
  static final int ROW_GAP = 3;
  private static final int DIVIDED_GAP = 11;
  private static final int DIVIDER_INSET = 14;
  private static final int CHEVRON_WIDTH = 10;
  private static final int WIDEST_CARD = 490;
  private static final int FAR_FROM_FIGHT = 70;
  private static final int MAX_LINE_WIDTH = WIDEST_CARD - 2 * PADDING;
  private static final int BUTTON_WIDTH = 24;
  private static final int BADGE_PADDING = 4;
  private static final double BADGE_OPACITY = 0.8;
  private static final int BUTTON_GAP = 3;
  private static final int FOLD_BUTTON_HEIGHT = 16;
  private static final Color CONTROL = new Color(48, 48, 56);
  private static final Color UNIT_BACKGROUND = new Color(139, 153, 159);
  private static final Color BOOST = new Color(110, 220, 110);
  private static final Color BOOST_LOST = new Color(245, 195, 70);
  private static final Font BOOST_FONT = COUNT_FONT.deriveFont(10f);
  private static final int BOOST_ARROW = 8;
  private static final Color RETREAT_ARROW = new Color(245, 195, 70);
  private static final double DISABLED_OPACITY = 0.35;
  private static final int LOSS_BUTTON_WIDTH = 28;
  private static final int LOSS_BUTTON_HEIGHT = 21;
  private static final int PICKED_WIDTH = 28;
  private static final int COLUMN_GAP = 18;
  private static final int ROWS_FOR_TWO_COLUMNS = 5;
  private static final int SCROLL_BAR_WIDTH = 4;
  static final int ANSWER_HEIGHT = 26;
  static final int ANSWER_GAP = 5;
  private static final int LEAST_MAIN_ANSWER_WIDTH = 100;
  private static final int GEAR_WIDTH = 26;
  private static final int LEAST_NAME_WIDTH = 30;
  private static final int LISTED_NAME_WIDTH = 130;
  private static final int LEAVING_GAP = 16;
  // longer texts are cut off when the rest of the card doesn't need more room
  private static final int LEAST_LEAVING_WIDTH = 130;
  private static final int LEAST_QUESTION_WIDTH = 130;

  private final Graphics2D g;
  private final Pictures pictures;
  private final int diceSides;
  private final Dimension viewport;
  private final long now;
  private final boolean showTuv = ClientSetting.showBattleTuv.getValueOrThrow();
  private final boolean showDice = ClientSetting.showBattleCardDice.getValueOrThrow();
  private final boolean showBoosts = ClientSetting.showBattleBoosts.getValueOrThrow();
  private final boolean showExpectedHits = ClientSetting.showExpectedHits.getValueOrThrow();
  private final boolean unitsInRows = ClientSetting.battleUnitsInRows.getValueOrThrow();
  private final int unitSize = ClientSetting.battleCardUnitSize.getValueOrThrow();
  private final BiConsumer<BattleQuestion, Rectangle> chooseDestination;
  private final BiConsumer<BattleCard, Rectangle> chooseFightOptions;

  /**
   * @param chooseDestination opens the list of places to retreat to below the given button
   * @param chooseFightOptions opens the options to fight to the end below the given button
   */
  BattleCardDrawer(
      final Graphics2D g,
      final Pictures pictures,
      final int diceSides,
      final Dimension viewport,
      final long now,
      final BiConsumer<BattleQuestion, Rectangle> chooseDestination,
      final BiConsumer<BattleCard, Rectangle> chooseFightOptions) {
    this.chooseDestination = chooseDestination;
    this.chooseFightOptions = chooseFightOptions;
    this.g = g;
    this.pictures = pictures;
    this.diceSides = diceSides;
    this.viewport = viewport;
    this.now = now;
    MapCardStyle.setRenderingHints(g);
  }

  /** Something on one line of the card, drawn from its left edge and centered on the line. */
  record Piece(int width, int height, Painter painter) {}

  interface Painter {
    void paint(int left, int middle);
  }

  /** A {@code divided} line has a thin line in the gap above it. */
  record Line(List<Piece> pieces, int gapAbove, boolean divided) {
    Line(final List<Piece> pieces, final int gapAbove) {
      this(pieces, gapAbove, false);
    }

    int width() {
      return pieces.stream().mapToInt(Piece::width).sum();
    }

    int height() {
      return pieces.stream().mapToInt(Piece::height).max().orElse(0);
    }
  }

  /**
   * Draws the card at its spot.
   *
   * @param territoryOnScreen gives the point to retreat to
   */
  PlacedCard draw(
      final BattleCard card,
      final Fight fightOnScreen,
      final BattleCardSpot spot,
      final Function<Territory, Point2D> territoryOnScreen) {
    final Rectangle2D fight = fightOnScreen.bounds();
    final PlacedCard placed = notPlacedYet(card);
    final List<Line> sideRows = sideRows(card);
    final List<Line> header = header(card);
    final List<Line> result = resultLines(card);
    final Rectangle row =
        card.isOpenedAgain() ? placeRow(result, fightOnScreen, spot) : new Rectangle();
    final int headerHeight = header.stream().mapToInt(Line::height).sum() + ROW_GAP;
    final int headerWidth =
        header.stream().mapToInt(Line::width).max().orElseThrow() + 2 * besideHeader(card);
    final List<Line> lines = new ArrayList<>(sideRows);
    card.shownRoll().ifPresent(roll -> addRoll(card, roll, placed, lines));
    message(card, placed).ifPresent(lines::add);
    openingOddsLine(card).ifPresent(lines::add);
    final int heightWithoutQuestion = 2 * PADDING + headerHeight + heightOf(lines);
    card.getShownQuestion()
        .ifPresent(
            question ->
                addQuestion(
                    card, question, placed, viewport.height - heightWithoutQuestion, lines));
    if (isFightingLineShown(card)) {
      lines.add(fightingToTheEndLine(card, placed));
    }

    final int sideRowsHeight = sideRows.stream().mapToInt(Line::height).sum();
    final int neededWidth =
        2 * PADDING
            + Math.max(headerWidth, lines.stream().mapToInt(Line::width).max().orElseThrow());
    final int neededHeight = 2 * PADDING + headerHeight + heightOf(lines);
    final Dimension steadySize =
        spot.keepSize(
            new Dimension(neededWidth, neededHeight),
            viewport,
            List.of(showDice, unitsInRows, showExpectedHits, unitSize),
            () -> largestInBattle(card, 2 * PADDING + headerHeight + sideRowsHeight));
    final Dimension size =
        card.isOpenedAgain()
            ? new Dimension(
                steadySize.width,
                Math.max(
                    neededHeight,
                    Math.min(steadySize.height, viewport.height - 2 * VIEW_MARGIN - row.height)))
            : steadySize;
    final List<Line> units =
        card.isAtOpening() && !card.isBombingRaid()
            ? unitsAtOpening(card, placed, size.width - 2 * PADDING, size.height - neededHeight)
            : List.of();
    final int spare = size.height - neededHeight - heightOf(units);
    lines.addAll(lines.size() - linesAtBottom(card), units);
    lines.add(lines.size() - linesAtBottom(card), new Line(List.of(), spare));
    placed
        .bounds()
        .setBounds(
            card.isOpenedAgain()
                ? spot.placeAround(
                    row, new Dimension(size.width, size.height + row.height), viewport)
                : spot.place(
                    size,
                    PADDING + (headerHeight + sideRowsHeight) / 2,
                    fightOnScreen,
                    anchor(card, fight),
                    wanted -> keepInView(card, wanted, fight)));

    final Composite composite = g.getComposite();
    g.setComposite(opacity(card.opacity(now)));
    if (!card.isHeld()) {
      card.getOpenQuestion()
          .flatMap(BattleQuestion::getDestination)
          .filter(destination -> !destination.equals(card.getTerritory()))
          .ifPresent(destination -> drawRetreatArrow(fight, territoryOnScreen.apply(destination)));
    }
    MapCardStyle.drawLeader(g, fightOnScreen.arrowTarget(), placed.bounds());
    MapCardStyle.drawBox(g, placed.bounds(), borderColor(card));
    final int firstPiece = placed.bounds().x + PADDING;
    int y = placed.bounds().y + PADDING;
    if (card.isOpenedAgain()) {
      final boolean rowAtBottom = row.y > placed.bounds().y;
      drawRow(row, result, !rowAtBottom);
      placed.buttons().add(new CardButton(row, new CloseButton(card), card::close));
      g.setColor(DIVIDER);
      g.fillRect(firstPiece, rowAtBottom ? row.y : row.y + row.height, contentWidth(placed), 1);
      y += rowAtBottom ? 0 : row.height;
      // the row tells the TUV swing
      final List<Line> shownHeader = card.isAtOpening() ? header : List.of(titleLine(card));
      drawHeader(card, withTerritory(shownHeader, placed), placed, y, headerHeight - ROW_GAP);
    } else {
      drawHeader(card, withTerritory(header, placed), placed, y, headerHeight - ROW_GAP);
    }
    y += headerHeight;
    paintLines(lines, firstPiece, y, contentWidth(placed));
    g.setComposite(composite);
    return placed;
  }

  private void paintLines(
      final List<Line> lines, final int firstPiece, final int top, final int width) {
    int y = top;
    for (final Line line : lines) {
      if (line.divided()) {
        g.setColor(DIVIDER);
        g.fillRect(
            firstPiece + DIVIDER_INSET, y + line.gapAbove() / 2, width - 2 * DIVIDER_INSET, 1);
      }
      y += line.gapAbove();
      int x = firstPiece;
      for (final Piece piece : line.pieces()) {
        piece.painter().paint(x, y + line.height() / 2);
        x += piece.width();
      }
      y += line.height();
    }
  }

  /** The small form of the card of a finished battle: one row that opens the rest of it. */
  PlacedCard drawBadge(
      final BattleCard card, final Fight fightOnScreen, final BattleCardSpot spot) {
    final PlacedCard placed = notPlacedYet(card);
    final List<Line> result = resultLines(card);
    placed.bounds().setBounds(placeRow(result, fightOnScreen, spot));
    final boolean opensUp = spot.chooseWayToOpen(placed.bounds(), viewport);
    final Composite composite = g.getComposite();
    g.setComposite(opacity(BADGE_OPACITY));
    drawLeaderToFarFight(fightOnScreen, placed.bounds());
    MapCardStyle.drawBox(g, placed.bounds(), BAR_BACKGROUND);
    drawRow(placed.bounds(), result, opensUp);
    final String territory = card.getTerritory().getName();
    if (!shorten(territory, HEADLINE_FONT, LISTED_NAME_WIDTH).equals(territory)) {
      placed.hints().add(new Hint(placed.bounds(), () -> territory));
    }
    g.setComposite(composite);
    return placed;
  }

  /** The finished battles away from the view, the latest that fit, in the order of the fights. */
  List<PlacedCard> drawList(final List<BattleCard> battles) {
    final int height = FOLD_BUTTON_HEIGHT + 2 * BADGE_PADDING;
    final int step = height + VIEW_MARGIN;
    final int most = Math.max(0, (viewport.height - VIEW_MARGIN) / step);
    final Composite composite = g.getComposite();
    g.setComposite(opacity(BADGE_OPACITY));
    final List<PlacedCard> list = new ArrayList<>();
    for (final BattleCard card :
        battles.subList(Math.max(0, battles.size() - most), battles.size())) {
      final Line result = resultLine(card);
      final String name =
          shorten(card.getTerritory().getName(), HEADLINE_FONT, LISTED_NAME_WIDTH) + SEPARATOR;
      final Line named =
          new Line(
              Stream.concat(Stream.of(text(name, HEADLINE_FONT, TEXT)), result.pieces().stream())
                  .toList(),
              0);
      final PlacedCard placed = notPlacedYet(card);
      placed
          .bounds()
          .setBounds(
              VIEW_MARGIN,
              VIEW_MARGIN + list.size() * step,
              BUTTON_WIDTH + LABEL_GAP / 2 + named.width() + 2 * BADGE_PADDING,
              height);
      MapCardStyle.drawBox(g, placed.bounds(), BAR_BACKGROUND);
      drawRow(placed.bounds(), List.of(named), false);
      placed.buttons().add(new CardButton(placed.bounds(), new ListedBattle(card), () -> {}));
      list.add(placed);
    }
    g.setComposite(composite);
    return list;
  }

  /** Who won, and the TUV swing for them, or for the side that is ahead when nobody won. */
  private Line resultLine(final BattleCard card) {
    if (card.isBombingRaid()) {
      return new Line(
          List.of(
              text(
                  I18n.text("calc.BattleCardDrawer.damage") + " " + card.getBombingDamage(),
                  HEADLINE_FONT,
                  TEXT),
              space(LABEL_GAP / 2)),
          0);
    }
    final Side ahead = sideAhead(card);
    return resultLine(card, card.getWinner(), ahead, card.finalTuvSwing(ahead));
  }

  private static Side sideAhead(final BattleCard card) {
    return card.getWinner()
        .orElse(card.finalTuvSwing(Side.OFFENSE) > 0 ? Side.OFFENSE : Side.DEFENSE);
  }

  private static String winnerText(final BattleCard card) {
    return card.getWinner()
        .map(side -> winsText(card, side))
        .orElseGet(() -> I18n.text("calc.BattleCardDrawer.stalemate"));
  }

  private static String winsText(final BattleCard card, final Side side) {
    return I18n.text("calc.BattleCardDrawer.wins", card.playerName(side));
  }

  private List<Piece> tuvSwing(final int swing) {
    return List.of(
        text(I18n.text("calc.BattleOddsCardDrawer.tuv") + " ", LABEL_FONT, LABEL),
        text(swing == 0 ? "0" : (swing > 0 ? "+" : "−") + Math.abs(swing), COUNT_FONT, TEXT));
  }

  private Line resultLine(
      final BattleCard card, final Optional<Side> winner, final Side ahead, final int swing) {
    final List<Piece> pieces = new ArrayList<>();
    winner.ifPresent(side -> addFlag(card, side, pieces));
    pieces.add(
        text(
            winner
                .map(side -> winsText(card, side))
                .orElseGet(() -> I18n.text("calc.BattleCardDrawer.stalemate")),
            HEADLINE_FONT,
            TEXT));
    if (showTuv) {
      pieces.add(space(LABEL_GAP));
      if (winner.isEmpty() && swing != 0) {
        addFlag(card, ahead, pieces);
      }
      pieces.addAll(tuvSwing(swing));
    }
    pieces.add(space(LABEL_GAP / 2));
    return new Line(pieces, 0);
  }

  private void addFlag(final BattleCard card, final Side side, final List<Piece> pieces) {
    pieces.add(picture(pictures.flag().apply(card.playerName(side)), WIDEST_FLAG));
    pieces.add(space(LABEL_GAP / 2));
  }

  /** Where the battle was and who won, and below it how the sides did. */
  private List<Line> resultLines(final BattleCard card) {
    final Piece name =
        text(
            shorten(card.getTerritory().getName(), HEADLINE_FONT, LISTED_NAME_WIDTH) + SEPARATOR,
            HEADLINE_FONT,
            TEXT);
    if (card.isBombingRaid()) {
      return List.of(startingWith(name, resultLine(card)));
    }
    final List<Piece> first = new ArrayList<>();
    card.getWinner().ifPresent(side -> addFlag(card, side, first));
    first.add(name);
    first.add(text(winnerText(card), HEADLINE_FONT, TEXT));
    first.add(space(LABEL_GAP / 2));
    final List<Line> lines = new ArrayList<>(List.of(new Line(first, 0)));
    lines.addAll(unitChangeLines(card));
    return lines;
  }

  private static Line startingWith(final Piece piece, final Line line) {
    return new Line(Stream.concat(Stream.of(piece), line.pieces().stream()).toList(), 0);
  }

  /** What the winner lost and has left, and the other side too when it still has units. */
  private List<Line> unitChangeLines(final BattleCard card) {
    final Optional<Side> winner = card.getWinner();
    final boolean onlyWinner =
        winner.filter(side -> card.getUnitsLeftNow(side.getOpposite()).isEmpty()).isPresent();
    final Side ahead = sideAhead(card);
    final List<Piece> swing = new ArrayList<>();
    if (showTuv) {
      if (winner.isEmpty() && card.finalTuvSwing(ahead) != 0) {
        addFlag(card, ahead, swing);
      }
      swing.addAll(tuvSwing(card.finalTuvSwing(ahead)));
    }
    return card.sides().stream()
        .filter(side -> !onlyWinner || side == winner.orElseThrow())
        .map(
            side -> {
              final List<Piece> counts =
                  unitCounts(
                      side, card.finalUnitsLost(side), card.getUnitsLeftNow(side).size(), LABEL);
              final List<Piece> pieces = new ArrayList<>();
              if (!onlyWinner) {
                pieces.add(counts.getFirst());
              }
              if (showTuv) {
                pieces.addAll(side == ahead ? swing : List.of(space(widthOf(swing))));
                pieces.add(space(LABEL_GAP));
              }
              pieces.addAll(counts.subList(1, counts.size()));
              return new Line(pieces, 0);
            })
        .toList();
  }

  private Rectangle placeRow(
      final List<Line> result, final Fight fight, final BattleCardSpot spot) {
    return spot.placeRow(
        new Dimension(
            BUTTON_WIDTH + LABEL_GAP / 2 + widest(result) + 2 * BADGE_PADDING,
            Math.max(FOLD_BUTTON_HEIGHT, heightOf(result)) + 2 * BADGE_PADDING),
        fight.bounds(),
        viewport);
  }

  /** The same in both forms of the card, so that its arrow stays under the mouse. */
  private void drawRow(final Rectangle row, final List<Line> result, final boolean arrowUp) {
    final int middle = (int) row.getCenterY();
    final Rectangle arrow =
        new Rectangle(
            row.x + BADGE_PADDING,
            middle - FOLD_BUTTON_HEIGHT / 2,
            BUTTON_WIDTH,
            FOLD_BUTTON_HEIGHT);
    drawButton(arrow, arrowUp ? -Math.PI / 2 : Math.PI / 2, true);
    paintLines(
        result, arrow.x + arrow.width + LABEL_GAP / 2, middle - heightOf(result) / 2, row.width);
  }

  private static PlacedCard notPlacedYet(final BattleCard card) {
    return new PlacedCard(
        card,
        new Rectangle(),
        new Rectangle(),
        new Rectangle(),
        new ArrayList<>(),
        new ArrayList<>(),
        new ArrayList<>());
  }

  static int heightOf(final List<Line> lines) {
    return lines.stream().mapToInt(line -> line.gapAbove() + line.height()).sum();
  }

  /** What has buttons to go on stays at the bottom of the card, below any room to spare. */
  private static int linesAtBottom(final BattleCard card) {
    return card.getShownQuestion()
        .map(question -> question.getText().isPresent() ? 2 : 1)
        .orElse(isFightingLineShown(card) ? 1 : 0);
  }

  private static boolean isFightingLineShown(final BattleCard card) {
    return card.isAnyoneFightingToTheEnd() && !card.isHeld() && card.getOpenQuestion().isEmpty();
  }

  /** The most room that the units of the battle can need, as far as the screen has it. */
  private Dimension largestInBattle(final BattleCard card, final int heightAboveRoll) {
    int width = 0;
    int height = 0;
    for (final LargestRoll roll : card.getLargestRolls()) {
      final List<Optional<BattleQuestion>> questions =
          roll.questions().isEmpty()
              ? List.of(Optional.empty())
              : roll.questions().stream().map(Optional::of).toList();
      for (final Optional<BattleQuestion> question : questions) {
        final List<Line> lines = largestRollLines(card, roll, question, heightAboveRoll);
        width = Math.max(width, lines.stream().mapToInt(Line::width).max().orElse(0));
        height = Math.max(height, heightOf(lines));
      }
      if (canFightToTheEnd(card)) {
        final List<Line> lines = largestRollLines(card, roll, Optional.empty(), heightAboveRoll);
        lines.add(fightingToTheEndLine(card, notPlacedYet(card)));
        width = Math.max(width, lines.getLast().width());
        height = Math.max(height, heightOf(lines));
      }
    }
    if (card.getOpeningOdds() != null) {
      width = Math.max(width, widthOf(openingChances(card, WIDEST_ODDS, Side.OFFENSE)));
    }
    final int mostTuv = widestOfSides(card, card::startingTuv);
    if (!card.isBombingRaid()) {
      width =
          Math.max(
              width,
              factsWidth(card) + widestOfSides(card, side -> mostUnitCountsWidth(card, side)));
    }
    for (final Side side : card.sides()) {
      final int swingWidth = swingLine(card.playerName(side) + " +" + mostTuv).width();
      width = Math.max(width, swingWidth + 2 * besideHeader(card));
      if (!card.isBombingRaid()) {
        width = Math.max(width, resultLine(card, Optional.of(side), side, mostTuv).width());
      }
    }
    if (card.getOpeningOdds() != null
        && card.getLargestRolls().stream().anyMatch(roll -> !roll.questions().isEmpty())) {
      height = Math.max(height, heightOfOpening(card, width));
    }
    return new Dimension(
        2 * PADDING + width, Math.min(heightAboveRoll + height, viewport.height - 2 * VIEW_MARGIN));
  }

  private int heightOfOpening(final BattleCard card, final int width) {
    final List<Line> units =
        unitsOfBothSides(
            card,
            countUnits(
                card,
                side -> List.of(card.getStartingStrengths(side, true)),
                List.of(card.getDamagedUnits())),
            new UnitRoom(Integer.MAX_VALUE, width),
            notPlacedYet(card));
    units.set(0, divided(units.getFirst()));
    final int odds = g.getFontMetrics(HEADLINE_FONT).getHeight() + ROW_GAP;
    return odds + heightOf(units) + ANSWER_HEIGHT + ANSWER_GAP;
  }

  private static boolean canFightToTheEnd(final BattleCard card) {
    return card.getLargestRolls().stream()
        .flatMap(roll -> roll.questions().stream())
        .flatMap(question -> question.getAnswers().stream())
        .anyMatch(answer -> answer.kind() == AnswerKind.FIGHT_TO_THE_END);
  }

  private List<Line> largestRollLines(
      final BattleCard card,
      final LargestRoll largest,
      final Optional<BattleQuestion> question,
      final int heightAboveRoll) {
    final PlacedCard notPlaced = notPlacedYet(card);
    final List<Line> lines = new ArrayList<>();
    final boolean bombs = largest.diceByPower().containsKey(0);
    if (showDice || bombs) {
      largest
          .diceByPower()
          .forEach(
              (power, dice) ->
                  lines.add(
                      new Line(
                          List.of(sideLabel(String.valueOf(power)), roomForDice(dice)),
                          lines.isEmpty() ? ROW_GAP : DIVIDED_GAP)));
    }
    final int dice = largest.diceByPower().values().stream().mapToInt(i -> i).sum();
    if (bombs) {
      lines.add(damageLine(card));
    } else if (question.flatMap(BattleQuestion::getLosses).isEmpty()) {
      lines.add(
          hitsLine(
              card,
              new Roll(largest.side(), 1, new Phase(Kind.GENERAL, ""), List.of(), dice, dice, 0),
              notPlaced));
      if (!largest.targets().isEmpty()) {
        final List<Unit> targets = List.copyOf(largest.targets());
        addLostUnits(
            card,
            targets,
            targets.stream().filter(BattleCard::survivesHit).toList(),
            notPlaced,
            lines);
      }
    }
    question.ifPresent(
        q -> {
          final int heightLeft = viewport.height - heightAboveRoll - heightOf(lines);
          q.getLosses()
              .ifPresent(
                  losses -> {
                    lines.add(lossesTitle(card, q, losses, dice, notPlaced));
                    lines.add(roomForLosses(losses, heightLeft - ANSWER_HEIGHT - ANSWER_GAP));
                  });
          final Map<Side, List<CountedUnits>> units = countUnitsForMostRoom(card);
          final List<Line> unitsLeft = unitsLeftLines(card, q, units, Integer.MAX_VALUE, notPlaced);
          if (!unitsLeft.isEmpty()) {
            lines.add(emptyLineAsLargeAs(card, unitsLeft, units, roomForUnitsLeft(heightLeft)));
          }
          addLinesAtBottom(card, q, notPlaced, lines);
        });
    return lines;
  }

  /** Dice are larger once there are only a few left. */
  private static Piece roomForDice(final int dice) {
    final int small = Math.min(dice, BattleCard.MAX_DICE_IN_ROW) * (SMALL_DIE_SIZE + DIE_GAP);
    final int few = Math.min(dice, FEW_DICE) * (DIE_SIZE + DIE_GAP);
    return new Piece(Math.max(small, few), DIE_SIZE, (left, middle) -> {});
  }

  /** The center of the fight, or the edge of the view next to it for a card that stays in view. */
  private Point anchor(final BattleCard card, final Rectangle2D fight) {
    final boolean staysInView = isAnswerNeeded(card);
    final double x = fight.getCenterX();
    final double y = fight.getCenterY();
    return new Point(
        (int) (staysInView ? Math.clamp(x, 0, viewport.width) : x),
        (int) (staysInView ? Math.clamp(y, 0, viewport.height) : y));
  }

  private Rectangle keepInView(
      final BattleCard card, final Rectangle wanted, final Rectangle2D fight) {
    return new Rectangle(
        keepInView(card, wanted.x, wanted.width, viewport.width, fight.getCenterX()),
        keepInView(card, wanted.y, wanted.height, viewport.height, fight.getCenterY()),
        wanted.width,
        wanted.height);
  }

  /** A card that waits for an answer stays in view even when its territory is scrolled away. */
  private static int keepInView(
      final BattleCard card,
      final int start,
      final int size,
      final int viewSize,
      final double fightCenter) {
    if (isAnswerNeeded(card) && size > viewSize - 2 * VIEW_MARGIN) {
      // the answers are at the bottom, and the battle can't go on without them
      return viewSize - size - VIEW_MARGIN;
    }
    return MapCardStyle.keepInView(
        start,
        size,
        viewSize,
        isAnswerNeeded(card) ? Math.clamp(fightCenter, 0, viewSize) : fightCenter);
  }

  private void drawRetreatArrow(final Rectangle2D fight, final Point2D destination) {
    final Point2D from = new Point2D.Double(fight.getCenterX(), fight.getCenterY());
    final double dx = destination.getX() - from.getX();
    final double dy = destination.getY() - from.getY();
    final double length = Math.hypot(dx, dy);
    if (length < 1) {
      return;
    }
    final Point2D bend =
        new Point2D.Double(
            (from.getX() + destination.getX()) / 2 - dy / 6,
            (from.getY() + destination.getY()) / 2 + dx / 6);
    final Path2D arrowHead = new Path2D.Double();
    final double angle =
        Math.atan2(destination.getY() - bend.getY(), destination.getX() - bend.getX());
    arrowHead.moveTo(destination.getX(), destination.getY());
    for (final double side : new double[] {-0.5, 0.5}) {
      arrowHead.lineTo(
          destination.getX() - 18 * Math.cos(angle + side),
          destination.getY() - 18 * Math.sin(angle + side));
    }
    arrowHead.closePath();
    final var line =
        new QuadCurve2D.Double(
            from.getX(),
            from.getY(),
            bend.getX(),
            bend.getY(),
            destination.getX() - 14 * Math.cos(angle),
            destination.getY() - 14 * Math.sin(angle));
    final float[] dashes = {14, 12};
    g.setColor(TEXT);
    g.setStroke(new BasicStroke(9f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, dashes, 0f));
    g.draw(line);
    g.setStroke(new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g.draw(arrowHead);
    g.setColor(RETREAT_ARROW);
    g.setStroke(new BasicStroke(5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, dashes, 0f));
    g.draw(line);
    g.fill(arrowHead);
  }

  private Optional<Line> openingOddsLine(final BattleCard card) {
    return Optional.ofNullable(card.getOpeningOdds())
        .filter(odds -> card.isAtOpening())
        .flatMap(odds -> odds(odds.odds(), result -> openingChances(card, result, odds.side())))
        .map(odds -> new Line(odds, ROW_GAP));
  }

  private List<Piece> openingChances(
      final BattleCard card, final BattleOddsCard odds, final Side side) {
    final List<Piece> chances = new ArrayList<>(List.of(space(factsWidth(card))));
    chances.addAll(pieces(BattleOddsCardDrawer.chances(odds, I18n.text(ATTACKER_WINS), side)));
    return chances;
  }

  /** Worded as on the odds card of the combat move; empty if there are none. */
  Optional<List<Piece>> odds(final OpeningOdds odds, final String winKey, final Side side) {
    return odds(
        odds, result -> pieces(BattleOddsCardDrawer.headline(result, I18n.text(winKey), side)));
  }

  private Optional<List<Piece>> odds(
      final OpeningOdds odds, final Function<BattleOddsCard, List<Piece>> wording) {
    if (odds.isCalculating()) {
      return Optional.of(
          List.of(
              text(I18n.text("calc.BattleOddsCardDrawer.calculating"), HEADLINE_FONT, STALE_TEXT)));
    }
    return odds.getResult().map(wording);
  }

  int widestOdds(final String winKey) {
    return widthOf(
        pieces(BattleOddsCardDrawer.headline(WIDEST_ODDS, I18n.text(winKey), Side.OFFENSE)));
  }

  private List<Piece> pieces(final List<BattleOddsCardDrawer.Segment> segments) {
    return segments.stream()
        .map(segment -> text(segment.text(), segment.font(), segment.color()))
        .toList();
  }

  private List<Line> header(final BattleCard card) {
    if (card.isBombingRaid()) {
      return List.of(titleLine(card));
    }
    if (card.isAtOpening()) {
      return List.of(titleLine(card));
    }
    return showTuv ? List.of(titleLine(card), swingLine(card)) : List.of(titleLine(card));
  }

  /** Tells that the losses and chances at the opening are not of the fight itself. */
  private Line expectedLine(final BattleCard card) {
    final boolean isKnown = openingResult(card).isPresent();
    final Piece text =
        text(isKnown ? I18n.text("calc.BattleOddsCardDrawer.expected") : " ", COUNT_FONT, LABEL);
    return new Line(
        List.of(
            space(factsWidth(card) - LABEL_GAP),
            isKnown ? dividerBesideExpected(text.height()) : space(LABEL_GAP),
            text),
        0);
  }

  /** From the word to the odds, three lines below it. */
  private Piece dividerBesideExpected(final int lineHeight) {
    final int height =
        lineHeight
            + 2 * g.getFontMetrics(COUNT_FONT).getHeight()
            + ROW_GAP
            + g.getFontMetrics(HEADLINE_FONT).getHeight();
    return new Piece(
        LABEL_GAP,
        lineHeight,
        (left, middle) -> {
          g.setColor(DIVIDER);
          g.fillRect(left, middle - lineHeight / 2, 1, height);
        });
  }

  private static Optional<BattleOddsCard> openingResult(final BattleCard card) {
    return Optional.ofNullable(card.getOpeningOdds())
        .filter(odds -> card.isAtOpening())
        .flatMap(odds -> odds.odds().getResult());
  }

  /** The round and what the dice are for: "Rd 2 · Att". */
  private Line titleLine(final BattleCard card) {
    if (card.isAtOpening()) {
      return new Line(
          List.of(text(I18n.text("calc.BattleCardDrawer.opening"), HEADLINE_FONT, TEXT)), 0);
    }
    final String round =
        card.isBombingRaid()
            ? I18n.text("calc.BattleCardDrawer.raid")
            : I18n.text("calc.BattleCardDrawer.round", card.shownRound());
    final String title =
        card.shownRoll().map(roll -> round + SEPARATOR + phaseName(card, roll)).orElse(round);
    return new Line(List.of(text(title, HEADLINE_FONT, TEXT)), 0);
  }

  /** Puts the name before the title as far as there is room, so that it never widens the card. */
  private List<Line> withTerritory(final List<Line> header, final PlacedCard placed) {
    final Line title = header.getFirst();
    final int room =
        contentWidth(placed)
            - 2 * besideHeader(placed.card())
            - title.width()
            - text(SEPARATOR, HEADLINE_FONT, TEXT).width();
    if (room < LEAST_NAME_WIDTH) {
      return header;
    }
    final String name =
        shorten(placed.card().getTerritory().getName(), HEADLINE_FONT, room) + SEPARATOR;
    final List<Line> named = new ArrayList<>(header);
    named.set(
        0,
        new Line(
            Stream.concat(Stream.of(text(name, HEADLINE_FONT, TEXT)), title.pieces().stream())
                .toList(),
            0));
    return named;
  }

  private static String phaseName(final BattleCard card, final Roll roll) {
    final String side = sideName(roll.side());
    return switch (roll.phase().kind()) {
      case GENERAL -> side;
      case FIRST_STRIKE ->
          card.getTerritory().isWater()
              ? I18n.text("calc.BattleCardDrawer.subs", side)
              : I18n.text("calc.BattleCardDrawer.firstStrike", side);
      case BOMBARDMENT -> I18n.text("calc.BattleCardDrawer.bombard");
      // guns that fire at the defender are rare, so only those name their side
      case AA -> (roll.side() == Side.OFFENSE ? side + " " : "") + roll.phase().aaType();
      case BOMBS -> I18n.text("calc.BattleCardDrawer.bombs");
    };
  }

  private int newestButtonWidth() {
    return widthOf(I18n.text("calc.BattleCardDrawer.newest")) + LABEL_GAP;
  }

  private int oldestButtonWidth() {
    return widthOf(I18n.text("calc.BattleCardDrawer.oldest")) + LABEL_GAP;
  }

  private static int gearInHeaderWidth(final BattleCard card) {
    return card.isWatched() ? GEAR_WIDTH + BUTTON_GAP : 0;
  }

  /** The room on each side of the header, which is the same as the title is in the middle. */
  private int besideHeader(final BattleCard card) {
    return BUTTON_WIDTH
        + BUTTON_GAP
        + Math.max(newestButtonWidth(), gearInHeaderWidth(card) + oldestButtonWidth())
        + LABEL_GAP;
  }

  private void drawHeader(
      final BattleCard card,
      final List<Line> header,
      final PlacedCard placed,
      final int top,
      final int height) {
    final Rectangle bounds = placed.bounds();
    int y = top + (height - heightOf(header)) / 2;
    placed.back().setBounds(bounds.x + PADDING, top, BUTTON_WIDTH, height);
    placed
        .forward()
        .setBounds(bounds.x + bounds.width - PADDING - BUTTON_WIDTH, top, BUTTON_WIDTH, height);
    drawButton(placed.back(), Math.PI, card.canGoBack());
    drawButton(placed.forward(), 0, card.canGoForward());
    addHint(placed.back(), "calc.BattleCardDrawer.backHint", placed);
    addHint(placed.forward(), "calc.BattleCardDrawer.forwardHint", placed);
    if (card.isWatched()) {
      addGear(
          card,
          new Rectangle(
              placed.back().x + BUTTON_WIDTH + BUTTON_GAP,
              top + (height - ANSWER_HEIGHT) / 2,
              GEAR_WIDTH,
              ANSWER_HEIGHT),
          TEXT,
          "calc.BattleCardDrawer.watchOptions",
          true,
          placed);
    }
    if (card.canGoBack()) {
      final Rectangle oldest =
          new Rectangle(
              placed.back().x + BUTTON_WIDTH + BUTTON_GAP + gearInHeaderWidth(card),
              top,
              oldestButtonWidth(),
              height);
      drawControl(oldest, I18n.text("calc.BattleCardDrawer.oldest"), TEXT, true);
      addHint(oldest, "calc.BattleCardDrawer.oldestHint", placed);
      placed
          .buttons()
          .add(new CardButton(oldest, new OldestButton(card), () -> card.goToOpening(now)));
    }
    if (card.canGoForward()) {
      final int width = newestButtonWidth();
      final Rectangle newest =
          new Rectangle(placed.forward().x - BUTTON_GAP - width, top, width, height);
      drawControl(newest, I18n.text("calc.BattleCardDrawer.newest"), GOOD, true);
      addHint(newest, "calc.BattleCardDrawer.newestHint", placed);
      placed
          .buttons()
          .add(new CardButton(newest, new NewestButton(card), () -> card.goToNewest(now)));
    }
    for (final Line line : header) {
      int x = bounds.x + (bounds.width - line.width()) / 2;
      for (final Piece piece : line.pieces()) {
        piece.painter().paint(x, y + line.height() / 2);
        x += piece.width();
      }
      y += line.height();
    }
  }

  private static void addHint(
      final Rectangle bounds, final String textKey, final PlacedCard placed) {
    placed.hints().add(new Hint(new Rectangle(bounds), () -> I18n.text(textKey)));
  }

  /** {@code angle} turns the arrow, which points to the right, clockwise. */
  private void drawButton(final Rectangle bounds, final double angle, final boolean enabled) {
    if (enabled) {
      g.setColor(BUTTON);
      g.fillRoundRect(bounds.x, bounds.y, bounds.width, bounds.height, 6, 6);
    }
    final double half = CHEVRON_WIDTH / 2.0;
    final double depth = half / 2;
    final Path2D chevron = new Path2D.Double();
    chevron.moveTo(-depth, -half);
    chevron.lineTo(depth, 0);
    chevron.lineTo(-depth, half);
    final AffineTransform turn =
        AffineTransform.getTranslateInstance(bounds.getCenterX(), bounds.getCenterY());
    turn.rotate(angle);
    chevron.transform(turn);
    g.setColor(enabled ? TEXT : BUTTON);
    g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g.draw(chevron);
  }

  /** Lines to all badges would clutter the map, so only those away from their fight have one. */
  private void drawLeaderToFarFight(final Fight fight, final Rectangle bounds) {
    final List<Rectangle2D> units =
        fight.units().isEmpty() ? List.of(fight.bounds()) : fight.units();
    if (units.stream().allMatch(unit -> MapCardStyle.distance(bounds, unit) > FAR_FROM_FIGHT)) {
      MapCardStyle.drawLeader(g, fight.arrowTarget(), bounds);
    }
  }

  /** Around the button that the enter key presses. */
  static void drawHighlight(final Graphics2D g, final Rectangle button) {
    g.setColor(TEXT);
    g.setStroke(new BasicStroke(2f));
    g.drawRoundRect(button.x - 2, button.y - 2, button.width + 3, button.height + 3, 9, 9);
  }

  static void drawHint(
      final Graphics2D g, final Hint hint, final Point mouse, final Dimension viewport) {
    if (hint.picture().isPresent()) {
      hint.picture().get().run();
      return;
    }
    final JLabel label = hintLabel(g, hint.html().get());
    final int width = label.getWidth() + 2 * PADDING;
    final int height = label.getHeight() + PADDING;
    final Rectangle bounds =
        new Rectangle(
            MapCardStyle.keepInView(mouse.x + PADDING, width, viewport.width, mouse.x),
            MapCardStyle.keepInView(mouse.y - height - PADDING, height, viewport.height, mouse.y),
            width,
            height);
    // twice, as the text of the card would show through the background
    MapCardStyle.drawBox(g, bounds, LABEL);
    MapCardStyle.drawBox(g, bounds, LABEL);
    final Graphics labelGraphics =
        g.create(bounds.x + PADDING, bounds.y + PADDING / 2, label.getWidth(), label.getHeight());
    label.paint(labelGraphics);
    labelGraphics.dispose();
  }

  static JLabel hintLabel(final Graphics2D g, final String html) {
    final JLabel label =
        new JLabel() {
          // text is wider under Windows scaling, and would run into the bold text after it
          @Override
          public FontMetrics getFontMetrics(final Font font) {
            return g.getFontMetrics(font);
          }
        };
    label.setFont(HINT_FONT);
    label.setForeground(TEXT);
    label.setText("<html>" + html + "</html>");
    label.setSize(label.getPreferredSize());
    return label;
  }

  /** The battle doesn't wait for a card that only has to be closed. */
  private static boolean isAnswerNeeded(final BattleCard card) {
    return card.getOpenQuestion().isPresent() && !card.isOver();
  }

  private static Color borderColor(final BattleCard card) {
    if (isAnswerNeeded(card)) {
      return RISKY;
    }
    final int swing = card.attackerTuvSwing();
    if (!card.isOver() || card.isHeld() || swing == 0 || card.isBombingRaid()) {
      return STALE_TEXT;
    }
    return swing > 0 ? GOOD : BAD;
  }

  /** The lines about both sides, at the opening below a line that sets apart what is expected. */
  private List<Line> sideRows(final BattleCard card) {
    final List<Line> rows = new ArrayList<>();
    if (card.isAtOpening() && !card.isBombingRaid()) {
      rows.add(expectedLine(card));
    }
    card.sides().forEach(side -> rows.add(sideRow(card, side)));
    return rows;
  }

  /** The TUV, the power and the units, in the same places from the opening to the last round. */
  private Line sideRow(final BattleCard card, final Side side) {
    final List<Piece> counts = unitCounts(card, side);
    final List<Piece> pieces = new ArrayList<>(List.of(counts.getFirst()));
    pieces.addAll(tuvColumn(card, side));
    pieces.addAll(powerColumn(card, side));
    pieces.addAll(counts.subList(1, counts.size()));
    return new Line(pieces, 0);
  }

  private int factsWidth(final BattleCard card) {
    return sideLabel("").width()
        + widthOf(tuvColumn(card, Side.OFFENSE))
        + widthOf(powerColumn(card, Side.OFFENSE));
  }

  private List<Piece> tuvColumn(final BattleCard card, final Side side) {
    return showTuv
        ? column(
            labeled(TUV_LEFT, card.tuvLeft(side)),
            widestOfSides(card, s -> widthOf(labeled(TUV_LEFT, card.startingTuv(s)))))
        : List.of();
  }

  private List<Piece> powerColumn(final BattleCard card, final Side side) {
    return card.isBombingRaid()
        ? List.of()
        : column(
            labeled(POWER_LEFT, card.powerLeft(side)),
            widestOfSides(card, s -> widthOf(labeled(POWER_LEFT, card.startingPower(s)))));
  }

  private static List<Piece> column(final List<Piece> pieces, final int width) {
    final List<Piece> column = new ArrayList<>(pieces);
    column.add(space(width - widthOf(pieces) + 2 * LABEL_GAP));
    return column;
  }

  private static int widestOfSides(final BattleCard card, final ToIntFunction<Side> width) {
    return card.sides().stream().mapToInt(width).max().orElse(0);
  }

  private static int widthOf(final List<Piece> pieces) {
    return pieces.stream().mapToInt(Piece::width).sum();
  }

  private List<Piece> labeled(final String label, final int number) {
    return List.of(
        text(I18n.text(label) + " ", LABEL_FONT, LABEL),
        text(String.valueOf(number), COUNT_FONT, TEXT));
  }

  private int mostUnitCountsWidth(final BattleCard card, final Side side) {
    final int units = card.startingUnitCount(side);
    return Math.max(widthOf(unitCounts(card, side)), widthOf(unitCounts(side, units, units, TEXT)))
        - sideLabel("").width();
  }

  private List<Piece> unitCounts(final BattleCard card, final Side side) {
    final Optional<BattleOddsCard> odds = openingResult(card);
    if (odds.isPresent()) {
      final List<Piece> expected = new ArrayList<>(List.of(sideLabel(sideName(side), LABEL)));
      expected.addAll(
          pieces(
              BattleOddsCardDrawer.expectedLosses(
                  side == Side.OFFENSE ? odds.get().attacker() : odds.get().defender())));
      return expected;
    }
    final boolean asked =
        card.getShownQuestion().filter(question -> question.getSide() == side).isPresent();
    return unitCounts(side, card.unitsLost(side), card.unitsLeft(side), asked ? TEXT : LABEL);
  }

  private List<Piece> unitCounts(
      final Side side, final int lost, final int left, final Color labelColor) {
    return List.of(
        sideLabel(sideName(side), labelColor),
        text(
            I18n.text("calc.BattleOddsCardDrawer.lost", lost), COUNT_FONT, lost == 0 ? LABEL : BAD),
        text(SEPARATOR, LABEL_FONT, LABEL),
        text(I18n.text("calc.BattleCardDrawer.left", left), COUNT_FONT, TEXT));
  }

  /** Worded as in the battle window. */
  private Line swingLine(final BattleCard card) {
    final int swing = card.attackerTuvSwing();
    final String ahead = card.playerName(swing > 0 ? Side.OFFENSE : Side.DEFENSE);
    return swingLine(
        swing == 0
            ? I18n.text("actions.BattleDisplay.tuvSwing.even")
            : ahead + " +" + Math.abs(swing));
  }

  private Line swingLine(final String swing) {
    return new Line(
        List.of(
            text(I18n.text("actions.BattleDisplay.tuvSwing"), LABEL_FONT, LABEL),
            space(LABEL_GAP),
            text(swing, COUNT_FONT, TEXT)),
        0);
  }

  static String sideName(final Side side) {
    return I18n.text(
        side == Side.OFFENSE
            ? "calc.BattleOddsCardDrawer.attacker"
            : "calc.BattleOddsCardDrawer.defender");
  }

  private Optional<Line> message(final BattleCard card, final PlacedCard placed) {
    if (card.isBombingRaid()) {
      final boolean beforeTheBombs =
          card.shownRoll().filter(roll -> roll.phase().kind() != Kind.BOMBS).isPresent();
      return card.hasBombed() && !beforeTheBombs ? Optional.of(damageLine(card)) : Optional.empty();
    }
    if (isAnswerNeeded(card)) {
      // no room is kept for it then
      return Optional.empty();
    }
    if (card.isHeld()) {
      // the totals are those of an earlier roll, so how it ended would not fit them
      return Optional.empty();
    }
    if (card.isOver()) {
      return Optional.of(new Line(resultLine(card).pieces(), ROW_GAP));
    }
    return Optional.ofNullable(card.getMessage())
        .map(message -> new Line(List.of(cutToFit(message, COUNT_FONT, placed)), ROW_GAP));
  }

  /** Doesn't make the card wider. */
  private Piece cutToFit(final String message, final Font font, final PlacedCard placed) {
    final Piece whole = text(message, font, TEXT);
    return new Piece(
        0,
        whole.height(),
        (left, middle) ->
            text(shorten(message, font, contentWidth(placed)), font, TEXT)
                .painter()
                .paint(left, middle));
  }

  private Line damageLine(final BattleCard card) {
    return new Line(
        List.of(
            text(I18n.text("calc.BattleCardDrawer.damage") + " ", LABEL_FONT, LABEL),
            text(String.valueOf(card.getBombingDamage()), HEADLINE_FONT, TEXT)),
        ROW_GAP);
  }

  String shorten(final String message, final Font font, final int width) {
    final FontMetrics metrics = g.getFontMetrics(font);
    String shown = message;
    while (metrics.stringWidth(shown) > width && shown.length() > 2) {
      shown = shown.substring(0, shown.length() - 2).stripTrailing() + "…";
    }
    return shown;
  }

  /** Names the side that takes the hits: "Germans take 8 hits". */
  private Line hitsLine(final BattleCard card, final Roll roll, final PlacedCard placed) {
    final String hits = hitsText(roll.hits());
    final String expected = expectedText(roll.expectedHits());
    final boolean landed = !showDice || now >= roll.landsAt();
    // takes its room while the dice spin, so the card doesn't grow when they land
    return new Line(
        List.of(
            text(
                takeText(card, roll.side().getOpposite(), hits + expected) + hits,
                COUNT_FONT,
                landed ? TEXT : HIDDEN),
            text(expected, LABEL_FONT, landed ? LABEL : HIDDEN),
            foldButton(card, placed)),
        ROW_GAP);
  }

  /** Hides the dice, which leaves more of the screen for the units, or shows them again. */
  private Piece foldButton(final BattleCard card, final PlacedCard placed) {
    if (card.shownRoll().filter(roll -> !roll.rows().isEmpty()).isEmpty()) {
      return new Piece(0, FOLD_BUTTON_HEIGHT, (left, middle) -> {});
    }
    return new Piece(
        LABEL_GAP + BUTTON_WIDTH,
        FOLD_BUTTON_HEIGHT,
        (left, middle) -> {
          final Rectangle bounds =
              new Rectangle(
                  left + LABEL_GAP,
                  middle - FOLD_BUTTON_HEIGHT / 2,
                  BUTTON_WIDTH,
                  FOLD_BUTTON_HEIGHT);
          drawButton(bounds, showDice ? -Math.PI / 2 : Math.PI / 2, true);
          placed
              .buttons()
              .add(
                  new CardButton(
                      bounds,
                      new FoldButton(card),
                      () -> ClientSetting.showBattleCardDice.setValueAndFlush(!showDice)));
        });
  }

  /** A long name is cut, so that the hits after it can be read. */
  private String takeText(final BattleCard card, final Side side, final String hits) {
    final int width =
        g.getFontMetrics(COUNT_FONT)
            .stringWidth(I18n.text("calc.BattleCardDrawer.take", "") + " " + hits);
    final String name = shorten(card.playerName(side), COUNT_FONT, MAX_LINE_WIDTH - width);
    return I18n.text("calc.BattleCardDrawer.take", name) + " ";
  }

  private String expectedText(final double hits) {
    return showExpectedHits
        ? "  " + I18n.text("calc.BattleCardDrawer.expected", String.format("%.1f", hits))
        : "";
  }

  private static String hitsText(final int hits) {
    return hits == 1
        ? I18n.text("calc.BattleCardDrawer.hit", 1)
        : I18n.text("calc.BattleCardDrawer.hits", hits);
  }

  /** Answers and losses of an earlier roll can't be changed anymore, so they are grayed out. */
  private void addQuestion(
      final BattleCard card,
      final BattleQuestion question,
      final PlacedCard placed,
      final int heightLeft,
      final List<Line> lines) {
    question
        .getLosses()
        .ifPresent(
            losses ->
                addLosses(
                    card,
                    question,
                    losses,
                    placed,
                    heightLeft - ANSWER_HEIGHT - ANSWER_GAP,
                    lines));
    final List<Line> unitsLeft =
        unitsLeftLines(
            card,
            question,
            countUnitsLeft(card),
            linesOfUnitsThatFit(roomForUnitsLeft(heightLeft)),
            placed);
    // the answers have to stay on the screen
    if (heightOf(unitsLeft) <= roomForUnitsLeft(heightLeft)) {
      lines.addAll(unitsLeft);
    }
    addLinesAtBottom(card, question, placed, lines);
  }

  private record UnitRoom(int lines, int width) {}

  private record UnitsHittingAt(int number, UnitOwner unit, boolean damaged) {}

  /**
   * What each side has left, by the number the units hit at, for a player who decides on a retreat.
   */
  private List<Line> unitsLeftLines(
      final BattleCard card,
      final BattleQuestion question,
      final Map<Side, List<CountedUnits>> units,
      final int linesThatFit,
      final PlacedCard placed) {
    if (question.getDestinations().isEmpty()) {
      return List.of();
    }
    final List<Line> lines =
        unitsOfBothSides(card, units, new UnitRoom(linesThatFit, MAX_LINE_WIDTH), placed);
    if (unitsInRows) {
      lines.addFirst(remainingLine(placed));
    } else {
      lines.set(0, divided(lines.getFirst()));
    }
    return lines;
  }

  /** In the room that the dice and the losses have later, so that the card keeps its size. */
  private List<Line> unitsAtOpening(
      final BattleCard card, final PlacedCard placed, final int width, final int height) {
    final int dividers = unitsInRows ? 2 : 1;
    final int linesThatFit =
        (height - dividers * (DIVIDED_GAP - UNIT_LINE_GAP)) / (unitLineHeight() + UNIT_LINE_GAP);
    final List<Line> units =
        unitsOfBothSides(card, countUnitsLeft(card), new UnitRoom(linesThatFit, width), placed);
    units.set(0, divided(units.getFirst()));
    return heightOf(units) <= height ? units : List.of();
  }

  private List<Line> unitsOfBothSides(
      final BattleCard card,
      final Map<Side, List<CountedUnits>> units,
      final UnitRoom room,
      final PlacedCard placed) {
    final Side first = card.sides().getFirst();
    final Side second = first.getOpposite();
    final List<Line> lines = new ArrayList<>();
    // each side gets half of the lines, and those that the other side doesn't need
    final List<CountedUnits> ofSecond = units.get(second);
    final int neededBySecond =
        unitLines(second, ofSecond, ofSecond.size(), room.width(), placed).size();
    final int linesForFirst =
        Math.max(room.lines() - room.lines() / 2, room.lines() - neededBySecond);
    lines.addAll(
        unitLinesThatFit(
            first, units.get(first), new UnitRoom(linesForFirst, room.width()), placed));
    final int firstOfSecond = lines.size();
    lines.addAll(
        unitLinesThatFit(
            second, ofSecond, new UnitRoom(room.lines() - firstOfSecond, room.width()), placed));
    if (unitsInRows) {
      lines.set(firstOfSecond, divided(lines.get(firstOfSecond)));
    }
    return lines;
  }

  /** Stands in the thin line above the units, so that it takes little room. */
  private Line remainingLine(final PlacedCard placed) {
    final Piece text = text(I18n.text("calc.BattleCardDrawer.remaining"), LABEL_FONT, LABEL);
    return new Line(
        List.of(
            new Piece(
                text.width(),
                text.height(),
                (left, middle) -> {
                  text.painter().paint(left, middle);
                  final int start = left + text.width() + LABEL_GAP;
                  g.setColor(DIVIDER);
                  g.fillRect(start, middle, left + contentWidth(placed) - DIVIDER_INSET - start, 1);
                })),
        UNIT_LINE_GAP);
  }

  private static Line divided(final Line line) {
    return new Line(line.pieces(), DIVIDED_GAP, true);
  }

  private Map<Side, List<CountedUnits>> countUnitsLeft(final BattleCard card) {
    return countUnits(
        card, side -> List.of(card.getStrengthsLeft(side)), List.of(card.getDamagedUnits()));
  }

  /** Units hit at another number once their support is lost. */
  private Map<Side, List<CountedUnits>> countUnitsForMostRoom(final BattleCard card) {
    return countUnits(
        card,
        side ->
            List.of(card.getStartingStrengths(side, true), card.getStartingStrengths(side, false)),
        List.of(Set.of(), card.getDamagedUnitsBesideOthers()));
  }

  /** The most that there are of each in any of the {@code strengths} and {@code damaged}. */
  private Map<Side, List<CountedUnits>> countUnits(
      final BattleCard card,
      final Function<Side, List<Map<Unit, UnitStrength>>> strengths,
      final List<Set<Unit>> damaged) {
    final Map<Side, List<CountedUnits>> unitsOfSides = new EnumMap<>(Side.class);
    final Map<UnitsHittingAt, List<UnitStrength>> strengthsOfUnits = new HashMap<>();
    for (final Side side : card.sides()) {
      final Map<UnitsHittingAt, Map<Support, Integer>> counts = new HashMap<>();
      for (final Map<Unit, UnitStrength> strengthOfUnits : strengths.apply(side)) {
        for (final Set<Unit> damagedUnits : damaged) {
          final Map<UnitsHittingAt, Map<Support, Integer>> counted = new HashMap<>();
          strengthOfUnits.forEach(
              (unit, strength) -> {
                final UnitsHittingAt units =
                    new UnitsHittingAt(
                        strength.hitsAt(), card.ownerOf(unit), damagedUnits.contains(unit));
                counted
                    .computeIfAbsent(units, key -> new HashMap<>())
                    .merge(showBoosts ? strength.support() : Support.NONE, 1, Integer::sum);
                strengthsOfUnits.computeIfAbsent(units, key -> new ArrayList<>()).add(strength);
              });
          counted.forEach(
              (units, bySupport) -> {
                final Map<Support, Integer> most =
                    counts.computeIfAbsent(units, key -> new TreeMap<>());
                bySupport.forEach((support, count) -> most.merge(support, count, Math::max));
              });
        }
      }
      unitsOfSides.put(side, sortedByNumber(counts, strengthsOfUnits));
    }
    return unitsOfSides;
  }

  private int linesOfUnitsThatFit(final int height) {
    final int heading = UNIT_LINE_GAP + g.getFontMetrics(LABEL_FONT).getHeight();
    final int gaps = unitsInRows ? heading + DIVIDED_GAP : DIVIDED_GAP;
    return (height - gaps + UNIT_LINE_GAP) / (unitLineHeight() + UNIT_LINE_GAP);
  }

  private int unitLineHeight() {
    return unitsInRows ? unitSize : boxHeight(unitSize);
  }

  static int boxHeight(final int unitSize) {
    return BOX_DIE_SIZE / 2 + BOX_TOP_PADDING + unitSize + 2;
  }

  private static int roomForUnitsLeft(final int heightLeft) {
    return Math.max(0, heightLeft - 2 * ANSWER_HEIGHT - DIVIDED_GAP - ANSWER_GAP - 2 * VIEW_MARGIN);
  }

  /** Fewer units can fill the lines of a number better, and can fit where all of them did not. */
  private Line emptyLineAsLargeAs(
      final BattleCard card,
      final List<Line> unitLines,
      final Map<Side, List<CountedUnits>> units,
      final int maxHeight) {
    // besides the line that names them
    int fewestLines = 0;
    int neverAtOnce = 0;
    for (final Side side : card.sides()) {
      final int numbers =
          (int) units.get(side).stream().mapToInt(CountedUnits::number).distinct().count();
      fewestLines += unitsInRows ? numbers : 1;
      neverAtOnce += unitsInRows ? Math.max(0, numbers - card.mostNumbersAtOnce(side)) : 0;
    }
    final int height = heightOf(unitLines) - neverAtOnce * (unitSize + UNIT_LINE_GAP);
    final boolean asWideAsNow =
        unitLines.size() <= fewestLines + (unitsInRows ? 1 : 0)
            && (!unitsInRows || heightOf(unitLines) <= maxHeight);
    return new Line(
        List.of(
            new Piece(
                asWideAsNow ? widest(unitLines) : MAX_LINE_WIDTH,
                Math.min(height, maxHeight),
                (left, middle) -> {})),
        0);
  }

  private record CountedUnits(
      int number,
      UnitOwner unit,
      boolean damaged,
      Map<Support, Integer> bySupport,
      List<UnitStrength> strengths) {
    int count() {
      return bySupport.values().stream().mapToInt(Integer::intValue).sum();
    }
  }

  private static List<CountedUnits> sortedByNumber(
      final Map<UnitsHittingAt, Map<Support, Integer>> counts,
      final Map<UnitsHittingAt, List<UnitStrength>> strengths) {
    return counts.keySet().stream()
        .sorted(
            Comparator.comparingInt(UnitsHittingAt::number)
                .thenComparing(units -> units.unit().getType().getName())
                .thenComparing(units -> units.unit().getOwner().getName())
                .thenComparing(UnitsHittingAt::damaged))
        .map(
            units ->
                new CountedUnits(
                    units.number(),
                    units.unit(),
                    units.damaged(),
                    counts.get(units),
                    strengths.get(units)))
        .toList();
  }

  /** Ends with how many units are left out when not all of them fit. */
  private List<Line> unitLinesThatFit(
      final Side side,
      final List<CountedUnits> units,
      final UnitRoom room,
      final PlacedCard placed) {
    int shown = units.size();
    List<Line> lines = unitLines(side, units, shown, room.width(), placed);
    while (lines.size() > room.lines() && shown > 0) {
      shown--;
      lines = unitLines(side, units, shown, room.width(), placed);
    }
    return lines;
  }

  /** A line, or more if they don't fit, for each number that units hit at. */
  private List<Line> unitLines(
      final Side side,
      final List<CountedUnits> units,
      final int shown,
      final int maxWidth,
      final PlacedCard placed) {
    if (!unitsInRows) {
      return boxedUnitLines(side, units, shown, maxWidth, placed);
    }
    final Piece label = sideLabel(sideName(side));
    final List<Line> lines = new ArrayList<>();
    List<Piece> pieces = new ArrayList<>(List.of(label));
    int number = -1;
    for (final CountedUnits counted : units.subList(0, shown)) {
      final Piece unit = unit(counted, placed);
      final boolean nextNumber = counted.number() != number;
      if (number != -1 && (nextNumber || widthOf(pieces) + unit.width() > maxWidth)) {
        lines.add(new Line(pieces, UNIT_LINE_GAP));
        pieces = new ArrayList<>(List.of(space(label.width())));
      }
      if (pieces.size() == 1) {
        pieces.add(nextNumber ? numberDie(counted.number()) : space(NUMBER_WIDTH));
      }
      number = counted.number();
      pieces.add(unit);
    }
    if (shown < units.size()) {
      final Piece more = moreUnits(side, units.subList(shown, units.size()), placed);
      if (widthOf(pieces) + more.width() > maxWidth) {
        lines.add(new Line(pieces, UNIT_LINE_GAP));
        pieces = new ArrayList<>(List.of(space(label.width())));
      }
      pieces.add(more);
    }
    lines.add(new Line(pieces, UNIT_LINE_GAP));
    return lines;
  }

  /** As many boxes on a line as fit, each with the units that hit at the same number. */
  private List<Line> boxedUnitLines(
      final Side side,
      final List<CountedUnits> units,
      final int shown,
      final int maxWidth,
      final PlacedCard placed) {
    final Piece label = besideBoxes(sideLabel(sideName(side)));
    final List<Line> lines = new ArrayList<>();
    List<Piece> pieces = new ArrayList<>(List.of(label));
    List<CountedUnits> box = new ArrayList<>();
    for (final CountedUnits counted : units.subList(0, shown)) {
      if (!box.isEmpty() && box.getFirst().number() != counted.number()) {
        pieces.add(unitBox(box, placed));
        pieces.add(space(BOX_GAP));
        box = new ArrayList<>();
      }
      box.add(counted);
      if (widthOf(pieces) + unitBox(box, placed).width() > maxWidth) {
        box.removeLast();
        if (!box.isEmpty()) {
          pieces.add(unitBox(box, placed));
        } else if (pieces.size() > 1) {
          // the gap after the last box
          pieces.removeLast();
        }
        lines.add(new Line(pieces, UNIT_LINE_GAP));
        pieces = new ArrayList<>(List.of(space(label.width())));
        box = new ArrayList<>(List.of(counted));
      }
    }
    if (!box.isEmpty()) {
      pieces.add(unitBox(box, placed));
    }
    if (shown < units.size()) {
      final Piece more = besideBoxes(moreUnits(side, units.subList(shown, units.size()), placed));
      final int gap = box.isEmpty() ? 0 : BOX_GAP;
      if (widthOf(pieces) + gap + more.width() > maxWidth) {
        lines.add(new Line(pieces, UNIT_LINE_GAP));
        pieces = new ArrayList<>(List.of(space(label.width())));
      } else {
        pieces.add(space(gap));
      }
      pieces.add(more);
    }
    lines.add(new Line(pieces, UNIT_LINE_GAP));
    return lines;
  }

  /** The units that hit at the same number, with a small die for it on the top edge. */
  private Piece unitBox(final List<CountedUnits> units, final PlacedCard placed) {
    final List<Piece> pictures = units.stream().map(counted -> unit(counted, placed)).toList();
    final int width = widthOf(pictures) - LABEL_GAP + 2 * BOX_PADDING;
    return new Piece(
        width,
        boxHeight(unitSize),
        (left, middle) -> {
          final int top = middle - boxHeight(unitSize) / 2 + BOX_DIE_SIZE / 2;
          g.setColor(BOX_BORDER);
          g.setStroke(new BasicStroke(1f));
          g.drawRoundRect(left, top, width - 1, boxHeight(unitSize) - BOX_DIE_SIZE / 2 - 1, 6, 6);
          int x = left + BOX_PADDING;
          for (final Piece picture : pictures) {
            picture.painter().paint(x, top + BOX_TOP_PADDING + unitSize / 2);
            x += picture.width();
          }
          SmallDie.draw(
              g,
              units.getFirst().number(),
              diceSides,
              left + (width - BOX_DIE_SIZE) / 2,
              top - BOX_DIE_SIZE / 2,
              BOX_DIE_SIZE);
        });
  }

  private static Piece besideBoxes(final Piece piece) {
    return new Piece(
        piece.width(),
        piece.height(),
        (left, middle) -> piece.painter().paint(left, middle + BOX_DIE_SIZE / 4));
  }

  private Piece numberDie(final int number) {
    return new Piece(
        NUMBER_WIDTH,
        NUMBER_DIE_SIZE,
        (left, middle) ->
            SmallDie.draw(
                g, number, diceSides, left, middle - NUMBER_DIE_SIZE / 2, NUMBER_DIE_SIZE));
  }

  private static int widest(final List<Line> lines) {
    return lines.stream().mapToInt(Line::width).max().orElse(0);
  }

  private Piece moreUnits(
      final Side side, final List<CountedUnits> leftOut, final PlacedCard placed) {
    final int count = leftOut.stream().mapToInt(CountedUnits::count).sum();
    final Piece text = text(I18n.text("calc.BattleCardDrawer.moreUnits", count), COUNT_FONT, TEXT);
    return new Piece(
        text.width(),
        text.height(),
        (left, middle) -> {
          text.painter().paint(left, middle);
          final Rectangle bounds =
              new Rectangle(left, middle - unitSize / 2, text.width(), unitSize);
          placed
              .hints()
              .add(
                  new Hint(
                      bounds,
                      () -> "",
                      Optional.of(() -> drawLeftOut(side, leftOut, bounds, placed))));
        });
  }

  /** Above the text that the mouse is on, so that the answers below it stay in view. */
  private void drawLeftOut(
      final Side side,
      final List<CountedUnits> leftOut,
      final Rectangle text,
      final PlacedCard placed) {
    final int maxHeight = text.y - HINT_GAP - VIEW_MARGIN - 2 * PADDING;
    final List<Line> lines =
        unitLinesThatFit(
            side,
            leftOut,
            new UnitRoom(
                (maxHeight + UNIT_LINE_GAP) / (unitLineHeight() + UNIT_LINE_GAP), MAX_LINE_WIDTH),
            notPlacedYet(placed.card()));
    final int width = lines.stream().mapToInt(Line::width).max().orElse(0) + 2 * PADDING;
    final int height = heightOf(lines) + 2 * PADDING;
    final Rectangle bounds =
        new Rectangle(
            MapCardStyle.keepInView(placed.bounds().x, width, viewport.width, text.x),
            text.y - HINT_GAP - height,
            width,
            height);
    // twice, as the units of the card would show through the background
    MapCardStyle.drawBox(g, bounds, LABEL);
    MapCardStyle.drawBox(g, bounds, LABEL);
    paintLines(lines, bounds.x + PADDING, bounds.y + PADDING, width - 2 * PADDING);
  }

  private void addLinesAtBottom(
      final BattleCard card,
      final BattleQuestion question,
      final PlacedCard placed,
      final List<Line> lines) {
    question.getText().ifPresent(text -> lines.add(questionLine(question, text, placed)));
    lines.add(answersLine(card, question, placed));
  }

  private void addLosses(
      final BattleCard card,
      final BattleQuestion question,
      final LossSelection losses,
      final PlacedCard placed,
      final int heightLeft,
      final List<Line> lines) {
    lines.add(
        lossesTitle(
            card, question, losses, card.shownRoll().map(Roll::expectedHits).orElse(0.0), placed));
    final int rows = losses.getRows().size();
    final int width = lossRowWidth(losses);
    final int linesThatFit = lossLinesThatFit(heightLeft);
    final int columns =
        lossColumns(
            Math.max(rows, mostLossRowsInBattle(card, question.getSide())), width, linesThatFit);
    final int lineCount = Math.ceilDiv(rows, columns);
    final int columnGap = lossColumnGap(losses);
    final int linesShown = Math.min(lineCount, linesThatFit);
    final int firstLine = Math.min(losses.getFirstLine(), lineCount - linesShown);
    if (linesShown < lineCount) {
      placed.scrolledLosses().add(new ScrolledLosses(losses, lineCount - linesShown));
      lines.add(scrollBarLine(question, placed, firstLine, linesShown, lineCount));
    }
    for (int line = firstLine; line < firstLine + linesShown; line++) {
      final int first = line;
      lines.add(
          new Line(
              List.of(
                  new Piece(
                      lossLineWidth(losses, columns, lineCount, width),
                      unitSize + 1,
                      (left, middle) -> {
                        final int columnWidth =
                            (contentWidth(placed) - (columns - 1) * columnGap) / columns;
                        for (int column = 0; column < columns; column++) {
                          final int row = first + column * lineCount;
                          if (row < rows) {
                            drawLossRow(
                                card,
                                question,
                                losses,
                                row,
                                placed,
                                lossUnitsWidth(losses, column * lineCount, lineCount),
                                new Rectangle(
                                    left + column * (columnWidth + columnGap),
                                    middle - (unitSize + 1) / 2,
                                    columnWidth,
                                    unitSize + 1));
                          }
                        }
                      })),
              0));
    }
  }

  private Line lossesTitle(
      final BattleCard card,
      final BattleQuestion question,
      final LossSelection losses,
      final double expectedHits,
      final PlacedCard placed) {
    final String expected = expectedText(expectedHits);
    final int picked = losses.getHitsPicked();
    final String allHits = hitsText(losses.getHits());
    final String hits =
        losses.isComplete()
            ? allHits
            : I18n.text("calc.BattleCardDrawer.hitsOfDice", picked, allHits);
    return new Line(
        List.of(
            text(takeText(card, question.getSide(), hits + expected), COUNT_FONT, TEXT),
            text(hits, COUNT_FONT, losses.isComplete() ? TEXT : BAD),
            text(expected, LABEL_FONT, LABEL),
            foldButton(card, placed)),
        DIVIDED_GAP,
        true);
  }

  private int lossRowWidth(final LossSelection losses) {
    return lossUnitsWidth(losses, 0, losses.getRows().size())
        + LABEL_GAP
        + 2 * LOSS_BUTTON_WIDTH
        + PICKED_WIDTH;
  }

  private int lossLinesThatFit(final int heightLeft) {
    return Math.max(1, (heightLeft - 2 * DIVIDED_GAP - 20) / (unitSize + 1));
  }

  /** With room beside the buttons for how much of a boost is lost, where it can be. */
  private int lossLineWidth(
      final LossSelection losses, final int columns, final int lineCount, final int rowWidth) {
    final int boostLost = LABEL_GAP / 2 + boostLost(10).width();
    return columns * rowWidth
        + (columns - 1) * lossColumnGap(losses)
        + (losses.isAnyBoosting((columns - 1) * lineCount) ? boostLost : 0);
  }

  private int lossColumnGap(final LossSelection losses) {
    return losses.isAnyBoosting(0)
        ? Math.max(COLUMN_GAP, LABEL_GAP + boostLost(10).width() + LABEL_GAP / 2)
        : COLUMN_GAP;
  }

  private int lossColumns(final int rows, final int rowWidth, final int linesThatFit) {
    final boolean twoColumnsFit =
        2 * rowWidth + COLUMN_GAP <= viewport.width - 2 * (PADDING + VIEW_MARGIN);
    return twoColumnsFit && rows >= Math.min(ROWS_FOR_TWO_COLUMNS, linesThatFit + 1) ? 2 : 1;
  }

  /** So that the list doesn't change to one column once there are only a few kinds left. */
  private static int mostLossRowsInBattle(final BattleCard card, final Side side) {
    return card.getLargestRolls().stream()
        .flatMap(roll -> roll.questions().stream())
        .filter(question -> question.getSide() == side)
        .flatMap(question -> question.getLosses().stream())
        .mapToInt(BattleCardDrawer::mostLossRows)
        .max()
        .orElse(0);
  }

  /** Damaged units get a row beside the undamaged ones of their kind. */
  private static int mostLossRows(final LossSelection losses) {
    return losses.getRows().size()
        + (int)
            losses.getRows().stream()
                .filter(row -> row.hit() == 1 && row.category().getUnits().size() > 1)
                .count();
  }

  /** Room for the losses at any time in the battle, not only for those of all units. */
  private Line roomForLosses(final LossSelection losses, final int heightLeft) {
    final int rows = mostLossRows(losses);
    final int width =
        lossRowWidth(losses)
            + IntStream.range(0, losses.getRows().size())
                .map(row -> roomForUnevenSupport(losses.getSupport(row).bySupport()))
                .max()
                .orElse(0);
    final int linesThatFit = lossLinesThatFit(heightLeft);
    final int columns = lossColumns(rows, width, linesThatFit);
    final int lines = Math.ceilDiv(rows, columns);
    // units that help others can move to the last column
    final int anyRow = 0;
    return new Line(
        List.of(
            new Piece(
                lossLineWidth(losses, columns, anyRow, width),
                Math.min(lines, linesThatFit) * (unitSize + 1),
                (left, middle) -> {})),
        0);
  }

  /** Takes no room, as it is drawn at the edge of the card beside the lines below it. */
  private Line scrollBarLine(
      final BattleQuestion question,
      final PlacedCard placed,
      final int firstLine,
      final int linesShown,
      final int lineCount) {
    return new Line(
        List.of(
            new Piece(
                0,
                0,
                (left, top) -> {
                  final int height = linesShown * (unitSize + 1);
                  final int x = left + contentWidth(placed) + (PADDING - SCROLL_BAR_WIDTH) / 2;
                  final int thumbTop = top + height * firstLine / lineCount;
                  final int thumbHeight = height * linesShown / lineCount;
                  g.setColor(BAR_BACKGROUND);
                  g.fillRoundRect(x, top, SCROLL_BAR_WIDTH, height, 4, 4);
                  g.setColor(LABEL);
                  g.fillRoundRect(x, thumbTop, SCROLL_BAR_WIDTH, thumbHeight, 4, 4);

                  final int barLeft = left + contentWidth(placed);
                  final int thumbBottom = thumbTop + thumbHeight;
                  addScrollButton(
                      question,
                      placed,
                      new Rectangle(barLeft, top, PADDING, thumbTop - top),
                      -linesShown);
                  addScrollButton(
                      question,
                      placed,
                      new Rectangle(barLeft, thumbBottom, PADDING, top + height - thumbBottom),
                      linesShown);
                })),
        0);
  }

  private static void addScrollButton(
      final BattleQuestion question,
      final PlacedCard placed,
      final Rectangle bounds,
      final int lines) {
    final ScrolledLosses losses = placed.scrolledLosses().getFirst();
    placed
        .buttons()
        .add(
            new CardButton(
                bounds, new ScrollButton(question, lines > 0), () -> losses.scroll(lines)));
  }

  private static int contentWidth(final PlacedCard placed) {
    return placed.bounds().width - 2 * PADDING;
  }

  private int lossUnitsWidth(final LossSelection losses, final int firstRow, final int rows) {
    return IntStream.range(firstRow, Math.min(firstRow + rows, losses.getRows().size()))
        .map(row -> new Line(lossUnits(losses, row), 0).width() + roomForSupport(losses, row))
        .max()
        .orElse(0);
  }

  /** So that the buttons stay where they are while the marks change with the picks. */
  private int roomForSupport(final LossSelection losses, final int row) {
    final Map<Support, Integer> most = losses.getMostSupport(row);
    return most.isEmpty()
        ? 0
        : Math.max(
            0,
            widthOf(supportCounts(most, ""))
                - widthOf(supportCounts(losses.getSupport(row).bySupport(), "")));
  }

  /** For when only some of the units get a boost, and one gets less of it than the others. */
  private int roomForUnevenSupport(final Map<Support, Integer> bySupport) {
    final int count = bySupport.values().stream().mapToInt(Integer::intValue).sum();
    final int boost = bySupport.keySet().stream().mapToInt(Support::boost).max().orElse(0);
    if (count < 2 || boost == 0) {
      return 0;
    }
    final Map<Support, Integer> uneven =
        boost == 1
            ? Map.of(new Support(boost, false), count - 1, Support.NONE, 1)
            : Map.of(new Support(boost, false), count - 1, new Support(boost - 1, false), 1);
    return Math.max(0, widthOf(supportCounts(uneven, "")) - widthOf(supportCounts(bySupport, "")));
  }

  private Piece boostLost(final int power) {
    return text(I18n.text("calc.BattleCardDrawer.boostLost", power), LABEL_FONT, BOOST_LOST);
  }

  /**
   * The pictures of the units and what they carry, how many there are, and what sets them apart.
   */
  private List<Piece> lossUnits(final LossSelection losses, final int row) {
    final UnitCategory category = losses.getRows().get(row).category();
    final List<Piece> pieces = new ArrayList<>();
    pieces.add(
        framedUnit(
            ImageKey.builder()
                .type(category.getType())
                .player(category.getOwner())
                .damaged(
                    losses.getRows().get(row).hit() > 0 || category.hasDamageOrBombingUnitDamage())
                .disabled(category.getDisabled())
                .build()));
    category
        .getDependents()
        .forEach(
            cargo -> {
              pieces.add(space(2));
              pieces.add(picture(pictures.unit().apply(ImageKey.of(cargo))));
            });
    pieces.add(space(LABEL_GAP / 2));
    if (losses.getRows().get(row).hit() == 0 && !losses.getSupport(row).bySupport().isEmpty()) {
      pieces.addAll(supportCounts(losses.getSupport(row).bySupport(), ""));
    } else {
      pieces.add(text(String.valueOf(losses.getAvailable(row)), COUNT_FONT, TEXT));
    }
    if (category.getMovement().signum() >= 0) {
      pieces.add(space(LABEL_GAP / 2));
      pieces.add(
          text(
              I18n.text("actions.UnitChooser.movement", category.getMovement()),
              LABEL_FONT,
              LABEL));
    }
    if (!category.getCanRetreat()) {
      pieces.add(space(LABEL_GAP / 2));
      pieces.add(text(I18n.text("calc.BattleCardDrawer.noRetreat"), LABEL_FONT, LABEL));
    }
    return pieces;
  }

  private void drawLossRow(
      final BattleCard card,
      final BattleQuestion question,
      final LossSelection losses,
      final int row,
      final PlacedCard placed,
      final int unitsWidth,
      final Rectangle bounds) {
    int x = bounds.x;
    final int middle = bounds.y + bounds.height / 2;
    for (final Piece piece : lossUnits(losses, row)) {
      piece.painter().paint(x, middle);
      x += piece.width();
    }
    placed
        .hints()
        .add(
            new Hint(
                new Rectangle(bounds.x, bounds.y, x - bounds.x, bounds.height),
                () -> {
                  final RowSupport support = losses.getSupport(row);
                  return withSupportHint(
                      lossHint(losses.getRows().get(row)),
                      support.bySupport(),
                      support.strengths());
                }));

    final boolean open = !card.isHeld();
    final int buttonTop = middle - LOSS_BUTTON_HEIGHT / 2;
    // next to the count, and below each other in the column
    final Rectangle less =
        new Rectangle(
            bounds.x + unitsWidth + LABEL_GAP, buttonTop, LOSS_BUTTON_WIDTH, LOSS_BUTTON_HEIGHT);
    final Rectangle more =
        new Rectangle(
            less.x + LOSS_BUTTON_WIDTH + PICKED_WIDTH,
            buttonTop,
            LOSS_BUTTON_WIDTH,
            LOSS_BUTTON_HEIGHT);
    drawControl(less, "−", TEXT, open && losses.getPicked(row) > 0);
    drawControl(more, "+", TEXT, open && losses.canPickMore(row));
    if (open) {
      placed
          .buttons()
          .add(
              new CardButton(
                  less, new LossButton(question, row, false), () -> losses.pickLess(row)));
      placed
          .buttons()
          .add(
              new CardButton(
                  more, new LossButton(question, row, true), () -> losses.pickMore(row)));
    }
    final int boostLost = losses.getSupport(row).boostLost();
    final Piece picked =
        text(
            String.valueOf(losses.getPicked(row)),
            COUNT_FONT,
            boostLost > 0 ? BOOST_LOST : losses.getPicked(row) > 0 ? BAD : LABEL);
    picked.painter().paint(more.x - PICKED_WIDTH / 2 - picked.width() / 2, middle);
    if (boostLost > 0) {
      boostLost(boostLost).painter().paint(more.x + more.width + LABEL_GAP / 2, middle);
    }
  }

  /** With how many of the units help others, and how many are helped. */
  private String withSupportHint(
      final String hint,
      final Map<Support, Integer> bySupport,
      final List<UnitStrength> strengths) {
    if (!showBoosts) {
      return hint;
    }
    final List<String> lines = new ArrayList<>();
    final int boosting =
        bySupport.entrySet().stream()
            .filter(entry -> entry.getKey().boosting())
            .mapToInt(Map.Entry::getValue)
            .sum();
    if (boosting > 0) {
      final IntSummaryStatistics bonus =
          strengths.stream()
              .flatMap(strength -> strength.boosts().values().stream())
              .mapToInt(Integer::intValue)
              .filter(value -> value > 0)
              .summaryStatistics();
      final String boosted = typeNames(strengths, UnitStrength::boosts);
      lines.add(
          bonus.getCount() == 0
              ? I18n.text("calc.BattleCardDrawer.givesRolls", boosting, strengths.size(), boosted)
              : I18n.text(
                  "calc.BattleCardDrawer.gives",
                  boosting,
                  strengths.size(),
                  bonus.getMin() == bonus.getMax()
                      ? "+" + bonus.getMin()
                      : "+" + bonus.getMin() + "–" + bonus.getMax(),
                  boosted));
    }
    strengths.stream()
        .filter(strength -> strength.support().boost() > 0)
        .collect(
            Collectors.groupingBy(
                strength -> strength.support().boost(), TreeMap::new, Collectors.toList()))
        .forEach(
            (boost, boosted) ->
                lines.add(
                    I18n.text(
                        "calc.BattleCardDrawer.gets",
                        boosted.size(),
                        strengths.size(),
                        "+" + boost,
                        typeNames(boosted, UnitStrength::boostedBy))));
    return lines.isEmpty() ? hint : hint + lineBreakAfter(hint) + String.join("<br />", lines);
  }

  private static String typeNames(
      final List<UnitStrength> strengths,
      final Function<UnitStrength, Map<UnitType, Integer>> types) {
    return strengths.stream()
        .flatMap(strength -> types.apply(strength).keySet().stream())
        .map(UnitType::getName)
        .distinct()
        .sorted()
        .collect(Collectors.joining(", "));
  }

  private String lossHint(final LossSelection.Row row) {
    final UnitCategory category = row.category();
    final UnitType unit = category.getType();
    final String hint =
        pictures.unitTooltip().getText(unit, category.getOwner(), category.getUnits().size());
    if (row.kills() && row.hit() == 0) {
      return hint;
    }
    return hint
        + lineBreakAfter(hint)
        + I18n.text(
            row.kills() ? "calc.BattleCardDrawer.lastHit" : "calc.BattleCardDrawer.damagingHit",
            unit.getName());
  }

  /** With the choice of where to retreat to, if there is one. */
  private Line questionLine(
      final BattleQuestion question, final String text, final PlacedCard placed) {
    if (question.getDestinations().size() <= 1) {
      return new Line(List.of(cutToFit(text, COUNT_FONT, placed)), DIVIDED_GAP, true);
    }
    final String name = question.getDestination().map(Territory::getName).orElse("…") + " ▾";
    final int buttonWidth = widthOf(name) + 2 * LABEL_GAP;
    final int leastTextWidth = Math.min(widthOf(text), LEAST_QUESTION_WIDTH);
    return new Line(
        List.of(
            new Piece(
                leastTextWidth + LABEL_GAP + buttonWidth,
                ANSWER_HEIGHT,
                (left, middle) -> {
                  final int textWidth = contentWidth(placed) - LABEL_GAP - buttonWidth;
                  text(shorten(text, COUNT_FONT, textWidth), COUNT_FONT, TEXT)
                      .painter()
                      .paint(left, middle);
                  final Rectangle bounds =
                      new Rectangle(
                          left + contentWidth(placed) - buttonWidth,
                          middle - LOSS_BUTTON_HEIGHT / 2,
                          buttonWidth,
                          LOSS_BUTTON_HEIGHT);
                  drawControl(bounds, name, TEXT, true);
                  placed
                      .buttons()
                      .add(
                          new CardButton(
                              bounds,
                              new DestinationButton(question),
                              () -> chooseDestination.accept(question, bounds)));
                })),
        DIVIDED_GAP,
        true);
  }

  /**
   * The main button is at the left, fighting to the end beside it, and leaving the battle at the
   * far right, whatever is asked. So a click meant for one is never on another.
   */
  private Line answersLine(
      final BattleCard card, final BattleQuestion question, final PlacedCard placed) {
    final boolean enabled = !card.isHeld() && question.canAnswer();
    final int mainWidth = mainAnswerWidth();
    final int widthWithoutLeaving = mainWidth + ANSWER_GAP + fightingWidth(card);
    final List<Answer> answers =
        question.getAnswers().stream().sorted(Comparator.comparing(Answer::kind)).toList();
    final int leavingWidth =
        answers.stream()
            .filter(answer -> answer.kind() == AnswerKind.LEAVE)
            .mapToInt(answer -> widthOf(answer.label()) + 3 * LABEL_GAP)
            .findFirst()
            .orElse(0);
    final int leastWidth =
        leavingWidth == 0
            ? widthWithoutLeaving
            : widthWithoutLeaving + LEAVING_GAP + Math.min(leavingWidth, LEAST_LEAVING_WIDTH);
    return new Line(
        List.of(
            new Piece(
                leastWidth,
                ANSWER_HEIGHT,
                (left, middle) -> {
                  final int width = contentWidth(placed);
                  final int leaving =
                      Math.min(leavingWidth, width - widthWithoutLeaving - LEAVING_GAP);
                  final int top = middle - ANSWER_HEIGHT / 2;
                  for (final Answer answer : answers) {
                    final Rectangle bounds =
                        switch (answer.kind()) {
                          case MAIN -> new Rectangle(left, top, mainWidth, ANSWER_HEIGHT);
                          case FIGHT_TO_THE_END -> fightToTheEndBounds(left, top);
                          case LEAVE ->
                              new Rectangle(left + width - leaving, top, leaving, ANSWER_HEIGHT);
                        };
                    drawControl(
                        bounds,
                        shorten(answer.label(), COUNT_FONT, bounds.width - 2 * LABEL_GAP),
                        answer.kind() == AnswerKind.MAIN ? GOOD : TEXT,
                        enabled);
                    placed
                        .buttons()
                        .add(
                            new CardButton(
                                bounds,
                                new AnswerButton(answer),
                                enabled ? () -> card.answer(question, answer, now) : () -> {}));
                    if (answer.kind() == AnswerKind.FIGHT_TO_THE_END) {
                      addGear(card, bounds, !card.isHeld(), placed);
                    }
                  }
                })),
        ANSWER_GAP);
  }

  private int mainAnswerWidth() {
    return Stream.of(
            "calc.BattleCardDrawer.ok",
            "calc.BattleCardDrawer.fightOn",
            "calc.BattleCardDrawer.stay",
            "calc.BattleCardDrawer.continue",
            "calc.BattleCardDrawer.close",
            "calc.WaitingBattleDrawer.fight")
        .mapToInt(key -> widthOf(I18n.text(key)) + 3 * LABEL_GAP)
        .reduce(LEAST_MAIN_ANSWER_WIDTH, Math::max);
  }

  private int fightToTheEndWidth() {
    return Stream.of("calc.BattleCardDrawer.fightToTheEnd", "calc.BattleCardDrawer.askAgain")
        .mapToInt(key -> widthOf(I18n.text(key)) + 3 * LABEL_GAP)
        .max()
        .orElseThrow();
  }

  private int fightingWidth(final BattleCard card) {
    return fightToTheEndWidth() + (card.getFightOptions() == null ? 0 : ANSWER_GAP + GEAR_WIDTH);
  }

  /** Beside the button to fight to the end, in another color when its options were changed. */
  private void addGear(
      final BattleCard card,
      final Rectangle fightToTheEnd,
      final boolean enabled,
      final PlacedCard placed) {
    if (card.getFightOptions() == null) {
      return;
    }
    addGear(
        card,
        new Rectangle(
            fightToTheEnd.x + fightToTheEnd.width + ANSWER_GAP,
            fightToTheEnd.y,
            GEAR_WIDTH,
            ANSWER_HEIGHT),
        card.getFightOptions().isChanged() ? RISKY : TEXT,
        "calc.BattleCardDrawer.fightOptions",
        enabled,
        placed);
  }

  private void addGear(
      final BattleCard card,
      final Rectangle bounds,
      final Color color,
      final String hintKey,
      final boolean enabled,
      final PlacedCard placed) {
    drawControl(bounds, "", TEXT, enabled);
    final Composite composite = g.getComposite();
    if (!enabled) {
      g.setComposite(opacity(((AlphaComposite) composite).getAlpha() * DISABLED_OPACITY));
    }
    g.setColor(color);
    g.fill(CardGear.centeredAt(bounds.getCenterX(), bounds.getCenterY()));
    g.setComposite(composite);
    addHint(bounds, hintKey, placed);
    placed
        .buttons()
        .add(
            new CardButton(
                bounds,
                new OptionsButton(card),
                enabled ? () -> chooseFightOptions.accept(card, bounds) : () -> {}));
  }

  private Rectangle fightToTheEndBounds(final int left, final int top) {
    return new Rectangle(
        left + mainAnswerWidth() + ANSWER_GAP, top, fightToTheEndWidth(), ANSWER_HEIGHT);
  }

  private int widthOf(final String text) {
    return text(text, COUNT_FONT, TEXT).width();
  }

  /** The button to be asked again takes the place of the one to fight to the end. */
  private Line fightingToTheEndLine(final BattleCard card, final PlacedCard placed) {
    final Piece label =
        text(I18n.text("calc.BattleCardDrawer.fightingToTheEnd"), LABEL_FONT, LABEL);
    final int buttonsWidth = mainAnswerWidth() + ANSWER_GAP + fightingWidth(card);
    return new Line(
        List.of(
            new Piece(
                buttonsWidth + LABEL_GAP + label.width(),
                ANSWER_HEIGHT,
                (left, middle) -> {
                  final Rectangle bounds = fightToTheEndBounds(left, middle - ANSWER_HEIGHT / 2);
                  drawControl(bounds, I18n.text("calc.BattleCardDrawer.askAgain"), TEXT, true);
                  placed
                      .buttons()
                      .add(new CardButton(bounds, new AnswerButton(card), card::askAgain));
                  addGear(card, bounds, true, placed);
                  label.painter().paint(left + buttonsWidth + LABEL_GAP, middle);
                })),
        ANSWER_GAP);
  }

  void drawControl(
      final Rectangle bounds, final String label, final Color color, final boolean enabled) {
    final Composite composite = g.getComposite();
    if (!enabled) {
      g.setComposite(opacity(((AlphaComposite) composite).getAlpha() * DISABLED_OPACITY));
    }
    g.setColor(CONTROL);
    g.fillRoundRect(bounds.x, bounds.y, bounds.width, bounds.height, 6, 6);
    g.setColor(color == TEXT ? LABEL : color);
    g.setStroke(new BasicStroke(1f));
    g.drawRoundRect(bounds.x, bounds.y, bounds.width - 1, bounds.height - 1, 6, 6);
    final Piece text = text(label, COUNT_FONT, color);
    text.painter().paint((int) bounds.getCenterX() - text.width() / 2, (int) bounds.getCenterY());
    g.setComposite(composite);
  }

  private void addLostUnits(
      final BattleCard card,
      final List<Unit> lost,
      final List<Unit> damaged,
      final PlacedCard placed,
      final List<Line> lines) {
    final Piece lostLabel = sideLabel(I18n.text("calc.BattleCardDrawer.lost"));
    final Piece damagedLabel = sideLabel(I18n.text("actions.BattleDisplay.damaged"));
    final int labelWidth =
        damaged.isEmpty() ? lostLabel.width() : Math.max(lostLabel.width(), damagedLabel.width());
    addUnits(
        card,
        lost,
        false,
        List.of(lostLabel, space(labelWidth - lostLabel.width())),
        placed,
        lines);
    addUnits(
        card,
        damaged,
        true,
        List.of(damagedLabel, space(labelWidth - damagedLabel.width())),
        placed,
        lines);
  }

  private void addUnits(
      final BattleCard card,
      final List<Unit> units,
      final boolean damaged,
      final List<Piece> label,
      final PlacedCard placed,
      final List<Line> lines) {
    if (units.isEmpty()) {
      return;
    }
    final Map<UnitOwner, Integer> counts = new LinkedHashMap<>();
    units.forEach(unit -> counts.merge(card.ownerOf(unit), 1, Integer::sum));
    List<Piece> pieces = new ArrayList<>(label);
    for (final Map.Entry<UnitOwner, Integer> entry : counts.entrySet()) {
      final Map<Support, Integer> count = Map.of(Support.NONE, entry.getValue());
      final Piece unit =
          unit(new CountedUnits(0, entry.getKey(), damaged, count, List.of()), placed);
      if (widthOf(pieces) + unit.width() > MAX_LINE_WIDTH) {
        lines.add(new Line(pieces, ROW_GAP));
        pieces = new ArrayList<>(List.of(space(widthOf(label))));
      }
      pieces.add(unit);
    }
    lines.add(new Line(pieces, ROW_GAP));
  }

  /**
   * How many units there are, how many of them get a boost, and how many give one. The latter two
   * are only counted when it isn't all of them.
   */
  private List<Piece> supportCounts(final Map<Support, Integer> bySupport, final String prefix) {
    final int all = bySupport.values().stream().mapToInt(Integer::intValue).sum();
    final Map<Integer, Integer> byBoost = new TreeMap<>();
    int boosting = 0;
    for (final Map.Entry<Support, Integer> entry : bySupport.entrySet()) {
      if (entry.getKey().boost() > 0) {
        byBoost.merge(entry.getKey().boost(), entry.getValue(), Integer::sum);
      }
      if (entry.getKey().boosting()) {
        boosting += entry.getValue();
      }
    }
    final List<Piece> pieces = new ArrayList<>();
    pieces.add(text(prefix + all, COUNT_FONT, TEXT));
    byBoost.forEach(
        (boost, count) -> {
          addCountOfPart(count, all, pieces);
          final Piece text = text("+" + boost, BOOST_FONT, BOOST);
          pieces.add(
              new Piece(
                  text.width(),
                  text.height(),
                  (left, middle) -> text.painter().paint(left, middle - 5)));
        });
    if (boosting > 0) {
      addCountOfPart(boosting, all, pieces);
      pieces.add(space(1));
      pieces.add(new Piece(BOOST_ARROW, BOOST_ARROW, this::drawBoostArrow));
    }
    return pieces;
  }

  private void addCountOfPart(final int count, final int all, final List<Piece> pieces) {
    if (count < all) {
      pieces.add(space(4));
      pieces.add(text(String.valueOf(count), COUNT_FONT, BOOST));
    }
  }

  private void drawBoostArrow(final int left, final int middle) {
    final int bottom = middle + BOOST_ARROW / 2;
    g.setColor(BOOST);
    g.fillPolygon(
        new int[] {left, left + BOOST_ARROW / 2, left + BOOST_ARROW},
        new int[] {bottom, bottom - BOOST_ARROW, bottom},
        3);
  }

  private Piece unit(final CountedUnits units, final PlacedCard placed) {
    final UnitOwner unit = units.unit();
    final Piece picture =
        picture(
            pictures
                .unit()
                .apply(
                    ImageKey.builder()
                        .type(unit.getType())
                        .player(unit.getOwner())
                        .damaged(units.damaged())
                        .build()));
    final List<Piece> counts = supportCounts(units.bySupport(), "×");
    final int width = picture.width() + 1 + widthOf(counts);
    return new Piece(
        width + LABEL_GAP,
        unitSize,
        (left, middle) -> {
          placed
              .hints()
              .add(
                  new Hint(
                      new Rectangle(left, middle - unitSize / 2, width, unitSize),
                      () -> unitHint(units)));
          picture.painter().paint(left, middle);
          int x = left + picture.width() + 1;
          for (final Piece piece : counts) {
            piece.painter().paint(x, middle);
            x += piece.width();
          }
        });
  }

  private String unitHint(final CountedUnits units) {
    final String text = unitText(units.unit(), units.count());
    return withSupportHint(
        units.damaged()
            ? text + lineBreakAfter(text) + I18n.text("actions.BattleDisplay.damaged")
            : text,
        units.bySupport(),
        units.strengths());
  }

  private static String lineBreakAfter(final String hint) {
    return hint.endsWith("<br />") ? "" : "<br />";
  }

  private String unitText(final UnitOwner unit, final int count) {
    return pictures.unitTooltip().getText(unit.getType(), unit.getOwner(), count);
  }

  /** Adds the text about these units to {@code hints} once their picture has its place. */
  Piece withHint(
      final Piece picture, final UnitOwner unit, final int count, final List<Hint> hints) {
    return new Piece(
        picture.width(),
        picture.height(),
        (left, middle) -> {
          hints.add(
              new Hint(
                  new Rectangle(
                      left, middle - picture.height() / 2, picture.width(), picture.height()),
                  () -> unitText(unit, count)));
          picture.painter().paint(left, middle);
        });
  }

  private Piece picture(final Image image) {
    return picture(image, unitSize);
  }

  private Piece picture(final Image image, final int size) {
    final double scale =
        Math.min(1, size / (double) Math.max(image.getWidth(null), image.getHeight(null)));
    final int width = (int) Math.round(image.getWidth(null) * scale);
    final int height = (int) Math.round(image.getHeight(null) * scale);
    return new Piece(
        width,
        height,
        (left, middle) -> g.drawImage(image, left, middle - height / 2, width, height, null));
  }

  /** Dark ships and tanks would be hard to see on the card. */
  Piece framedUnit(final ImageKey unit) {
    final Piece picture = picture(pictures.unit().apply(unit));
    final int width = unitSize + 4;
    return new Piece(
        width,
        unitSize,
        (left, middle) -> {
          g.setColor(UNIT_BACKGROUND);
          g.fillRoundRect(left, middle - unitSize / 2, width, unitSize, 5, 5);
          picture.painter().paint(left + (width - picture.width()) / 2, middle);
        });
  }

  private void addRoll(
      final BattleCard card, final Roll roll, final PlacedCard placed, final List<Line> lines) {
    // bombs have no line of hits, and their dice are the damage
    final boolean diceShown = showDice || roll.phase().kind() == Kind.BOMBS;
    for (final DiceRow row : diceShown ? roll.rows() : List.<DiceRow>of()) {
      final List<Piece> pieces = new ArrayList<>();
      pieces.add(sideLabel(row.isBombing() ? "" : String.valueOf(row.rolledAt())));
      if (row.isCounted()) {
        addCountedDice(roll, row, pieces);
      } else {
        final int size = row.dice().size() > FEW_DICE ? SMALL_DIE_SIZE : DIE_SIZE;
        for (int i = 0; i < row.dice().size(); i++) {
          pieces.add(die(row.dice().get(i), i, size, now - roll.start()));
        }
      }
      final boolean divided = row != roll.rows().getFirst();
      lines.add(new Line(pieces, divided ? DIVIDED_GAP : ROW_GAP, divided));
    }
    if (card.getShownQuestion().flatMap(BattleQuestion::getLosses).isPresent()) {
      // the losses to pick say how many hits there are, and what is lost
      return;
    }
    if (roll.phase().kind() != Kind.BOMBS) {
      lines.add(hitsLine(card, roll, placed));
    }
    addLostUnits(card, card.lostToShownRoll(), card.damagedInShownRoll(), placed, lines);
  }

  private void addCountedDice(final Roll roll, final DiceRow row, final List<Piece> pieces) {
    final long spun = now - roll.start();
    final int hits = row.hits();
    final int dice = row.dice().size();
    final Die shown =
        row.dice().stream()
            .filter(die -> die.getType() == DieType.HIT)
            .findFirst()
            .orElseGet(() -> row.dice().getFirst());
    pieces.add(die(shown, 0, DIE_SIZE, spun));
    pieces.add(space(LABEL_GAP / 2));
    final boolean landed = now >= roll.landsAt();
    if (row.isBombing()) {
      pieces.add(text(I18n.text("calc.BattleCardDrawer.dice", dice), COUNT_FONT, TEXT));
      return;
    }
    pieces.add(
        text(
            I18n.text("calc.BattleCardDrawer.hitsOfDice", hits, dice),
            COUNT_FONT,
            landed ? TEXT : HIDDEN));
    pieces.add(space(LABEL_GAP));
    pieces.add(
        new Piece(
            BAR_WIDTH,
            BAR_HEIGHT,
            (left, middle) -> {
              g.setColor(BAR_BACKGROUND);
              g.fillRect(left, middle - BAR_HEIGHT / 2, BAR_WIDTH, BAR_HEIGHT);
              if (landed) {
                g.setColor(RISKY);
                g.fillRect(left, middle - BAR_HEIGHT / 2, BAR_WIDTH * hits / dice, BAR_HEIGHT);
              }
            }));
  }

  private Piece die(final Die die, final int index, final int size, final long spun) {
    return new Piece(
        size + DIE_GAP,
        size,
        (left, middle) -> {
          final double part = Math.min(1, spun / (double) BattleCard.DICE_LAND_MS);
          // turns ever slower to its real face, so that nothing changes when it comes to rest
          final boolean realFace = part >= REAL_FACE_FROM;
          final int value = realFace ? die.getValue() + 1 : spinningValue(index, spun);
          final DieType type = part < 1 ? DieType.MISS : die.getType();
          final AffineTransform transform = g.getTransform();
          g.translate(left + size / 2, middle);
          if (part < 1) {
            final double angle = 2 * Math.PI * (1 - part) * (1 - part);
            g.rotate(index % 2 == 0 ? angle : -angle);
            final double scale = sizeOfTurningDie(angle);
            g.scale(scale, scale);
          }
          if (pictures.dieDrawnAsLines().test(value, type)) {
            g.setColor(DIE_BACKGROUND);
            g.fillRoundRect(1 - size / 2, 1 - size / 2, size - 2, size - 2, 5, 5);
          }
          final Image image = pictures.die().apply(value, type);
          g.drawImage(image, -(size / 2), -(size / 2), size, size, null);
          g.setTransform(transform);
        });
  }

  /** Grows all the way to full size, with the corners always within the die's place. */
  static double sizeOfTurningDie(final double angleLeft) {
    final double lastTilt = Math.PI / 4;
    if (angleLeft <= lastTilt) {
      return 1 / (Math.sin(angleLeft) + Math.cos(angleLeft));
    }
    final double turned = (2 * Math.PI - angleLeft) / (2 * Math.PI - lastTilt);
    return SIZE_AT_START + (Math.sqrt(0.5) - SIZE_AT_START) * turned;
  }

  /** Looks random, and each picture differs from the one before. */
  private int spinningValue(final int index, final long spun) {
    final long frame = Math.max(0, spun) / SPIN_FRAME_MS;
    final int step = diceSides > 5 && diceSides % 5 != 0 ? 5 : 1;
    return (int) ((index * 7L + frame * step) % diceSides) + 1;
  }

  /** The labels at the start of the rows are as wide as each other, so what follows lines up. */
  Piece sideLabel(final String label) {
    return sideLabel(label, LABEL);
  }

  private Piece sideLabel(final String label, final Color color) {
    final FontMetrics metrics = g.getFontMetrics(LABEL_FONT);
    final int width =
        Math.max(
            metrics.stringWidth(label),
            Math.max(
                metrics.stringWidth(sideName(Side.OFFENSE)),
                metrics.stringWidth(sideName(Side.DEFENSE))));
    return new Piece(
        width + LABEL_GAP, metrics.getHeight(), text(label, LABEL_FONT, color).painter());
  }

  Piece text(final String text, final Font font, final Color color) {
    final FontMetrics metrics = g.getFontMetrics(font);
    return new Piece(
        metrics.stringWidth(text),
        metrics.getHeight(),
        (left, middle) -> {
          g.setFont(font);
          g.setColor(color);
          g.drawString(text, left, middle - metrics.getHeight() / 2 + metrics.getAscent());
        });
  }

  static Piece space(final int width) {
    return new Piece(width, 0, (left, middle) -> {});
  }

  static AlphaComposite opacity(final double opacity) {
    return AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) opacity);
  }
}
