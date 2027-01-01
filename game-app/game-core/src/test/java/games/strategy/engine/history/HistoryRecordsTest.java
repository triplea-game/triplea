package games.strategy.engine.history;

import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.strategy.engine.data.Change;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.ObjectGraphDiff;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.GameDataManager.Options.HistoryCopyMode;
import games.strategy.engine.framework.GameDataUtils;
import games.strategy.triplea.delegate.DiceRoll;
import games.strategy.triplea.delegate.Die;
import games.strategy.triplea.delegate.Die.DieType;
import games.strategy.triplea.delegate.data.PlacementDescription;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.FieldSource;

class HistoryRecordsTest {
  /** Every type of record and of data shown with an event. The game has none of these units. */
  private static final List<String> SAMPLES =
      Stream.of(
              "{'node':'round','number':2}",
              "{'node':'step','name':'gameInitDelegate','delegate':'initDelegate','player':null,"
                  + "'title':'Initializing Delegates'}",
              "{'node':'event','title':'Adding original owners','data':null}",
              "{'node':'step','name':'germanBattle','delegate':'battle','player':'Germans',"
                  + "'title':'Combat'}",
              "{'change':'territoryOwner','territory':'Germany','newOwner':'Russians',"
                  + "'oldOwner':'Germans'}",
              "{'node':'event','title':'Battle in Germany',"
                  + "'data':{'type':'territory','territory':'Germany'}}",
              "{'node':'child','title':'Dice','data':{'type':'dice',"
                  + "'rolls':[{'value':0,'rolledAt':1,'type':'HIT'},"
                  + "{'value':5,'rolledAt':1,'type':'MISS'},"
                  + "{'value':2,'rolledAt':-1,'type':'IGNORED'}],"
                  + "'hits':1,'expectedHits':'0.3333333333333333','player':'Germans'}}",
              "{'node':'child','title':'Dice of an old release','data':{'type':'dice','rolls':[],"
                  + "'hits':0,'expectedHits':'0.0','player':null}}",
              "{'node':'child','title':'Casualties','data':{'type':'units','units':["
                  + "{'type':'infantry','owner':'Germans','ids':["
                  + "'00000000-0000-0000-0000-000000000001',"
                  + "'00000000-0000-0000-0000-000000000002']},"
                  + "{'type':'infantry','owner':'Russians','ids':["
                  + "'00000000-0000-0000-0000-000000000003']},"
                  + "{'type':'armour','owner':'Russians','ids':["
                  + "'00000000-0000-0000-0000-000000000004']}]}}",
              "{'change':'territoryOwner','territory':'Germany','newOwner':'Germans',"
                  + "'oldOwner':'Russians'}",
              "{'node':'child','title':'Nobody left','data':{'type':'units','units':[]}}",
              "{'node':'event','title':'Scrambled unit returns','data':{'type':'unit','units':["
                  + "{'type':'fighter','owner':'Germans','ids':["
                  + "'00000000-0000-0000-0000-000000000005']}]}}",
              "{'node':'event','title':'Move','data':{'type':'move','units':["
                  + "{'type':'fighter','owner':'Germans','ids':["
                  + "'00000000-0000-0000-0000-000000000005']}],"
                  + "'route':['Germany','Eastern Europe','Ukraine S.S.R.']}}",
              "{'node':'event','title':'Placement','data':{'type':'placement','units':["
                  + "{'type':'fighter','owner':'Germans','ids':["
                  + "'00000000-0000-0000-0000-000000000005']}],"
                  + "'territory':'Germany'}}")
          .map(HistoryRecordsTest::json)
          .toList();

  private final GameData data = TestMapGameData.REVISED.getGameData();
  private final HistoryRecords records = new HistoryRecords(new GameRefResolver(data));
  private final Territory germany = territory("Germany", data);
  private final UnitType infantry = data.getUnitTypeList().getUnitTypeOrThrow("infantry");

  /** Saves hold these labels and fields, so a change to them makes existing saves unreadable. */
  @Test
  void samplesAreWrittenAsTheyWereRead() {
    SAMPLES.forEach(this::add);

    assertThat(records.writeAll()).map(JsonObject::toString).containsExactlyElementsOf(SAMPLES);
  }

  @Test
  void everythingShownWithEventsSurvives() {
    final List<Unit> units = List.copyOf(germany.getUnits());
    startStep();

    for (final Object shown :
        List.of(
            germany,
            units.get(0),
            units,
            Set.of(units.get(0)),
            List.of(),
            new MoveDescription(units, new Route(germany, territory("Eastern Europe", data))),
            new PlacementDescription(units, germany),
            new DiceRoll(
                List.of(new Die(0, 3, DieType.HIT), new Die(5, 2, DieType.MISS), new Die(4)),
                1,
                0.1 + 0.2,
                "Germans"))) {
      add(records.writeEvent("event", shown).toString());

      final Object read = ((Event) data.getHistory().getLastNode()).getRenderingData();
      assertThat(ObjectGraphDiff.between(shown, read)).as(shown.toString()).isEmpty();
    }
  }

  @Test
  void dataThatNoEventHasIsNotWritten() {
    assertNotWritten(5, "Cannot save history details of class java.lang.Integer");
    assertNotWritten(List.of(germany), "Cannot save history details with Germany");
  }

  @Test
  void moveWithTransportsIsNotWritten() {
    final Unit unit = infantry.create(germans(data));
    final Unit transport =
        data.getUnitTypeList().getUnitTypeOrThrow("transport").create(germans(data));
    final MoveDescription move =
        new MoveDescription(
            List.of(unit),
            new Route(germany, territory("5 Sea Zone", data)),
            Map.of(unit, transport));

    assertNotWritten(move, "Cannot save the transports of a move: " + move);
  }

  private void assertNotWritten(final Object shown, final String message) {
    assertThatThrownBy(() -> records.writeEvent("event", shown)).hasMessage(message);
  }

  @ParameterizedTest
  @FieldSource("SAMPLES")
  void missingFieldIsRefused(final String sample) {
    startStep();
    for (int i = 0; i < countFields(sample); i++) {
      final String incomplete = withoutField(sample, i);

      assertThatThrownBy(() -> add(incomplete)).as(incomplete).isInstanceOf(RuntimeException.class);
      assertThat(data.getHistory().getLastNode()).as(incomplete).isInstanceOf(Step.class);
    }
  }

  private static int countFields(final String json) {
    return objectsIn(parse(json)).mapToInt(JsonObject::size).sum();
  }

  private static String withoutField(final String json, final int index) {
    final JsonObject copy = parse(json);
    int first = 0;
    for (final JsonObject object : objectsIn(copy).toList()) {
      if (index < first + object.size()) {
        object.remove(List.copyOf(object.keySet()).get(index - first));
        return copy.toString();
      }
      first += object.size();
    }
    throw new IllegalArgumentException("no field " + index);
  }

  private static Stream<JsonObject> objectsIn(final JsonElement json) {
    if (json.isJsonArray()) {
      return json.getAsJsonArray().asList().stream().flatMap(HistoryRecordsTest::objectsIn);
    }
    if (!json.isJsonObject()) {
      return Stream.empty();
    }
    return Stream.concat(
        Stream.of(json.getAsJsonObject()),
        json.getAsJsonObject().asMap().values().stream().flatMap(HistoryRecordsTest::objectsIn));
  }

  @Test
  void unknownLabelIsRefused() {
    assertRefused(
        "{'node':'games.strategy.engine.history.Event','title':'event','data':null}",
        "Unknown history node: games.strategy.engine.history.Event");
    assertRefused(
        "{'node':'event','title':'event','data':{'type':'java.util.ArrayList'}}",
        "Unknown type of history details: java.util.ArrayList");
  }

  @Test
  void unknownEntityIsRefused() {
    assertRefused(
        "{'node':'event','title':'event','data':{'type':'territory','territory':'Atlantis'}}",
        "Save refers to an unknown TERRITORY: Atlantis");
    assertRefused(
        "{'node':'event','title':'event','data':{'type':'units','units':["
            + "{'type':'elephant','owner':'Germans','ids':[]}]}}",
        "Save refers to an unknown UNIT_TYPE: elephant");
    assertRefused(
        "{'node':'step','name':'germanBattle','delegate':'battle','player':'Romans',"
            + "'title':'Combat'}",
        "Save refers to an unknown PLAYER: Romans");
  }

  @Test
  void unitWithTheIdOfAnotherTypeIsRefused() {
    final Unit unit = infantry.create(germans(data));
    assertRefused(
        "{'node':'event','title':'event','data':{'type':'units','units':["
            + "{'type':'armour','owner':'Germans','ids':['"
            + unit.getId()
            + "']}]}}",
        "Unit " + unit.getId() + " is a infantry, not a armour");
  }

  private void assertRefused(final String record, final String message) {
    startStep();
    assertThatThrownBy(() -> add(json(record))).hasMessage(message);
    assertThat(data.getHistory().getLastNode()).isInstanceOf(Step.class);
  }

  /** The history view shows the state of a unit, so an event must not have a copy of it. */
  @Test
  void eventShowsTheUnitsThatALaterChangeAdds() {
    startStep();
    add(
        json(
            "{'node':'event','title':'Germans buy 1 infantry','data':{'type':'units','units':["
                + "{'type':'infantry','owner':'Germans','ids':["
                + "'00000000-0000-0000-0000-000000000001']}]}}"));
    final Event purchase = (Event) data.getHistory().getLastNode();

    add(
        json(
            "{'change':'addUnits','player':'Germans','units':["
                + "{'id':'00000000-0000-0000-0000-000000000001','type':'infantry',"
                + "'owner':'Germans'}]}"));

    final Unit added =
        germans(data).getUnits().stream()
            .filter(u -> u.getId().equals(new UUID(0, 1)))
            .findAny()
            .orElseThrow();
    assertThat((List<?>) purchase.getRenderingData()).singleElement().isSameAs(added);
  }

  @Test
  void changeIsPerformedInTheRoundAndStepItWasMadeIn() {
    data.getSequence().setRoundOffset(3);
    add(json("{'node':'round','number':5}"));
    add(
        json(
            "{'node':'step','name':'germanBattle','delegate':'battle','player':'Germans',"
                + "'title':'Combat'}"));

    add(
        json(
            "{'change':'relationship','player1':'Germans','player2':'Russians',"
                + "'newRelationship':'default_allied_relation',"
                + "'oldRelationship':'default_war_relation'}"));

    assertThat(
            data.getRelationshipTracker()
                .getRoundRelationshipWasCreated(germans(data), russians(data)))
        .isEqualTo(5);
    assertThat(data.getSequence().getRound()).isEqualTo(5);
    assertThat(data.getSequence().getStep().getName()).isEqualTo("germanBattle");
  }

  /** While viewed, a history performs added changes itself, so they would be performed twice. */
  @Test
  void viewedHistoryIsRefused() {
    startStep();
    data.getHistory().enableSeeking(null);

    assertThatThrownBy(() -> add(SAMPLES.get(0))).isInstanceOf(IllegalStateException.class);
  }

  /** A step without events is not kept, but its changes are. */
  @Test
  void changeOutsideOfAnyEventIsReadAsFromJavaSave() {
    final GameData gameAtStart = clone(HistoryCopyMode.NONE);
    gameAtStart.setHistory(new History(gameAtStart));
    final HistoryWriter writer = data.getHistory().getHistoryWriter();
    final Change change = ChangeFactory.changeOwner(germany, russians(data));
    data.performChange(change);
    writer.startNextRound(1);
    writer.startNextStep("germanTech", "tech", germans(data), "Tech");
    writer.addChange(change);
    writer.startNextStep("germanBattle", "battle", germans(data), "Combat");
    writer.startEvent("Battle");

    final HistoryRecords copy = new HistoryRecords(new GameRefResolver(gameAtStart));
    records.writeAll().forEach(copy::add);

    assertThat(
            HistoryDiff.between(
                clone(HistoryCopyMode.REFERENCE).getHistory(),
                gameAtStart.getHistory(),
                "GameSequence.currentIndex"))
        .isEmpty();
  }

  private GameData clone(final HistoryCopyMode historyCopyMode) {
    return GameDataUtils.cloneGameData(
            data, GameDataManager.Options.builder().withHistoryCopyMode(historyCopyMode).build())
        .orElseThrow();
  }

  private void startStep() {
    data.getHistory()
        .getHistoryWriter()
        .startNextStep("germanBattle", "battle", germans(data), "Combat");
  }

  /** Goes through text, as a save does. */
  private void add(final String record) {
    records.add(parse(record));
  }

  private static JsonObject parse(final String json) {
    return JsonParser.parseString(json).getAsJsonObject();
  }

  /** JSON with single quotes is easier to read in Java. */
  private static String json(final String json) {
    return json.replace('\'', '"');
  }
}
