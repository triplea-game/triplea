package games.strategy.engine.framework;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.gson.JsonParser;
import games.strategy.engine.data.Change;
import games.strategy.engine.data.CompositeChange;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.IAttachment;
import games.strategy.engine.data.MutableProperty;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.TerritoryEffect;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.SaverSupport;
import games.strategy.engine.delegate.IDelegate;
import games.strategy.engine.history.HistoryWriter;
import games.strategy.triplea.Constants;
import games.strategy.triplea.attachments.TerritoryAttachment;
import games.strategy.triplea.delegate.battle.IBattle;
import games.strategy.triplea.delegate.data.BattleRecords;
import games.strategy.triplea.xml.TestMapGameData;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.ObjIntConsumer;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.triplea.io.IoUtils;

/**
 * A difference that is overlooked here would lose that part of the game, because the save then
 * points to its map and doesn't hold the game as well.
 */
class SavedGameDiffTest {
  private final GameData original = TestMapGameData.REVISED.getGameData();
  private final GameData copy;

  SavedGameDiffTest() throws Exception {
    // no player has any of it
    original.getResourceList().addResource(new Resource("ore", original));
    copy =
        IoUtils.readFromMemory(
                IoUtils.writeToMemory(os -> GameDataManager.saveGame(os, original)),
                GameDataManager::loadGame)
            .orElseThrow();
    original.setAttachmentOrderAndValues(null);
  }

  @ParameterizedTest
  @MethodSource({"alterations", "alterationsThatHashesLeaveOut"})
  void differenceIsFound(final Consumer<GameData> alteration) {
    assertThat(SavedGameDiff.between(original, copy)).isEmpty();

    alteration.accept(copy);

    assertThat(SavedGameDiff.between(original, copy)).isNotEmpty();
  }

  @ParameterizedTest
  @MethodSource("alterations")
  void hashesOfAlteredGameAreDifferent(final Consumer<GameData> alteration) {
    assertThat(SavedGameDiff.hashFields(copy)).isEqualTo(SavedGameDiff.hashFields(original));

    alteration.accept(copy);

    assertThat(SavedGameDiff.hashFields(copy)).isNotEqualTo(SavedGameDiff.hashFields(original));
  }

  static Stream<Named<Consumer<GameData>>> alterations() {
    return Stream.of(
        Named.of(
            "hits of a unit",
            data ->
                data.getMap()
                    .getTerritoryOrNull("Germany")
                    .getUnits()
                    .iterator()
                    .next()
                    .setHits(1)),
        Named.of(
            "unit in another place",
            data ->
                data.getMap()
                    .getTerritoryOrNull("Germany")
                    .getUnitCollection()
                    .remove(
                        data.getMap().getTerritoryOrNull("Germany").getUnits().iterator().next())),
        Named.of(
            "owner of a territory",
            data ->
                data.getMap()
                    .getTerritoryOrNull("Germany")
                    .setOwner(data.getPlayerList().getPlayerId("Russians"))),
        Named.of(
            "resources",
            data ->
                germans(data)
                    .getResources()
                    .addResource(data.getResourceList().getResourceOrThrow("PUs"), 1)),
        Named.of("game option", data -> data.getProperties().set("some property", "value")),
        Named.of("round", data -> data.getSequence().setRound(2)),
        Named.of("run count of a step", data -> data.getSequence().getStep(3).incrementRunCount()),
        Named.of("technology", data -> germans(data).getTechAttachment().setGenericTech("t", true)),
        Named.of(
            "movement of a unit",
            data -> unitsInGermany(data).get(0).setAlreadyMoved(BigDecimal.ONE)),
        Named.of(
            "transport of a unit",
            data -> unitsInGermany(data).get(0).setTransportedBy(unitsInGermany(data).get(1))),
        Named.of(
            "attachment",
            data ->
                setProperty(germany(data).getAttachment("territoryAttachment"), "production", 1)),
        Named.of(
            "relationship",
            data ->
                data.getRelationshipTracker()
                    .setRelationship(
                        germans(data),
                        data.getPlayerList().getPlayerId("Russians"),
                        data.getRelationshipTypeList().getNullRelation())),
        Named.of(
            "battle records",
            data ->
                data.getBattleRecordsList().getBattleRecordsMap().put(1, recordsOfOneBattle(data))),
        Named.of(
            "version of the map",
            data -> data.setStartedFrom("another", data.getStartingUnitIds())));
  }

  static Stream<Named<Consumer<GameData>>> alterationsThatHashesLeaveOut() {
    return Stream.of(
        Named.of("history", data -> data.getHistory().getHistoryWriter().startNextRound(1)),
        Named.of(
            "unit that only the copy has",
            data -> data.getUnitTypeList().getUnitTypeOrThrow("infantry").create(1, germans(data))),
        Named.of(
            "state of a delegate",
            data ->
                data.getBattleDelegate()
                    .getBattleTracker()
                    .addNoBombardAllowedFromHere(data.getMap().getTerritoryOrNull("Germany"))),
        Named.of(
            "displayed name of a delegate",
            data -> data.getMoveDelegate().initialize("move", "another name")));
  }

  @ParameterizedTest
  @MethodSource
  void valueWithoutEffectIsNoDifference(final Consumer<GameData> alteration) {
    alteration.accept(original);

    assertThat(SavedGameDiff.hashFields(copy)).isEqualTo(SavedGameDiff.hashFields(original));
    assertThat(SavedGameDiff.between(original, copy)).isEmpty();
  }

  @SuppressWarnings("unused")
  static Stream<Named<Consumer<GameData>>> valueWithoutEffectIsNoDifference() {
    return Stream.of(
        Named.of("cached technology", data -> germans(data).getTechAttachment()),
        Named.of(
            "cached production rules", data -> germans(data).getProductionFrontier().getRules()),
        Named.of(
            "cached targets",
            data ->
                data.getUnitTypeList()
                    .getUnitTypeOrThrow("submarine")
                    .getUnitAttachment()
                    .getCanNotTarget()),
        Named.of(
            "unit that was never placed",
            data ->
                data.getUnitTypeList().getUnitTypeOrThrow("infantry").create(1, germans(data))));
  }

  @ParameterizedTest
  @MethodSource
  void valueThatIsMissingInTheCopyIsFound(final Consumer<GameData> alteration) {
    alteration.accept(original);

    assertThat(SavedGameDiff.between(original, copy)).isNotEmpty();
  }

  @SuppressWarnings("unused")
  static Stream<Named<Consumer<GameData>>> valueThatIsMissingInTheCopyIsFound() {
    return Stream.of(
        Named.of("game option", data -> data.getProperties().set("some property", "value")),
        Named.of(
            "alliance", data -> data.getAllianceTracker().addToAlliance(germans(data), "new")));
  }

  @ParameterizedTest
  @MethodSource
  void anotherValueInTheSamePlaceIsFound(final ObjIntConsumer<GameData> setNumber) {
    setNumber.accept(original, 1);

    setNumber.accept(copy, 2);

    assertThat(SavedGameDiff.between(original, copy)).isNotEmpty();
  }

  @SuppressWarnings("unused")
  static Stream<Named<ObjIntConsumer<GameData>>> anotherValueInTheSamePlaceIsFound() {
    return Stream.of(
        Named.of(
            "array",
            (data, number) ->
                setProperty(
                    data.getUnitTypeList().getUnitTypeOrThrow("infantry").getUnitAttachment(),
                    "unitPlacementRestrictions",
                    new String[] {"sea zone " + number})),
        Named.of(
            "part of a change",
            (data, number) -> addToHistory(data, new CompositeChange(changeOfPus(data, number)))),
        Named.of(
            "kind of change",
            (data, number) ->
                addToHistory(
                    data, number == 1 ? ChangeFactory.EMPTY_CHANGE : changeOfPus(data, number))));
  }

  /** A player without a tech attachment in the map makes one, which only a cache holds. */
  @Test
  void technologyOfPlayerWithoutTechAttachmentIsCompared() {
    for (final GameData data : List.of(original, copy)) {
      germans(data).getTechAttachment();
      germans(data).removeAttachment(Constants.TECH_ATTACHMENT_NAME);
    }
    assertThat(SavedGameDiff.between(original, copy)).isEmpty();

    germans(copy).getTechAttachment().setGenericTech("t", true);

    assertThat(SavedGameDiff.between(original, copy)).isNotEmpty();
  }

  /**
   * Another computer must get the same hashes, so none of these may ever differ. The fields hold a
   * number, a map of sets, entities, and a pair of players as a key.
   */
  @ParameterizedTest
  @CsvSource({
    "UnitAttachment.movement, 2f60f3",
    "GameMap.connections, 32b2fd",
    "ProductionFrontier.rules, a9fe3c",
    "RelationshipTracker.relationships, dbf946",
  })
  void hashIsTheSameEverywhere(final String field, final String hash) {
    assertThat(SavedGameDiff.hashFields(original)).containsEntry(field, hash);
  }

  /** Alters the text of a save instead of the game, as tests can't reach what a battle holds. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      textBlock =
          """
          minimap_sea_battle_selecting_casualties | "whoWon":"NOT_FINISHED","attackerLostTuv":0 | "whoWon":"NOT_FINISHED","attackerLostTuv":1
          minimap_sea_battle_selecting_casualties | "MARK_CASUALTIES","shared":[0,1],"arguments":["OFFENSE" | "MARK_CASUALTIES","shared":[0,1],"arguments":["DEFENSE"
          minimap_move_before_aa_roll             | "dice":null | "dice":{"rolls":[],"hits":0,"expectedHits":"0","player":"Russians"}
          """)
  void differenceInUnfinishedBattleOrMoveIsFound(
      final String saveName, final String oldText, final String newText) throws Exception {
    final GameData game = readDelegatesFromText(saveName, text -> text);
    assertThat(SavedGameDiff.between(game, readDelegatesFromText(saveName, text -> text)))
        .isEmpty();

    final GameData altered =
        readDelegatesFromText(saveName, text -> text.replace(oldText, newText));

    assertThat(SavedGameDiff.between(game, altered)).isNotEmpty();
  }

  private static GameData readDelegatesFromText(
      final String saveName, final UnaryOperator<String> alteration) throws IOException {
    final GameData data;
    try (InputStream in =
        SavedGameDiffTest.class.getResourceAsStream("/save-games/2026-12_" + saveName + ".tsvg")) {
      data = GameDataManager.loadGame(in).orElseThrow();
    }
    final GameRefResolver refs = new GameRefResolver(data);
    for (final IDelegate delegate : data.getDelegates()) {
      final String text = SaverSupport.writeNested(delegate.saveState(), refs).toString();
      delegate.loadState(
          SaverSupport.readNested(
              JsonParser.parseString(alteration.apply(text)).getAsJsonObject(), refs));
    }
    return data;
  }

  /** Accepting what undoing leaves behind must not hide anything that the save would lose. */
  @ParameterizedTest
  @MethodSource({"alterations", "alterationsOfGameThatWasTakenBack"})
  void differenceFromGameThatWasTakenBackIsFound(final Consumer<GameData> alteration) {
    assertThat(SavedGameDiff.betweenTakenBack(original, copy)).isEmpty();

    alteration.accept(original);

    assertThat(SavedGameDiff.betweenTakenBack(original, copy)).as("lost").isNotEmpty();
    assertThat(SavedGameDiff.betweenTakenBack(copy, original)).as("added").isNotEmpty();
  }

  /** Accepting what an old release saved in another way must not hide anything that is lost. */
  @ParameterizedTest
  @MethodSource("alterationsOfConvertedGame")
  void differenceFromGameThatWasConvertedIsFound(final Consumer<GameData> alteration) {
    assertThat(SavedGameDiff.betweenConverted(original, copy)).isEmpty();

    alteration.accept(copy);

    assertThat(SavedGameDiff.betweenConverted(original, copy)).isNotEmpty();
  }

  /** A game that was saved from its history has records with territories of the first game. */
  @Test
  void battleRecordOfTheSameTerritoryInAnotherGameIsNoDifferenceForConvertedGame() {
    final GameData otherGame = TestMapGameData.REVISED.getGameData();
    original.getBattleRecordsList().getBattleRecordsMap().put(1, recordsOfOneBattle(otherGame));
    copy.getBattleRecordsList().getBattleRecordsMap().put(1, recordsOfOneBattle(copy));

    assertThat(SavedGameDiff.betweenConverted(original, copy)).isEmpty();
  }

  static Stream<Named<Consumer<GameData>>> alterationsOfConvertedGame() {
    return Stream.concat(
        // the original doesn't tell the version of its map
        alterations().filter(alteration -> !alteration.getName().equals("version of the map")),
        Stream.of(
            Named.of(
                "option of a player",
                data ->
                    data.getProperties()
                        .getPlayerPropertyOrThrow("Germans Income Percentage")
                        .validateAndSet(150)),
            Named.of(
                "unit that can evade",
                data ->
                    setProperty(
                        data.getUnitTypeList().getUnitTypeOrThrow("infantry").getUnitAttachment(),
                        "canEvade",
                        true)),
            Named.of(
                "connection",
                data ->
                    data.getMap()
                        .addConnection(territory(data, "Germany"), territory(data, "Japan"))),
            Named.of(
                "cost of a unit",
                data ->
                    germans(data)
                        .getProductionFrontier()
                        .getRules()
                        .get(0)
                        .addCost(data.getResourceList().getResourceOrThrow("PUs"), 1))));
  }

  static Stream<Named<Consumer<GameData>>> alterationsOfGameThatWasTakenBack() {
    return Stream.of(
        Named.of("history", data -> data.getHistory().getHistoryWriter().startNextRound(1)),
        Named.of("game option of 0", data -> data.getProperties().set("some property", 0)),
        Named.of(
            "alliance", data -> data.getAllianceTracker().addToAlliance(germans(data), "new")));
  }

  @ParameterizedTest
  @MethodSource
  void undoneChangeIsNoDifference(final Function<GameData, Change> newChange) {
    original.getSequence().setRound(3);
    copy.getSequence().setRound(3);
    final Change change = newChange.apply(original);

    original.performChange(change);
    assertThat(SavedGameDiff.betweenTakenBack(original, copy)).isNotEmpty();
    original.performChange(change.invert());

    assertThat(SavedGameDiff.between(original, copy)).as("not taken back").isNotEmpty();
    assertThat(SavedGameDiff.betweenTakenBack(original, copy)).isEmpty();
  }

  @SuppressWarnings("unused")
  static Stream<Named<Function<GameData, Change>>> undoneChangeIsNoDifference() {
    return Stream.of(
        Named.of(
            "move, which puts the unit at the end of its territory",
            data ->
                ChangeFactory.moveUnits(
                    territory(data, "Germany"),
                    territory(data, "Karelia S.S.R."),
                    List.of(territory(data, "Germany").getUnits().iterator().next()))),
        Named.of(
            "first income of a resource, which leaves 0 of it",
            data ->
                ChangeFactory.changeResourcesChange(
                    germans(data), data.getResourceList().getResourceOrThrow("ore"), 5)),
        Named.of(
            "first effect of a territory, which leaves an empty list",
            data ->
                ChangeFactory.attachmentPropertyChange(
                    TerritoryAttachment.get(territory(data, "Germany")).orElseThrow(),
                    List.of(new TerritoryEffect("snow", data)),
                    "territoryEffect")),
        Named.of(
            "new relationship, which leaves one that began this round",
            data ->
                ChangeFactory.relationshipChange(
                    germans(data),
                    data.getPlayerList().getPlayerId("Russians"),
                    data.getRelationshipTypeList().getDefaultWarRelationship(),
                    data.getRelationshipTypeList().getDefaultAlliedRelationship())),
        Named.of(
            "first battle of a round, which leaves empty records",
            data -> ChangeFactory.addBattleRecords(recordsOfOneBattle(data), data)));
  }

  private static BattleRecords recordsOfOneBattle(final GameData data) {
    final BattleRecords records = new BattleRecords();
    records.addBattle(germans(data), new UUID(0, 1), germany(data), IBattle.BattleType.NORMAL);
    return records;
  }

  private static Territory territory(final GameData data, final String name) {
    return data.getMap().getTerritoryOrThrow(name);
  }

  private static GamePlayer germans(final GameData data) {
    return data.getPlayerList().getPlayerId("Germans");
  }

  private static Territory germany(final GameData data) {
    return data.getMap().getTerritoryOrNull("Germany");
  }

  private static List<Unit> unitsInGermany(final GameData data) {
    return List.copyOf(germany(data).getUnits());
  }

  private static void setProperty(
      final IAttachment attachment, final String property, final Object value) {
    try {
      attachment.getPropertyOrThrow(property).setValue(value);
    } catch (final MutableProperty.InvalidValueException e) {
      throw new IllegalStateException(e);
    }
  }

  private static void addToHistory(final GameData data, final Change change) {
    final HistoryWriter history = data.getHistory().getHistoryWriter();
    history.startNextRound(1);
    history.startEvent("event");
    history.addChange(change);
  }

  private static Change changeOfPus(final GameData data, final int quantity) {
    return ChangeFactory.changeResourcesChange(
        germans(data), data.getResourceList().getResourceOrThrow(Constants.PUS), quantity);
  }
}
