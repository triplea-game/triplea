package games.strategy.engine.framework;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.Change;
import games.strategy.engine.data.CompositeChange;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.IAttachment;
import games.strategy.engine.data.MutableProperty;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.history.HistoryWriter;
import games.strategy.triplea.Constants;
import games.strategy.triplea.delegate.battle.IBattle;
import games.strategy.triplea.delegate.data.BattleRecords;
import games.strategy.triplea.xml.TestMapGameData;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.ObjIntConsumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.triplea.io.IoUtils;

/** A difference that is overlooked here would lose that part of the game. */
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
                    .getCanNotTarget()));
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
