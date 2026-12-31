package games.strategy.triplea.ui.panels.map;

import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.delegate.DiceRoll;
import games.strategy.triplea.delegate.Die;
import games.strategy.triplea.delegate.Die.DieType;
import games.strategy.triplea.delegate.battle.BattleState.Side;
import games.strategy.triplea.delegate.data.CasualtyList;
import games.strategy.triplea.odds.calculator.BattleOddsOptions.Option;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.ui.EngineStrengths;
import games.strategy.triplea.ui.panels.map.BattleCard.LargestRoll;
import games.strategy.triplea.ui.panels.map.BattleCardDrawer.CardButton;
import games.strategy.triplea.ui.panels.map.BattleCardDrawer.CloseButton;
import games.strategy.triplea.ui.panels.map.BattleCardDrawer.PlacedCard;
import games.strategy.triplea.ui.panels.map.BattleQuestion.AnswerKind;
import games.strategy.triplea.xml.TestMapGameData;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import javax.swing.JLabel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class BattleCardDrawerTest extends AbstractClientSettingTestCase {
  private boolean diceDrawnAsLines;
  private final GameData gameData = TestMapGameData.REVISED.getGameData();

  @ParameterizedTest
  @CsvSource({"1000, 550", "700, 400", "400, 370"})
  void theWholeCardStaysInViewHoweverManyKindsOfUnitsThereAre(final int width, final int height) {
    final Dimension viewport = new Dimension(width, height);

    final PlacedCard placed = draw(askForLosses(allKindsOfUnits()), viewport);

    assertThat(new Rectangle(viewport).contains(placed.bounds()))
        .as("%s", placed.bounds())
        .isTrue();
    assertThat(placed.bounds().contains(okButton(placed))).isTrue();
  }

  @Test
  void theAnswersStayInViewWhenEvenTheDiceDoNotFit() {
    final Dimension viewport = new Dimension(400, 250);

    final PlacedCard placed = draw(askForLosses(allKindsOfUnits()), viewport);

    assertThat(new Rectangle(viewport).contains(okButton(placed))).isTrue();
  }

  @ParameterizedTest
  @CsvSource({"4, 1", "5, 2", "9, 2"})
  void unitsGoInTwoColumnsFromFiveKindsUp(final int kinds, final int columns) {
    final PlacedCard placed =
        draw(askForLosses(allKindsOfUnits().subList(0, kinds)), new Dimension(1000, 900));

    assertThat(placed.scrolledLosses()).isEmpty();
    assertThat(lossButtons(placed).stream().map(button -> button.bounds().x).distinct())
        .as("a button for less and one for more in each column")
        .hasSize(2 * columns);
  }

  @Test
  void theLossButtonsAreNextToTheCount() {
    final PlacedCard placed =
        draw(askForLosses(allKindsOfUnits().subList(0, 2)), new Dimension(1000, 900));

    final int endOfCounts =
        unitHints(placed).stream()
            .mapToInt(hint -> (int) hint.bounds().getMaxX())
            .max()
            .orElseThrow();
    final int firstButton =
        lossButtons(placed).stream().mapToInt(button -> button.bounds().x).min().orElseThrow();
    assertThat(firstButton - endOfCounts).isBetween(0, 12);
  }

  @Test
  void everyUnitCanBeReachedByScrolling() {
    final Dimension viewport = new Dimension(700, 400);
    final BattleCard card = askForLosses(allKindsOfUnits());
    final Set<Object> buttonsSeen = new HashSet<>();

    final int lastFirstLine = draw(card, viewport).scrolledLosses().getFirst().lastFirstLine();
    for (int line = 0; line <= lastFirstLine; line++) {
      final PlacedCard placed = draw(card, viewport);
      lossButtons(placed).forEach(button -> buttonsSeen.add(button.key()));
      placed.scrolledLosses().getFirst().scroll(1);
    }

    final LossSelection losses = card.getOpenQuestion().orElseThrow().getLosses().orElseThrow();
    assertThat(losses.getFirstLine()).as("stops at the end").isEqualTo(lastFirstLine);
    assertThat(buttonsSeen).hasSize(2 * losses.getRows().size());
  }

  @Test
  void aCardDraggedWhileItsTerritoryIsOffScreenStaysNearItLater() {
    final Dimension viewport = new Dimension(1200, 900);
    final BattleCard card = askForLosses(allKindsOfUnits().subList(0, 4));
    final BattleCardSpot spot = new BattleCardSpot();
    final Rectangle farToTheLeft = new Rectangle(-1000, 200, 50, 50);
    draw(card, viewport, farToTheLeft, spot);
    spot.holdAt(new Point(100, 200));
    assertThat(draw(card, viewport, farToTheLeft, spot).bounds().x).isEqualTo(100);
    spot.letGo();

    final PlacedCard scrolledBack = draw(card, viewport, new Rectangle(375, 200, 50, 50), spot);

    assertThat(scrolledBack.bounds().x).isEqualTo(500);
  }

  @Test
  void theCardAndEachOfItsButtonsStayInPlaceForTheWholeBattle() {
    final Dimension viewport = new Dimension(1200, 900);
    final List<Unit> units = allKindsOfUnits().subList(0, 6);
    final BattleQuestion losses = lossQuestion(units, 4);
    final BattleQuestion retreat = retreatQuestion();
    final BattleCard card = newCard(units);
    card.setStrengths(strengthsByType());
    card.setLargestRolls(
        List.of(
            new BattleCard.LargestRoll(
                Side.DEFENSE, Map.of(1, 1, 2, 1, 3, 1, 4, 1), units, List.of(losses, retreat))));
    final BattleCardSpot spot = new BattleCardSpot();
    final Set<Rectangle> cards = new HashSet<>();
    final Map<AnswerKind, Set<Rectangle>> buttons = new EnumMap<>(AnswerKind.class);
    final Runnable look =
        () -> {
          final PlacedCard placed = draw(card, viewport, new Rectangle(200, 200, 50, 50), spot);
          cards.add(placed.bounds());
          answerButtons(placed)
              .forEach(
                  (kind, bounds) ->
                      buttons.computeIfAbsent(kind, k -> new HashSet<>()).add(bounds));
        };

    look.run();
    rollFourDice(card);
    look.run();
    card.ask(losses, 60_000);
    look.run();
    card.answer(losses, losses.getSuggestedAnswer(), 60_000);
    card.lose(Side.OFFENSE, units.subList(0, 4), 60_000);
    look.run();
    card.ask(question(null, AnswerKind.MAIN), 60_000);
    look.run();
    card.ask(question("Germans: dive?", AnswerKind.MAIN, AnswerKind.LEAVE), 60_000);
    look.run();
    card.say("Germans retreat planes", 60_000);
    look.run();
    card.ask(retreat, 60_000);
    look.run();
    card.setFightingToTheEnd(Side.OFFENSE);
    card.answer(retreat, retreat.getSuggestedAnswer(), 60_000);
    look.run();
    card.end("British win, and this says much more about it than fits on a card", 60_000);
    look.run();

    assertThat(cards).hasSize(1);
    assertThat(buttons).hasSize(3).allSatisfy((kind, places) -> assertThat(places).hasSize(1));
    final Rectangle main = buttons.get(AnswerKind.MAIN).iterator().next();
    final Rectangle toTheEnd = buttons.get(AnswerKind.FIGHT_TO_THE_END).iterator().next();
    final Rectangle leave = buttons.get(AnswerKind.LEAVE).iterator().next();
    assertThat(main.getMaxX()).isLessThan(toTheEnd.x);
    assertThat(toTheEnd.getMaxX()).isLessThan(leave.x);
  }

  @Test
  void theUnitsLeftCanBeSeenWhenDecidingOnARetreat() {
    final List<Unit> units = allKindsOfUnits().subList(0, 6);
    final BattleCard card = newCard(units);
    card.setStrengths(strengthsByType());
    card.lose(Side.OFFENSE, units.subList(0, 2), 0);
    card.roll(
        Side.DEFENSE, null, new DiceRoll(List.of(new Die(5, 1, DieType.MISS)), 0, 0, "British"), 0);
    card.advance(60_000);
    assertThat(unitHints(draw(card, new Dimension(1200, 900)))).isEmpty();

    card.ask(retreatQuestion(), 60_000);

    assertThat(unitHints(draw(card, new Dimension(1200, 900)))).hasSize(4);
    assertThat(unitHints(draw(card, new Dimension(1200, 120))))
        .as("the answers are more important")
        .isEmpty();
  }

  @Test
  void theOpeningHasTheSizeOfTheRestOfTheBattle() {
    final List<Unit> units = allKindsOfUnits().subList(0, 6);
    final BattleCard card = newCard(units);
    card.setStrengths(strengthsByType());
    card.setLargestRolls(
        List.of(new LargestRoll(Side.DEFENSE, Map.of(1, 6, 2, 6, 3, 6), units, List.of())));
    card.setOpeningOdds(new OpeningOdds(result -> {}), Side.OFFENSE);
    card.goToOpening(0);
    final BattleCardSpot spot = new BattleCardSpot();
    final Dimension viewport = new Dimension(1200, 900);
    final Rectangle fight = new Rectangle(200, 200, 50, 50);
    final PlacedCard opening = draw(card, viewport, fight, spot);
    assertThat(unitHints(opening)).as("the units").isNotEmpty();

    card.roll(
        Side.DEFENSE, null, new DiceRoll(List.of(new Die(5, 1, DieType.MISS)), 0, 0, "British"), 0);
    card.advance(60_000);
    assertThat(draw(card, viewport, fight, spot).bounds()).isEqualTo(opening.bounds());

    card.goToOpening(60_000);
    assertThat(draw(card, viewport, fight, spot).bounds()).isEqualTo(opening.bounds());
  }

  @Test
  void theOpeningKeepsRoomForTheTuvOfTheFight() {
    final List<Unit> units = allKindsOfUnits().subList(0, 1);
    final BattleCard card = newCard(units);
    card.setStrengths(strengthsByType());
    card.setLargestRolls(List.of(new LargestRoll(Side.DEFENSE, Map.of(1, 1), units, List.of())));
    card.setOpeningOdds(new OpeningOdds(result -> {}), Side.OFFENSE);
    card.goToOpening(0);
    final BattleCardSpot spot = new BattleCardSpot();
    final Dimension viewport = new Dimension(1200, 900);
    final Rectangle fight = new Rectangle(200, 200, 50, 50);
    final PlacedCard opening = draw(card, viewport, fight, spot);

    card.roll(
        Side.DEFENSE, null, new DiceRoll(List.of(new Die(5, 1, DieType.MISS)), 0, 0, "British"), 0);
    card.advance(60_000);
    final PlacedCard drawnFirstInTheFight = draw(card, viewport, fight, new BattleCardSpot());

    assertThat(opening.bounds().getSize()).isEqualTo(drawnFirstInTheFight.bounds().getSize());
  }

  @Test
  void hoveringTellsHowManyUnitsGiveOrGetABoost() {
    final List<Unit> attackers =
        Stream.of(create("artillery", 10), create("infantry", 5), create("fighter", 1))
            .flatMap(List::stream)
            .toList();
    final BattleCard card = newCard(attackers);
    card.setStrengths(EngineStrengths.in(territory("Karelia S.S.R.", gameData), gameData));
    card.ask(retreatQuestion(), 0);

    final List<String> hints =
        unitHints(draw(card, new Dimension(1200, 900))).stream()
            .map(hint -> hint.html().get())
            .toList();

    assertThat(hints).hasSize(3);
    assertThat(hints).filteredOn(hint -> hint.contains("5 of 10 give +1 to infantry")).hasSize(1);
    assertThat(hints).filteredOn(hint -> hint.contains("5 of 5 get +1 from artillery")).hasSize(1);
  }

  @Test
  void hoveringTellsNothingAboutBoostsWhenTheyAreHidden() {
    ClientSetting.showBattleBoosts.setValue(false);
    final BattleCard card =
        newCard(
            Stream.of(create("artillery", 10), create("infantry", 5))
                .flatMap(List::stream)
                .toList());
    card.setStrengths(EngineStrengths.in(territory("Karelia S.S.R.", gameData), gameData));
    card.ask(retreatQuestion(), 0);

    assertThat(unitHints(draw(card, new Dimension(1200, 900))))
        .hasSize(2)
        .noneMatch(hint -> hint.html().get().contains("to infantry"))
        .noneMatch(hint -> hint.html().get().contains("from artillery"));
  }

  @Test
  void theDefenderIsAlwaysBelowTheAttacker() {
    final List<Unit> units = create("infantry", 3);
    final BattleCard card =
        new BattleCard(
            territory("1 Sea Zone", gameData),
            "Germans",
            "British",
            Stream.of(units, create("fighter", 1), create("bomber", 1))
                .flatMap(List::stream)
                .toList(),
            create("armour", 2),
            Map.of(),
            false,
            (side, lost) -> 0);
    card.setStrengths(EngineStrengths.in(territory("Karelia S.S.R.", gameData), gameData));
    card.ask(retreatQuestion(), 0);
    final PlacedCard before = draw(card, new Dimension(1200, 900));
    assertThat(unitHints(before)).hasSize(4);
    assertDefenderIsBelow(before);

    card.lose(Side.OFFENSE, units, 0);

    final PlacedCard after = draw(card, new Dimension(1200, 900));
    assertThat(unitHints(after)).hasSize(3);
    assertDefenderIsBelow(after);
  }

  private static void assertDefenderIsBelow(final PlacedCard placed) {
    final Rectangle defender =
        unitHints(placed).stream()
            .filter(hint -> hint.html().get().contains("armour"))
            .map(BattleCardDrawer.Hint::bounds)
            .findFirst()
            .orElseThrow();
    assertThat(unitHints(placed))
        .filteredOn(hint -> !hint.html().get().contains("armour"))
        .allSatisfy(hint -> assertThat(hint.bounds().getMaxY()).isLessThan(defender.y));
  }

  private List<Unit> create(final String unitType, final int count) {
    return gameData.getUnitTypeList().getUnitTypeOrThrow(unitType).create(count, germans(gameData));
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void asManyOfTheUnitsLeftAreShownAsFit(final boolean inRows) {
    ClientSetting.battleUnitsInRows.setValue(inRows);
    final int unitSize = 26;
    ClientSetting.battleCardUnitSize.setValue(unitSize);
    final int lineHeight = inRows ? unitSize : BattleCardDrawer.boxHeight(unitSize);
    final BattleCard card =
        new BattleCard(
            territory("1 Sea Zone", gameData),
            "Germans",
            "British",
            allKindsOfUnits(),
            allKindsOfUnits(),
            Map.of(),
            false,
            (side, lost) -> 0);
    card.setStrengths(strengthsByType());
    card.ask(retreatQuestion(), 0);
    final int all = unitsShown(draw(card, new Dimension(1200, 1400)));

    int before = 0;
    for (int height = 230; before < all; height += lineHeight + BattleCardDrawer.UNIT_LINE_GAP) {
      final PlacedCard placed = draw(card, new Dimension(1200, height));
      assertThat(new Rectangle(0, 0, 1200, height).contains(placed.bounds())).isTrue();
      assertThat(okButton(placed)).isNotNull();
      final int shown = unitsShown(placed);
      assertThat(shown).as("each line more shows more units, at " + height).isGreaterThan(before);
      before = shown;
    }
    assertThat(before).isEqualTo(all);
  }

  /** Without those of the buttons at the top. */
  private static List<BattleCardDrawer.Hint> unitHints(final PlacedCard placed) {
    return placed.hints().stream()
        .filter(hint -> hint.bounds().y > placed.back().getMaxY())
        .toList();
  }

  @Test
  void theButtonsAtTheTopTellTheirKeys() {
    final BattleCard card = newCard(allKindsOfUnits());
    card.roll(
        Side.OFFENSE, null, new DiceRoll(List.of(new Die(5, 1, DieType.MISS)), 0, 0, "Germans"), 0);
    card.advance(60_000);
    card.goBack(0);

    assertThat(draw(card, new Dimension(1200, 900)).hints())
        .extracting(hint -> hint.html().get())
        .anyMatch(text -> text.contains("Page Up"))
        .anyMatch(text -> text.contains("Page Down"))
        .anyMatch(text -> text.contains("(End)"));
  }

  private static int unitsShown(final PlacedCard placed) {
    return (int) unitHints(placed).stream().filter(hint -> hint.picture().isEmpty()).count();
  }

  @Test
  void theUnitsLeftOutShowAboveTheAnswers() {
    final BattleCard card = newCard(allKindsOfUnits());
    card.setStrengths(strengthsByType());
    card.ask(retreatQuestion(), 0);
    final Dimension viewport = new Dimension(1200, 300);
    final BufferedImage image =
        new BufferedImage(viewport.width, viewport.height, BufferedImage.TYPE_INT_ARGB);
    final Rectangle fight = new Rectangle(200, 200, 50, 50);
    final PlacedCard placed =
        newDrawer(image, viewport, new ArrayList<>())
            .draw(
                card,
                new BattleCardSpot.Fight(fight, List.of(fight), new Point()),
                new BattleCardSpot(),
                territory -> new Point2D.Double());
    final BattleCardDrawer.Hint more =
        unitHints(placed).stream()
            .filter(hint -> hint.picture().isPresent())
            .findFirst()
            .orElseThrow();
    final int[] above = pixels(image, 0, more.bounds().y);
    final int[] below = pixels(image, more.bounds().y, viewport.height);

    BattleCardDrawer.drawHint(image.createGraphics(), more, more.bounds().getLocation(), viewport);

    assertThat(pixels(image, 0, more.bounds().y)).isNotEqualTo(above);
    assertThat(pixels(image, more.bounds().y, viewport.height)).isEqualTo(below);
  }

  private static int[] pixels(final BufferedImage image, final int top, final int bottom) {
    return image.getRGB(0, top, image.getWidth(), bottom - top, null, 0, image.getWidth());
  }

  @ParameterizedTest
  @CsvSource({
    "300, true", "400, true", "500, true", "900, true", "1400, true",
    "300, false", "400, false", "500, false", "900, false", "1400, false"
  })
  void theCardKeepsItsSizeWhenTheUnitsLeftFitOnlyLater(final int viewHeight, final boolean inRows) {
    ClientSetting.battleUnitsInRows.setValue(inRows);
    final Dimension viewport = new Dimension(1200, viewHeight);
    final List<Unit> units = allKindsOfUnits();
    final BattleCard card = newCard(units);
    card.setStrengths(strengthsByType());
    card.setLargestRolls(
        List.of(
            new BattleCard.LargestRoll(
                Side.DEFENSE, Map.of(1, 1), List.of(), List.of(retreatQuestion()))));
    final BattleCardSpot spot = new BattleCardSpot();
    final Rectangle fight = new Rectangle(200, 200, 50, 50);
    final Set<Rectangle> cards = new HashSet<>();
    cards.add(draw(card, viewport, fight, spot).bounds());

    for (final Unit unit : units.subList(0, units.size() - 1)) {
      card.lose(Side.OFFENSE, List.of(unit), 0);
      final BattleQuestion retreat = retreatQuestion();
      card.ask(retreat, 0);
      cards.add(draw(card, viewport, fight, spot).bounds());
      card.answer(retreat, retreat.getSuggestedAnswer(), 0);
    }

    assertThat(cards).hasSize(1);
  }

  @Test
  void linesOfUnitsThatAreJustFullDoNotWidenTheCard() {
    ClientSetting.battleUnitsInRows.setValue(false);
    for (int unitSize = 26; unitSize <= 48; unitSize++) {
      ClientSetting.battleCardUnitSize.setValue(unitSize);
      theCardKeepsItsSizeWhenTheUnitsLeftFitOnlyLater(1400, false);
    }
  }

  @Test
  void theOtherLayoutOfTheUnitsGetsItsOwnSizeAtOnce() {
    final Dimension viewport = new Dimension(1200, 1400);
    final BattleCard card = newCard(allKindsOfUnits());
    card.setStrengths(strengthsByType());
    card.ask(retreatQuestion(), 0);
    final Rectangle fight = new Rectangle(200, 200, 50, 50);
    final BattleCardSpot spot = new BattleCardSpot();
    draw(card, viewport, fight, spot);

    for (final boolean inRows : List.of(false, true)) {
      ClientSetting.battleUnitsInRows.setValue(inRows);
      assertThat(draw(card, viewport, fight, spot).bounds().height)
          .isEqualTo(draw(card, viewport, fight, new BattleCardSpot()).bounds().height);
    }
  }

  private BattleQuestion retreatQuestion() {
    final var question =
        BattleQuestion.builder()
            .side(Side.OFFENSE)
            .text("Germans retreat?")
            .destinations(List.of(territory("1 Sea Zone", gameData)));
    for (final AnswerKind kind : AnswerKind.values()) {
      question.answer(new BattleQuestion.Answer(kind.name(), kind, () -> {}));
    }
    return question.build();
  }

  private static BattleCard.Strengths strengthsByType() {
    return (side, units, enemies, supported) ->
        units.stream()
            .collect(
                Collectors.toMap(
                    unit -> unit,
                    unit -> {
                      final int hitsAt =
                          unit.getType().getName().length() % 4 + (supported ? 1 : 0);
                      return new BattleCard.UnitStrength(hitsAt, 1, hitsAt, Map.of(), Map.of());
                    }));
  }

  @Test
  void aDefenderWithFewUnitsWhoFightsToTheEndKeepsTheSizeOfTheCard() {
    final List<Unit> units = allKindsOfUnits().subList(0, 1);
    final BattleQuestion losses = lossQuestion(units, 1);
    final BattleCard card = newCard(units);
    card.setLargestRolls(
        List.of(new BattleCard.LargestRoll(Side.DEFENSE, Map.of(1, 1), units, List.of(losses))));
    final BattleCardSpot spot = new BattleCardSpot();
    final Dimension viewport = new Dimension(1200, 900);
    final Rectangle fight = new Rectangle(200, 200, 50, 50);
    final Rectangle before = draw(card, viewport, fight, spot).bounds();

    card.setFightingToTheEnd(Side.OFFENSE);

    assertThat(draw(card, viewport, fight, spot).bounds()).isEqualTo(before);
  }

  @Test
  void theButtonToBeAskedAgainIsWhereTheOneToFightToTheEndWas() {
    final BattleCard card = askForLosses(allKindsOfUnits().subList(0, 6));
    final BattleCardSpot spot = new BattleCardSpot();
    final Dimension viewport = new Dimension(1200, 900);
    final Rectangle fight = new Rectangle(200, 200, 50, 50);
    final Rectangle toTheEnd =
        answerButtons(draw(card, viewport, fight, spot)).get(AnswerKind.FIGHT_TO_THE_END);

    final BattleQuestion question = card.getOpenQuestion().orElseThrow();
    card.setFightingToTheEnd(Side.OFFENSE);
    card.answer(question, question.getSuggestedAnswer(), 60_000);

    assertThat(draw(card, viewport, fight, spot).buttons())
        .filteredOn(button -> button.key() instanceof BattleCardDrawer.AnswerButton)
        .extracting(CardButton::bounds)
        .containsExactly(toTheEnd);
  }

  @Test
  void theButtonToTheNewestRollIsAwayFromTheAnswersAndOnlyThereForEarlierRolls() {
    final BattleCard card = askForLosses(allKindsOfUnits());
    final Dimension viewport = new Dimension(1600, 900);
    final PlacedCard asking = draw(card, viewport);
    assertThat(newestButton(asking)).isEmpty();

    rollFourDice(card);
    card.advance(100_000);
    card.goBack(100_000);
    final PlacedCard held = draw(card, viewport);
    final CardButton newest = newestButton(held).orElseThrow();

    assertThat(held.bounds().contains(newest.bounds())).isTrue();
    assertThat(newest.bounds().intersects(held.forward())).isFalse();
    assertThat(newest.bounds().getMaxY()).isLessThan(okButton(asking).y);
    newest.action().run();
    assertThat(card.isHeld()).isFalse();
  }

  private static Optional<CardButton> newestButton(final PlacedCard placed) {
    return placed.buttons().stream()
        .filter(button -> button.key() instanceof BattleCardDrawer.NewestButton)
        .findFirst();
  }

  private static BattleQuestion question(final String text, final AnswerKind... kinds) {
    final var question = BattleQuestion.builder().side(Side.OFFENSE).text(text);
    for (final AnswerKind kind : kinds) {
      question.answer(new BattleQuestion.Answer(kind.name(), kind, () -> {}));
    }
    return question.build();
  }

  @ParameterizedTest
  @ValueSource(ints = {5, 6, 9})
  void theCardStaysInPlaceWhenKindsOfUnitsDieOut(final int kinds) {
    final Dimension viewport = new Dimension(1200, 900);
    final List<Unit> units = allKindsOfUnits().subList(0, kinds);
    final Set<Rectangle> cards = new HashSet<>();
    final BattleCard card = newCard(units);
    card.setLargestRolls(
        List.of(
            new BattleCard.LargestRoll(
                Side.DEFENSE,
                Map.of(1, 1, 2, 1, 3, 1, 4, 1),
                units,
                List.of(lossQuestion(units, 1)))));
    final BattleCardSpot spot = new BattleCardSpot();

    for (int left = kinds; left > 0; left--) {
      rollFourDice(card);
      card.ask(lossQuestion(units.subList(0, left), 1), 60_000);
      cards.add(draw(card, viewport, new Rectangle(200, 200, 50, 50), spot).bounds());
    }

    assertThat(cards).hasSize(1);
  }

  @Test
  void hidingTheDiceLeavesMoreRoomForTheUnits() {
    final Dimension viewport = new Dimension(700, 400);
    final BattleCard card = askForLosses(allKindsOfUnits());
    final PlacedCard withDice = draw(card, viewport);

    foldButton(withDice).action().run();
    final PlacedCard withoutDice = draw(card, viewport);

    assertThat(lossButtons(withoutDice)).hasSizeGreaterThan(lossButtons(withDice).size());

    foldButton(withoutDice).action().run();
    assertThat(lossButtons(draw(card, viewport))).hasSameSizeAs(lossButtons(withDice));
  }

  private static CardButton foldButton(final PlacedCard placed) {
    return placed.buttons().stream()
        .filter(button -> button.key() instanceof BattleCardDrawer.FoldButton)
        .findFirst()
        .orElseThrow();
  }

  @Test
  void theMouseOnAUnitShowsTheUsualTextOfTheGame() {
    final PlacedCard placed =
        draw(askForLosses(allKindsOfUnits().subList(0, 1)), new Dimension(1000, 900));

    assertThat(unitHints(placed).getFirst().html().get()).startsWith("1 infantry of British");
  }

  @Test
  void bothHitsOfABattleshipNameHowManyThereAre() {
    final List<Unit> battleships =
        gameData.getUnitTypeList().getUnitTypeOrThrow("battleship").create(3, british(gameData));

    final PlacedCard placed = draw(askForLosses(battleships), new Dimension(1000, 900));

    assertThat(unitHints(placed))
        .extracting(hint -> hint.html().get())
        .hasSize(2)
        .allMatch(text -> text.startsWith("3 battleship of British<br />"));
  }

  private List<Unit> allKindsOfUnits() {
    final List<Unit> units = new ArrayList<>();
    for (final var player : List.of(british(gameData), germans(gameData))) {
      gameData.getUnitTypeList().forEach(type -> units.addAll(type.create(1, player)));
    }
    return units;
  }

  private BattleCard askForLosses(final List<Unit> units) {
    final BattleCard card = newCard(units);
    rollFourDice(card);
    card.ask(lossQuestion(units, Math.min(4, units.size())), 60_000);
    return card;
  }

  private BattleCard newCard(final List<Unit> units) {
    return new BattleCard(
        territory("1 Sea Zone", gameData),
        "Germans",
        "British",
        units,
        List.of(),
        Map.of(),
        false,
        (side, lost) -> 0);
  }

  private static void rollFourDice(final BattleCard card) {
    final List<Die> dice =
        IntStream.rangeClosed(1, 4).mapToObj(power -> new Die(0, power, DieType.HIT)).toList();
    card.roll(Side.DEFENSE, null, new DiceRoll(dice, 4, 4, "British"), 0);
  }

  @Test
  void aDieShowsItsRealFaceBeforeItLandsButAHitOnlyOnceItLands() {
    final BattleCard card = newCard(allKindsOfUnits().subList(0, 1));
    final List<Die> dice = List.of(new Die(2, 4, DieType.HIT));
    card.roll(Side.DEFENSE, null, new DiceRoll(dice, 1, 1, "British"), 0);
    final Dimension viewport = new Dimension(1000, 800);
    final List<String> shown = new ArrayList<>();
    for (int now = 0; now < 2 * BattleCard.DICE_LAND_MS; now += 10) {
      final BufferedImage image =
          new BufferedImage(viewport.width, viewport.height, BufferedImage.TYPE_INT_ARGB);
      final Rectangle fight = new Rectangle(200, 200, 50, 50);
      newDrawer(image, viewport, new ArrayList<>(), shown, now)
          .draw(
              card,
              new BattleCardSpot.Fight(fight, List.of(fight), new Point()),
              new BattleCardSpot(),
              territory -> new Point2D.Double());
    }

    final int landed = BattleCard.DICE_LAND_MS / 10;
    assertThat(shown.subList(landed - 10, landed)).containsOnly("3 MISS");
    assertThat(shown.subList(landed, shown.size())).containsOnly("3 HIT");
  }

  @Test
  void theDieOfACountedRowLandsWithTheOtherDice() {
    final BattleCard card = newCard(allKindsOfUnits().subList(0, 1));
    final List<Die> dice =
        IntStream.range(0, 31)
            .mapToObj(i -> new Die(1, i < 27 ? 2 : i < 30 ? 3 : 4, DieType.HIT))
            .toList();
    card.roll(Side.DEFENSE, null, new DiceRoll(dice, 31, 31, "British"), 0);

    assertThat(diceShownAt(card, BattleCard.DICE_LAND_MS - 1))
        .hasSize(1 + 3 + 1)
        .containsOnly("2 MISS");
    assertThat(diceShownAt(card, BattleCard.DICE_LAND_MS)).hasSize(1 + 3 + 1).containsOnly("2 HIT");
  }

  @Test
  void expectedHitsStandBesideTheHitsWhenWanted() {
    final BattleCard card = newCard(allKindsOfUnits().subList(0, 1));
    rollFourDice(card);
    final Dimension viewport = new Dimension(1000, 800);
    final Rectangle fight = new Rectangle(200, 200, 50, 50);
    final BattleCardSpot spot = new BattleCardSpot();
    final PlacedCard without = draw(card, viewport, fight, spot);

    ClientSetting.showExpectedHits.setValue(true);

    final PlacedCard with = draw(card, viewport, fight, spot);
    assertThat(foldButton(with).bounds().x - with.bounds().x)
        .as("the number moves the button after the hits")
        .isGreaterThan(foldButton(without).bounds().x - without.bounds().x + 20);
    assertThat(with.bounds().contains(foldButton(with).bounds())).isTrue();
  }

  @Test
  void aWatchedBattleHasAGearThatStaysInPlaceWhenLookingBack() {
    final BattleCard card = newCard(allKindsOfUnits().subList(0, 1));
    card.watch(() -> {});
    rollFourDice(card);
    rollFourDice(card);
    final Dimension viewport = new Dimension(1000, 800);
    final Rectangle fight = new Rectangle(200, 200, 50, 50);
    final BattleCardSpot spot = new BattleCardSpot();
    final PlacedCard playing = draw(card, viewport, fight, spot);
    final Rectangle gear = gear(playing).orElseThrow();
    assertThat(playing.bounds().contains(gear)).isTrue();
    assertThat(gear.intersects(playing.back())).isFalse();

    card.goBack(60_000);

    final PlacedCard held = draw(card, viewport, fight, spot);
    assertThat(gear(held)).hasValue(gear);
    assertThat(gear.intersects(newestButton(held).orElseThrow().bounds())).isFalse();
  }

  private static Optional<Rectangle> gear(final PlacedCard placed) {
    return placed.buttons().stream()
        .filter(button -> button.key() instanceof BattleCardDrawer.OptionsButton)
        .map(CardButton::bounds)
        .findFirst();
  }

  @Test
  void diceThatDoNotSpinShowTheirResultFromTheStart() {
    ClientSetting.spinBattleDice.setValue(false);
    final BattleCard card = newCard(allKindsOfUnits().subList(0, 1));
    rollFourDice(card);

    assertThat(diceShownAt(card, 0)).hasSize(4).containsOnly("1 HIT");
  }

  private List<String> diceShownAt(final BattleCard card, final long now) {
    final Dimension viewport = new Dimension(1000, 800);
    final BufferedImage image =
        new BufferedImage(viewport.width, viewport.height, BufferedImage.TYPE_INT_ARGB);
    final Rectangle fight = new Rectangle(200, 200, 50, 50);
    final List<String> shown = new ArrayList<>();
    newDrawer(image, viewport, new ArrayList<>(), shown, now)
        .draw(
            card,
            new BattleCardSpot.Fight(fight, List.of(fight), new Point()),
            new BattleCardSpot(),
            territory -> new Point2D.Double());
    return shown;
  }

  @Test
  void hoverTextIsMeasuredAtTheScaleItIsDrawnAt() {
    final Graphics2D g = new BufferedImage(9, 9, BufferedImage.TYPE_INT_ARGB).createGraphics();
    g.scale(1.25, 1.25);
    MapCardStyle.setRenderingHints(g);

    final JLabel label = BattleCardDrawer.hintLabel(g, "Transporting Cost: <b>3</b>");

    assertThat(label.getFontMetrics(label.getFont())).isEqualTo(g.getFontMetrics(label.getFont()));
  }

  @Test
  void onlyDiceDrawnAsLinesGetABackground() {
    final int[] onCard = drawFourDice();
    diceDrawnAsLines = true;
    final int[] onBackground = drawFourDice();

    assertThat(IntStream.range(0, onCard.length).filter(i -> onCard[i] != onBackground[i]).count())
        .isBetween(4L * 20 * 20, 4L * 25 * 25);
  }

  private int[] drawFourDice() {
    final BattleCard card = newCard(allKindsOfUnits().subList(0, 1));
    rollFourDice(card);
    final Dimension viewport = new Dimension(1000, 800);
    final BufferedImage image =
        new BufferedImage(viewport.width, viewport.height, BufferedImage.TYPE_INT_ARGB);
    final Rectangle fight = new Rectangle(200, 200, 50, 50);
    newDrawer(image, viewport, new ArrayList<>())
        .draw(
            card,
            new BattleCardSpot.Fight(fight, List.of(fight), new Point()),
            new BattleCardSpot(),
            territory -> new Point2D.Double());
    return pixels(image, 0, viewport.height);
  }

  @Test
  void aDieGrowsWhileItTurnsAndStaysWithinItsPlace() {
    double before = 0;
    for (int degrees = 360; degrees >= 0; degrees--) {
      final double angle = Math.toRadians(degrees);
      final double size = BattleCardDrawer.sizeOfTurningDie(angle);
      assertThat(size).as("at " + degrees).isGreaterThan(before);
      assertThat(size * (Math.abs(Math.sin(angle)) + Math.abs(Math.cos(angle))))
          .as("width at " + degrees)
          .isLessThan(1.0001);
      before = size;
    }
    assertThat(before).isEqualTo(1);
  }

  private BattleQuestion lossQuestion(final List<Unit> units, final int hits) {
    return BattleQuestion.builder()
        .side(Side.OFFENSE)
        .losses(
            new LossSelection(
                units,
                Map.of(),
                hits,
                british(gameData),
                new CasualtyList(units.subList(0, hits), List.of()),
                true))
        .answer(new BattleQuestion.Answer("OK", AnswerKind.MAIN, () -> {}))
        .answer(new BattleQuestion.Answer("To the end", AnswerKind.FIGHT_TO_THE_END, () -> {}))
        .build();
  }

  @Test
  void theRowOfABattleAtTheEdgeOfTheMapCanBeSeenAlsoWithTheDiceFolded() {
    ClientSetting.showBattleCardDice.setValue(false);
    final Dimension viewport = new Dimension(1000, 800);
    final Rectangle corner = new Rectangle(0, 5, 20, 40);

    final PlacedCard badge =
        newDrawer(viewport)
            .drawBadge(
                newCard(List.of()),
                new BattleCardSpot.Fight(corner, List.of(corner), new Point()),
                new BattleCardSpot());

    assertThat(badge.bounds().isEmpty()).isFalse();
    assertThat(new Rectangle(viewport).contains(badge.bounds())).isTrue();
  }

  @ParameterizedTest
  @CsvSource({
    "Germans win, 10, 6, false, Germans",
    "British win, 10, 6, false, British",
    "Stalemate, 10, 6, false, British",
    "Stalemate, 6, 6, false,",
    "Raid causes 5 damage total., 10, 0, true,"
  })
  void theRowOfAFinishedBattleHasTheFlagOfTheWinnerOrOfTheSideAhead(
      final String message,
      final int attackerLost,
      final int defenderLost,
      final boolean raid,
      final @Nullable String flag) {
    final BattleCard card =
        new BattleCard(
            territory("1 Sea Zone", gameData),
            "Germans",
            "British",
            List.of(),
            List.of(),
            Map.of(),
            raid,
            (side, lost) -> side == Side.OFFENSE ? attackerLost : defenderLost);
    card.end(message, 0);
    final List<String> flagsShown = new ArrayList<>();
    final Rectangle units = new Rectangle(200, 200, 40, 40);

    newDrawer(new Dimension(1000, 800), flagsShown)
        .drawBadge(
            card,
            new BattleCardSpot.Fight(units, List.of(units), new Point()),
            new BattleCardSpot());

    assertThat(flagsShown).isEqualTo(flag == null ? List.of() : List.of(flag));
  }

  @Test
  void theRowOfAFinishedBattlePointsAtItsFightOnceDraggedAway() {
    final BattleCard card = newCard(allKindsOfUnits().subList(0, 6));
    card.end("Germans win", 0);
    final Rectangle units = new Rectangle(200, 200, 40, 40);
    final BattleCardSpot.Fight fight =
        new BattleCardSpot.Fight(units, List.of(units), new Point(220, 220));
    final Dimension viewport = new Dimension(1000, 800);
    final BattleCardSpot spot = new BattleCardSpot();
    final BufferedImage image = new BufferedImage(1000, 800, BufferedImage.TYPE_INT_ARGB);
    final BattleCardDrawer drawer = newDrawer(image, viewport, new ArrayList<>());

    drawer.drawBadge(card, fight, spot);
    assertThat(isDrawnOn(image, units.x + units.width / 2, 300)).isFalse();

    spot.holdRow();
    spot.dragRow(0, 400);
    drawer.drawBadge(card, fight, spot);
    assertThat(isDrawnOn(image, units.x + units.width / 2, 300)).isTrue();
  }

  @Test
  void theArrowKeepsItsTargetWhereverTheCardIsDragged() {
    final BattleCard card = newCard(allKindsOfUnits().subList(0, 6));
    final Rectangle units = new Rectangle(400, 380, 200, 40);
    final Point target = new Point(500, 400);
    final BattleCardSpot.Fight fight = new BattleCardSpot.Fight(units, List.of(units), target);
    for (final Point corner : List.of(new Point(0, 0), new Point(700, 10), new Point(20, 600))) {
      final BufferedImage image = new BufferedImage(1000, 800, BufferedImage.TYPE_INT_ARGB);
      final BattleCardSpot spot = new BattleCardSpot();
      spot.holdAt(corner);

      newDrawer(image, new Dimension(1000, 800), new ArrayList<>())
          .draw(card, fight, spot, territory -> new Point());

      assertThat(isDrawnOn(image, target.x, target.y)).as("card at " + corner).isTrue();
    }
  }

  private static boolean isDrawnOn(final BufferedImage image, final int x, final int y) {
    return image.getRGB(x, y) >>> 24 != 0;
  }

  @Test
  void theRowOfAFinishedBattleHasRoomForLongNames() {
    final Rectangle units = new Rectangle(200, 200, 40, 40);
    final BattleCardSpot.Fight fight = new BattleCardSpot.Fight(units, List.of(units), new Point());
    final Dimension viewport = new Dimension(1000, 800);
    final List<Integer> widths =
        Stream.of("British", "Kingdom_of_the_Two_Sicilies")
            .map(
                attacker ->
                    new BattleCard(
                        territory("1 Sea Zone", gameData),
                        attacker,
                        "Germans",
                        List.of(),
                        List.of(),
                        Map.of(),
                        false,
                        (side, lost) -> 0))
            .map(
                card -> {
                  card.end(card.playerName(Side.OFFENSE) + " win", 0);
                  return newDrawer(viewport).drawBadge(card, fight, new BattleCardSpot());
                })
            .map(badge -> badge.bounds().width)
            .toList();

    assertThat(widths.get(1) - widths.get(0)).isGreaterThan(80);
  }

  @Test
  void unitsThatSurviveTheirHitsAreShownBesideTheLostOnes() {
    final List<Unit> battleships =
        gameData.getUnitTypeList().getUnitTypeOrThrow("battleship").create(3, germans(gameData));
    final BattleCard card = newCard(battleships);
    rollFourDice(card);
    card.damage(Side.OFFENSE, battleships, 0);
    card.lose(Side.OFFENSE, battleships.subList(0, 1), 0);
    card.advance(60_000);

    final PlacedCard placed = draw(card, new Dimension(1000, 800));

    assertThat(unitHints(placed).stream().map(hint -> hint.html().get()))
        .anyMatch(text -> text.startsWith("1 battleship") && !text.contains("Damaged"))
        .anyMatch(text -> text.startsWith("2 battleship") && text.contains("Damaged"));
  }

  @Test
  void aLongNameOnTheRowOfAFinishedBattleCanBeReadWithTheMouse() {
    final Rectangle fight = new Rectangle(200, 200, 40, 40);
    final List<Integer> hints =
        Stream.of("Karelia", "The Territory With An Exceptionally Long Name")
            .map(
                name -> {
                  final Territory territory = mock(Territory.class);
                  when(territory.getName()).thenReturn(name);
                  final BattleCard card =
                      new BattleCard(
                          territory,
                          "Germans",
                          "Russians",
                          List.of(),
                          List.of(),
                          Map.of(),
                          false,
                          (side, lost) -> 0);
                  card.end("Germans win", 0);
                  return newDrawer(new Dimension(1000, 800))
                      .drawBadge(
                          card,
                          new BattleCardSpot.Fight(fight, List.of(fight), new Point()),
                          new BattleCardSpot())
                      .hints()
                      .size();
                })
            .toList();

    assertThat(hints).containsExactly(0, 1);
  }

  @Test
  void theRowOfAFinishedBattleTellsAboutBothSidesWhenNobodyWon() {
    final Rectangle fight = new Rectangle(200, 200, 40, 40);
    final List<Integer> heights =
        Stream.of(true, false)
            .map(
                won -> {
                  final List<Unit> units = allKindsOfUnits().subList(0, 4);
                  final BattleCard card = newCard(units);
                  if (!won) {
                    card.lose(Side.OFFENSE, units, 0);
                  }
                  card.end("", 0);
                  return newDrawer(new Dimension(1000, 800))
                      .drawBadge(
                          card,
                          new BattleCardSpot.Fight(fight, List.of(fight), new Point()),
                          new BattleCardSpot());
                })
            .map(badge -> badge.bounds().height)
            .toList();

    assertThat(heights.get(1)).isGreaterThan(heights.get(0));
  }

  @ParameterizedTest
  @ValueSource(ints = {5, 300, 700})
  void aFinishedCardOpensAroundItsRowWithoutHidingTheUnitsBelow(final int fightY) {
    final Dimension viewport = new Dimension(1000, 800);
    final Rectangle units = new Rectangle(20, fightY, 40, 40);
    final BattleCardSpot.Fight fight = new BattleCardSpot.Fight(units, List.of(units), new Point());
    final BattleCardSpot spot = new BattleCardSpot();
    final BattleCard card = newCard(List.of());
    rollFourDice(card);
    card.keep();
    card.end("British win", 5000);
    newDrawer(viewport).draw(card, fight, spot, territory -> new Point());
    card.advance(60_000);
    final Rectangle row = newDrawer(viewport).drawBadge(card, fight, spot).bounds();
    card.openAgain();

    final PlacedCard placed = newDrawer(viewport).draw(card, fight, spot, territory -> new Point());
    final Rectangle open = placed.bounds();

    assertThat(open.contains(row)).isTrue();
    assertThat(placed.buttons())
        .filteredOn(button -> button.key() instanceof CloseButton)
        .singleElement()
        .satisfies(arrow -> assertThat(row.contains(arrow.bounds())).isTrue());
    assertThat(new Rectangle(viewport).contains(open)).isTrue();
    if (fightY > 5) {
      assertThat(open.intersects(units)).isFalse();
    }

    card.goBack(60_000);
    card.close();
    assertThat(newDrawer(viewport).drawBadge(card, fight, spot).bounds()).isEqualTo(row);
  }

  @Test
  void theLatestBattlesThatFitAreListedInTheirOrder() {
    final List<BattleCard> battles =
        Stream.generate(() -> newCard(allKindsOfUnits().subList(0, 2))).limit(9).toList();

    final List<PlacedCard> list = newDrawer(new Dimension(600, 150)).drawList(battles);

    assertThat(list).hasSizeBetween(2, 8);
    assertThat(list)
        .extracting(PlacedCard::card)
        .containsExactlyElementsOf(battles.subList(9 - list.size(), 9));
    assertThat(list.getLast().bounds().getMaxY()).isLessThanOrEqualTo(150);
    assertThat(list.get(1).bounds().y).isGreaterThan((int) list.get(0).bounds().getMaxY());
  }

  private BattleCardDrawer newDrawer(final Dimension viewport) {
    return newDrawer(viewport, new ArrayList<>());
  }

  private BattleCardDrawer newDrawer(final Dimension viewport, final List<String> flagsShown) {
    return newDrawer(
        new BufferedImage(viewport.width, viewport.height, BufferedImage.TYPE_INT_ARGB),
        viewport,
        flagsShown);
  }

  private BattleCardDrawer newDrawer(
      final BufferedImage image, final Dimension viewport, final List<String> flagsShown) {
    return newDrawer(image, viewport, flagsShown, new ArrayList<>(), 60_000);
  }

  private BattleCardDrawer newDrawer(
      final BufferedImage image,
      final Dimension viewport,
      final List<String> flagsShown,
      final List<String> diceShown,
      final long now) {
    final BufferedImage picture = new BufferedImage(40, 40, BufferedImage.TYPE_INT_ARGB);
    return new BattleCardDrawer(
        image.createGraphics(),
        new BattleCardDrawer.Pictures(
            (value, type) -> {
              diceShown.add(value + " " + type);
              return picture;
            },
            (value, type) -> diceDrawnAsLines,
            unit -> picture,
            player -> {
              flagsShown.add(player);
              return picture;
            },
            (type, owner, count) -> count + " " + type.getName() + " of " + owner.getName()),
        6,
        viewport,
        now,
        (question, button) -> {},
        (card, button) -> {});
  }

  private PlacedCard draw(final BattleCard card, final Dimension viewport) {
    return draw(card, viewport, new Rectangle(200, 200, 50, 50), new BattleCardSpot());
  }

  private PlacedCard draw(
      final BattleCard card,
      final Dimension viewport,
      final Rectangle fight,
      final BattleCardSpot spot) {
    return newDrawer(viewport)
        .draw(
            card,
            new BattleCardSpot.Fight(fight, List.of(fight), new Point()),
            spot,
            territory -> new Point2D.Double());
  }

  private static List<CardButton> lossButtons(final PlacedCard placed) {
    return placed.buttons().stream()
        .filter(button -> button.key() instanceof BattleCardDrawer.LossButton)
        .toList();
  }

  private static Map<AnswerKind, Rectangle> answerButtons(final PlacedCard placed) {
    final Map<AnswerKind, Rectangle> buttons = new EnumMap<>(AnswerKind.class);
    for (final CardButton button : placed.buttons()) {
      if (button.key() instanceof BattleCardDrawer.AnswerButton(Object key)
          && key instanceof final BattleQuestion.Answer answer) {
        buttons.put(answer.kind(), button.bounds());
      }
    }
    return buttons;
  }

  private static Rectangle okButton(final PlacedCard placed) {
    return answerButtons(placed).get(AnswerKind.MAIN);
  }

  @Test
  void theOptionsToFightToTheEndKeepTheirPlaceWhileFighting() {
    final BattleCard card = askForLosses(allKindsOfUnits().subList(0, 6));
    card.setFightOptions(fightOptions());
    final BattleCardSpot spot = new BattleCardSpot();
    final Dimension viewport = new Dimension(1200, 900);
    final Rectangle fight = new Rectangle(200, 200, 50, 50);
    final PlacedCard asked = draw(card, viewport, fight, spot);
    final Rectangle gear = gearOn(asked);
    assertThat(answerButtons(asked).values()).noneMatch(gear::intersects);
    assertThat(asked.bounds().contains(gear)).isTrue();

    final BattleQuestion question = card.getOpenQuestion().orElseThrow();
    card.setFightingToTheEnd(Side.OFFENSE);
    card.answer(question, question.getSuggestedAnswer(), 60_000);

    assertThat(gearOn(draw(card, viewport, fight, spot))).isEqualTo(gear);
  }

  @Test
  void aDefenderIsOfferedOnlyTheOrderOfLosses() {
    assertThat(fightOptions().offeredTo(Side.DEFENSE)).containsExactly(Option.DEFENDER_LOSS_ORDER);
    assertThat(fightOptions().offeredTo(Side.OFFENSE))
        .doesNotContain(Option.DEFENDER_LOSS_ORDER)
        .hasSize(Option.values().length - 1);
  }

  private static FightOptions fightOptions() {
    return new FightOptions(EnumSet.allOf(Option.class), () -> {});
  }

  private static Rectangle gearOn(final PlacedCard placed) {
    return placed.buttons().stream()
        .filter(button -> button.key() instanceof BattleCardDrawer.OptionsButton)
        .findFirst()
        .orElseThrow()
        .bounds();
  }
}
