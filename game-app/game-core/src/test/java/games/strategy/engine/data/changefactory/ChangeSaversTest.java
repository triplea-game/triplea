package games.strategy.engine.data.changefactory;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.toSet;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.withSettings;

import com.google.common.collect.Sets;
import com.google.common.reflect.ClassPath;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import games.strategy.engine.data.Change;
import games.strategy.engine.data.CompositeChange;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.ProductionFrontier;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.TechnologyFrontier;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitHitsChange;
import games.strategy.engine.data.UnitHolderType;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.ObjectGraphDiff;
import games.strategy.triplea.attachments.TechAttachment;
import games.strategy.triplea.attachments.UnitAttachment;
import games.strategy.triplea.delegate.TechAdvance;
import games.strategy.triplea.delegate.battle.BattleResults;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.delegate.battle.IBattle.WhoWon;
import games.strategy.triplea.delegate.data.BattleRecord.BattleResultDescription;
import games.strategy.triplea.delegate.data.BattleRecords;
import games.strategy.triplea.xml.TestMapGameData;
import java.io.IOException;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockMakers;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.triplea.java.collections.IntegerMap;

class ChangeSaversTest {
  private static final GameData data = TestMapGameData.REVISED.getGameData();
  private static final GameRefResolver refs = new GameRefResolver(data);
  private static final GamePlayer russians = data.getPlayerList().getPlayerId("Russians");
  private static final GamePlayer germans = data.getPlayerList().getPlayerId("Germans");
  private static final Territory germany = data.getMap().getTerritoryOrNull("Germany");
  private static final UnitType infantry = data.getUnitTypeList().getUnitTypeOrThrow("infantry");

  /** At least one of every class of change that is not deprecated. */
  static List<Change> samples() {
    final List<Unit> units = List.copyOf(germany.getUnits()).subList(0, 2);
    final Unit unit = units.get(0);
    // The second unit has another owner now, as units do that were captured since.
    final Map<UUID, String> owners =
        Map.of(units.get(0).getId(), "Germans", units.get(1).getId(), "Russians");
    final Resource pus = data.getResourceList().getResourceOrThrow("PUs");
    final ProductionFrontier frontier = germans.getProductionFrontier();
    final TechnologyFrontier techFrontier =
        germans.getTechnologyFrontierList().getFrontiers().get(0);
    final TechAdvance tech = techFrontier.getTechs().get(0);
    final UnitAttachment unitAttachment = infantry.getUnitAttachment();
    final TechAttachment techAttachment = germans.getTechAttachment();
    techAttachment.setGenericTech("some tech", false);
    return List.of(
        ChangeFactory.EMPTY_CHANGE,
        new CompositeChange(List.of(ChangeFactory.changeOwner(germany, russians))),
        ChangeFactory.changeOwner(germany, russians),
        new OwnerChange("Germany", null, "Germans"),
        ChangeFactory.changeOwner(units, russians, germany),
        new AddUnits("Germany", UnitHolderType.TERRITORY, units, owners),
        new AddUnits("Germans", UnitHolderType.PLAYER, units, owners),
        new RemoveUnits("Germany", UnitHolderType.TERRITORY, units, owners),
        ChangeFactory.unitPropertyChange(unit, BigDecimal.TWO, Unit.PropertyName.ALREADY_MOVED),
        ChangeFactory.unitPropertyChange(unit, germany, Unit.PropertyName.UNLOADED_TO),
        ChangeFactory.unitsHit(new IntegerMap<>(Map.of(unit, 1)), List.of(germany)),
        ChangeFactory.bombingUnitDamage(new IntegerMap<>(Map.of(unit, 3)), List.of(germany)),
        ChangeFactory.changeResourcesChange(germans, pus, -7),
        ChangeFactory.relationshipChange(
            germans,
            russians,
            data.getRelationshipTypeList().getDefaultWarRelationship(),
            data.getRelationshipTypeList().getDefaultAlliedRelationship()),
        ChangeFactory.changePlayerWhoAmIChange(germans, "Human:Alice"),
        new ProductionFrontierChange("production", "productionIndustrialTechnology", "Germans"),
        ChangeFactory.addProductionRule(frontier.getRules().get(0), frontier),
        ChangeFactory.removeProductionRule(frontier.getRules().get(0), frontier),
        ChangeFactory.addAvailableTech(techFrontier, tech, germans),
        ChangeFactory.removeAvailableTech(techFrontier, tech, germans),
        ChangeFactory.attachmentPropertyChange(unitAttachment, "2", "movement", true),
        ChangeFactory.attachmentPropertyReset(unitAttachment, "attack"),
        ChangeFactory.attachmentPropertyReset(unitAttachment, "attack").invert(),
        ChangeFactory.genericTechChange(techAttachment, true, "some tech"),
        ChangeFactory.setProperty("EditMode", true, data),
        ChangeFactory.setProperty("Bid Spent", 5, data),
        ChangeFactory.addBattleRecords(battleRecords(units), data),
        ChangeFactory.addBattleRecords(battleRecords(units), data).invert());
  }

  private static BattleRecords battleRecords(final Collection<Unit> survivors) {
    final BattleRecords records = new BattleRecords();
    final UUID finished = UUID.randomUUID();
    records.addBattle(germans, finished, germany, BattleType.NORMAL);
    records.addResultToBattle(
        germans,
        finished,
        russians,
        3,
        6,
        BattleResultDescription.CONQUERED,
        new BattleResults(2, survivors, List.of(), WhoWon.ATTACKER, data));
    records.addBattle(germans, UUID.randomUUID(), germany, BattleType.BOMBING_RAID);
    return records;
  }

  @ParameterizedTest
  @MethodSource("samples")
  void everyFieldSurvives(final Change change) {
    final Change read = ChangeSavers.read(write(change), refs);

    assertThat(ObjectGraphDiff.between(change, read)).isEmpty();
  }

  /** A reader or writer that mixes up two fields goes unnoticed if the samples have them equal. */
  @Test
  void noTwoFieldsAreEqualInAllSamples() {
    final Map<Set<String>, List<JsonObject>> objectsByFields =
        samples().stream()
            .flatMap(change -> objectsIn(write(change)))
            .collect(groupingBy(JsonObject::keySet));

    objectsByFields.forEach(
        (fields, objects) -> {
          for (final String field : fields) {
            for (final String other : Sets.difference(fields, Set.of(field))) {
              assertThat(objects)
                  .as("one needs different values for " + field + " and " + other)
                  .anyMatch(object -> !object.get(field).equals(object.get(other)));
            }
          }
        });
  }

  @Test
  void everyClassOfChangeHasSampleHere() throws IOException {
    final Set<Class<?>> tested = samples().stream().map(Change::getClass).collect(toSet());
    // Only games of older releases have these, and such a game is not saved as text.
    tested.add(UnitHitsChange.class);
    tested.add(games.strategy.engine.data.BombingUnitDamageChange.class);

    assertThat(tested)
        .as("a new class of change needs a saver in ChangeSavers and a sample in this test")
        .containsExactlyInAnyOrderElementsOf(findChangeClasses());
  }

  private static Set<Class<?>> findChangeClasses() throws IOException {
    return ClassPath.from(Change.class.getClassLoader()).getAllClasses().stream()
        .filter(info -> info.getPackageName().startsWith("games.strategy"))
        .<Class<?>>map(ClassPath.ClassInfo::load)
        .filter(Change.class::isAssignableFrom)
        .filter(type -> !Modifier.isAbstract(type.getModifiers()))
        .filter(ChangeSaversTest::isProductionCode)
        .collect(toSet());
  }

  private static boolean isProductionCode(final Class<?> type) {
    return type.getProtectionDomain()
        .getCodeSource()
        .getLocation()
        .equals(Change.class.getProtectionDomain().getCodeSource().getLocation());
  }

  /** Saves hold these labels, so one that changes makes existing saves unreadable. */
  @Test
  void labelsAreUnchanged() {
    final Map<String, String> labelsByClass = new TreeMap<>();
    samples()
        .forEach(
            change ->
                labelsByClass.put(
                    change.getClass().getSimpleName(), write(change).get("change").getAsString()));

    assertThat(labelsByClass)
        .containsExactlyInAnyOrderEntriesOf(
            Map.ofEntries(
                Map.entry("", "empty"),
                Map.entry("AddAvailableTech", "addAvailableTech"),
                Map.entry("AddBattleRecordsChange", "addBattleRecords"),
                Map.entry("AddProductionRule", "addProductionRule"),
                Map.entry("AddUnits", "addUnits"),
                Map.entry("AttachmentPropertyReset", "attachmentPropertyReset"),
                Map.entry("AttachmentPropertyResetUndo", "attachmentPropertyResetUndo"),
                Map.entry("BombingUnitDamageChange", "unitBombingDamage"),
                Map.entry("ChangeAttachmentChange", "attachmentProperty"),
                Map.entry("ChangeResourceChange", "resource"),
                Map.entry("CompositeChange", "composite"),
                Map.entry("GenericTechChange", "genericTech"),
                Map.entry("ObjectPropertyChange", "unitProperty"),
                Map.entry("OwnerChange", "territoryOwner"),
                Map.entry("PlayerOwnerChange", "unitOwner"),
                Map.entry("PlayerWhoAmIChange", "whoAmI"),
                Map.entry("ProductionFrontierChange", "productionFrontier"),
                Map.entry("RelationshipChange", "relationship"),
                Map.entry("RemoveAvailableTech", "removeAvailableTech"),
                Map.entry("RemoveBattleRecordsChange", "removeBattleRecords"),
                Map.entry("RemoveProductionRule", "removeProductionRule"),
                Map.entry("RemoveUnits", "removeUnits"),
                Map.entry("SetPropertyChange", "gameProperty"),
                Map.entry("UnitDamageReceivedChange", "unitHits")));
  }

  @ParameterizedTest
  @MethodSource("samples")
  void missingFieldIsRefused(final Change change) {
    final int fieldCount = countFields(write(change));
    for (int i = 0; i < fieldCount; i++) {
      final JsonObject json = write(change);
      final String removed = removeField(json, i);

      assertThatThrownBy(() -> ChangeSavers.read(json, refs))
          .as("without " + removed + ": " + json)
          .isInstanceOf(RuntimeException.class);
    }
  }

  /** Counts the fields at any depth. */
  private static int countFields(final JsonObject json) {
    return (int) objectsIn(json).mapToLong(JsonObject::size).sum();
  }

  private static String removeField(final JsonObject json, final int index) {
    int first = 0;
    for (final JsonObject object : objectsIn(json).toList()) {
      if (index < first + object.size()) {
        final String field = List.copyOf(object.keySet()).get(index - first);
        object.remove(field);
        return field;
      }
      first += object.size();
    }
    throw new IllegalArgumentException("no field " + index);
  }

  /** All objects that have fixed fields, so not the maps from unit ids. */
  private static Stream<JsonObject> objectsIn(final JsonElement json) {
    if (json.isJsonArray()) {
      return json.getAsJsonArray().asList().stream().flatMap(ChangeSaversTest::objectsIn);
    }
    if (!json.isJsonObject()) {
      return Stream.empty();
    }
    final Set<String> maps = Set.of("newDamage", "oldDamage", "newOwners", "oldOwners");
    return Stream.concat(
        Stream.of(json.getAsJsonObject()),
        json.getAsJsonObject().entrySet().stream()
            .filter(field -> !maps.contains(field.getKey()))
            .flatMap(field -> objectsIn(field.getValue())));
  }

  /** Gson reads these as 1, 7 and 0. */
  @ParameterizedTest
  @MethodSource("samples")
  void numberThatIsNoIntIsRefused(final Change change) {
    replaceEach(change, JsonPrimitive::isNumber, "1.9", "4294967303", "1e400")
        .forEach(ChangeSaversTest::assertRefused);
  }

  /** Gson reads all of these as true or false. */
  @ParameterizedTest
  @MethodSource("samples")
  void flagThatIsNeitherTrueNorFalseIsRefused(final Change change) {
    replaceEach(change, JsonPrimitive::isBoolean, "1", "'yes'", "'true'", "[true]")
        .forEach(ChangeSaversTest::assertRefused);
  }

  /** Returns a copy of the JSON for each value that matches and each replacement for it. */
  private static Stream<JsonObject> replaceEach(
      final Change change, final Predicate<JsonPrimitive> filter, final String... replacements) {
    final String json = write(change).toString();
    final long count = valuesIn(parse(json), filter).count();
    return IntStream.range(0, (int) count)
        .boxed()
        .flatMap(
            index ->
                Stream.of(replacements)
                    .map(
                        replacement -> {
                          final JsonObject copy = parse(json);
                          valuesIn(copy, filter)
                              .toList()
                              .get(index)
                              .accept(JsonParser.parseString(replacement));
                          return copy;
                        }));
  }

  /** Returns the setter of each value that matches, at any depth. */
  private static Stream<Consumer<JsonElement>> valuesIn(
      final JsonElement json, final Predicate<JsonPrimitive> filter) {
    final Stream<Map.Entry<JsonElement, Consumer<JsonElement>>> children;
    if (json.isJsonObject()) {
      children =
          json.getAsJsonObject().entrySet().stream()
              .map(field -> Map.entry(field.getValue(), field::setValue));
    } else if (json.isJsonArray()) {
      final List<JsonElement> elements = json.getAsJsonArray().asList();
      children =
          IntStream.range(0, elements.size())
              .mapToObj(i -> Map.entry(elements.get(i), value -> elements.set(i, value)));
    } else {
      return Stream.empty();
    }
    return children.flatMap(
        child ->
            child.getKey() instanceof JsonPrimitive value && filter.test(value)
                ? Stream.of(child.getValue())
                : valuesIn(child.getKey(), filter));
  }

  @Test
  void unknownFieldIsIgnored() {
    final Change change = ChangeFactory.changeOwner(germany, russians);
    final JsonObject json = write(change);
    json.addProperty("addedLater", 1);

    assertThat(ObjectGraphDiff.between(change, ChangeSavers.read(json, refs))).isEmpty();
  }

  /** No property has been renamed yet, so this adds an old name to the table. */
  @Test
  void changeOfPropertyThatWasRenamedSinceIsRead() {
    final Unit unit = germany.getUnits().iterator().next();
    final UnitAttachment attachment = infantry.getUnitAttachment();
    final Change reset = ChangeFactory.attachmentPropertyReset(attachment, "movement");
    final List<Change> changes =
        List.of(
            ChangeFactory.unitPropertyChange(unit, true, "submerged"),
            ChangeFactory.attachmentPropertyChange(attachment, "2", "movement", true),
            reset,
            reset.invert());

    try (MockedStatic<PropertyTypes> types =
        mockStatic(
            PropertyTypes.class,
            withSettings()
                .mockMaker(MockMakers.INLINE)
                .defaultAnswer(Mockito.CALLS_REAL_METHODS))) {
      types
          .when(() -> PropertyTypes.getPresentName(any(), eq("oldName")))
          .then(call -> call.getArgument(0) instanceof Unit ? "submerged" : "movement");

      assertThat(changes)
          .allSatisfy(
              change -> {
                final JsonObject json = write(change);
                json.addProperty("property", "oldName");
                assertThat(ObjectGraphDiff.between(change, ChangeSavers.read(json, refs)))
                    .isEmpty();
              });
    }
  }

  @Test
  void unknownLabelIsRefused() {
    assertRefused(
        "{'change':'games.strategy.engine.data.CompositeChange','changes':[]}",
        "Unknown type of change: games.strategy.engine.data.CompositeChange");
  }

  @Test
  void unknownTerritoryIsRefused() {
    assertRefused(
        "{'change':'territoryOwner','territory':'Atlantis','newOwner':null,'oldOwner':null}",
        "Save refers to an unknown TERRITORY: Atlantis");
  }

  @Test
  void propertyOfUnknownUnitIsRefused() {
    assertRefused(
        "{'change':'unitProperty','unit':'00000000-0000-0000-0000-000000000001',"
            + "'property':'submerged','newValue':true,'oldValue':false}",
        "Save refers to an unknown UNIT: 00000000-0000-0000-0000-000000000001");
  }

  @Test
  void unknownPropertyOfUnitIsRefused() {
    assertRefused(
        "{'change':'unitProperty','unit':'"
            + germany.getUnits().iterator().next().getId()
            + "','property':'class','newValue':true,'oldValue':false}",
        "unknown property named 'class'");
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      textBlock =
          """
          alreadyMoved | null
          alreadyMoved | 1
          alreadyMoved | '1'
          alreadyMoved | {'type':'decimal','value':'1e100000000'}
          submerged    | null
          submerged    | 'true'
          launched     | true
          unloaded     | {'type':'list','value':['x']}
          unloaded     | {'type':'list','value':[null]}
          unloaded     | {'type':'set','value':[]}
          unloadedTo   | {'type':'ref','value':{'kind':'PLAYER','id':'Germans'}}
          type         | {'type':'ref','value':{'kind':'UNIT_TYPE','id':'infantry'}}
          """)
  void valueThatPropertyOfUnitCannotHaveIsRefused(final String property, final String value) {
    final Unit unit = germany.getUnits().iterator().next();
    final JsonObject json = write(ChangeFactory.unitPropertyChange(unit, null, property));
    final JsonElement currentValue = json.get("oldValue");

    json.add("newValue", currentValue);
    json.add("oldValue", JsonParser.parseString(value));
    assertRefused(json);

    json.add("newValue", JsonParser.parseString(value));
    json.add("oldValue", currentValue);
    assertRefused(json);
  }

  @Test
  void unknownPropertyOfAttachmentIsRefused() {
    assertRefused(
        "{'change':'attachmentProperty','attachedTo':{'kind':'UNIT_TYPE','id':'infantry'},"
            + "'attachment':'unitAttachment','property':'class',"
            + "'newValue':'1','oldValue':'1','clearFirst':false}",
        "unknown property named 'class'");
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      textBlock =
          """
          movement         | null
          movement         | true
          canBlitz         | null
          canBlitz         | 1
          requiresUnits    | ['infantry']
          requiresUnits    | {'type':'list','value':[1]}
          requiresUnits    | {'type':'list','value':['infantry']}
          requiresUnits    | {'type':'list','value':[{'type':'stringArray','value':[null]}]}
          fuelCost         | {'type':'integerMap','value':[['PUs',1]]}
          movementLimit    | {'type':'tuple','value':['1','owned']}
          movementLimit    | {'type':'tuple','value':[null,'owned']}
          isFactory        | true
          """)
  void valueThatPropertyOfAttachmentCannotHaveIsRefused(final String property, final String value) {
    final String target =
        "'attachedTo':{'kind':'UNIT_TYPE','id':'infantry'},'attachment':'unitAttachment',"
            + "'property':'"
            + property
            + "'";

    assertRefused(
        parse(
            ("{'change':'attachmentProperty',%s,'newValue':%s,'oldValue':'1','clearFirst':false}")
                .formatted(target, value)));
    assertRefused(
        parse(
            ("{'change':'attachmentProperty',%s,'newValue':'1','oldValue':%s,'clearFirst':false}")
                .formatted(target, value)));
    assertRefused(
        parse("{'change':'attachmentPropertyReset',%s,'oldValue':%s}".formatted(target, value)));
    assertRefused(
        parse(
            "{'change':'attachmentPropertyResetUndo',%s,'newValue':%s}".formatted(target, value)));
  }

  @Test
  void editModeThatIsNoFlagIsRefused() {
    assertRefused(
        parse("{'change':'gameProperty','property':'EditMode','newValue':'x','oldValue':null}"));
    assertRefused(
        parse("{'change':'gameProperty','property':'EditMode','newValue':true,'oldValue':0}"));
  }

  @ParameterizedTest
  @CsvSource({"Alice,Human:Alice", "Human:Alice,Alice"})
  void playerNameWithoutTypeIsRefused(final String newWhoAmI, final String oldWhoAmI) {
    assertRefused(
        parse(
            "{'change':'whoAmI','player':'Germans','newWhoAmI':'%s','oldWhoAmI':'%s'}"
                .formatted(newWhoAmI, oldWhoAmI)));
  }

  /** Performing such a change fails after it has set some of the owners. */
  @ParameterizedTest
  @ValueSource(strings = {"newOwners", "oldOwners"})
  void unitWithoutOldOrNewOwnerIsRefused(final String field) {
    final JsonObject json = write(ChangeFactory.changeOwner(germany.getUnits(), russians, germany));
    final JsonObject owners = json.getAsJsonObject(field);
    owners.remove(owners.keySet().iterator().next());

    assertRefused(json, "New and old owners are not of the same units: " + json);
  }

  @Test
  void unitThatIsAddedTwiceIsRefused() {
    final JsonObject json =
        write(ChangeFactory.addUnits(germany, List.of(infantry.create(germans))));
    json.getAsJsonArray("units").add(json.getAsJsonArray("units").get(0));

    assertRefused(json, "Change has a unit twice: " + json);
  }

  @Test
  void gamePropertyThatNothingChangesIsRefused() {
    assertRefused(
        "{'change':'gameProperty','property':'Low Luck','newValue':true,'oldValue':false}",
        "Game property cannot be changed: Low Luck");
  }

  @Test
  void addedUnitWithTheIdOfAnotherTypeIsRefused() {
    final Unit unit = infantry.create(germans);
    assertRefused(
        "{'change':'addUnits','territory':'Germany','units':[{'id':'"
            + unit.getId()
            + "','type':'armour','owner':'Germans'}]}",
        "Unit " + unit.getId() + " is a infantry, not a armour");
  }

  private static void assertRefused(final String json, final String message) {
    assertRefused(parse(json), message);
  }

  private static void assertRefused(final JsonObject json, final String message) {
    assertThatThrownBy(() -> ChangeSavers.read(json, refs)).hasMessage(message);
  }

  private static void assertRefused(final JsonObject json) {
    assertThatThrownBy(() -> ChangeSavers.read(json, refs))
        .as(json.toString())
        .isInstanceOf(RuntimeException.class);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        // the change that has the unit
        "{'change':'nonsense','territory':'Germany','units':[%s]}",
        "{'change':'addUnits','territory':'Atlantis','units':[%s]}",
        "{'change':'addUnits','units':[%s]}",
        "{'change':'removeUnits','territory':'Germany','units':[%1$s,%1$s]}",
        "{'change':'addUnits','territory':'Germany','units':[%s,{}]}",
        // another one after it
        "{'change':'composite','changes':["
            + "{'change':'addUnits','territory':'Germany','units':[%s]},"
            + "{'change':'nonsense'}]}",
        "{'change':'composite','changes':["
            + "{'change':'addUnits','territory':'Germany','units':[%s]},"
            + "{'change':'resource','player':'Germans','resource':'PUs','quantity':1.9}]}"
      })
  void refusedChangeAddsNoUnitToTheGame(final String change) {
    final UUID id = UUID.randomUUID();

    assertRefused(
        parse(change.formatted("{'id':'" + id + "','type':'infantry','owner':'Germans'}")));

    assertThat(data.getUnits().get(id)).isNull();
  }

  @Test
  void changeOfAnotherKindAddsNoUnitToTheGame() {
    final UUID id = UUID.randomUUID();

    ChangeSavers.read(
        parse(
            "{'change':'territoryOwner','territory':'Germany','newOwner':null,'oldOwner':null,"
                + "'units':[{'id':'"
                + id
                + "','type':'infantry','owner':'Germans'}]}"),
        refs);

    assertThat(data.getUnits().get(id)).isNull();
  }

  /** The window of a network game reads the units, under the read lock, while changes arrive. */
  @Test
  void unitIsNotAddedToTheGameWhileAnotherThreadReadsIt() throws InterruptedException {
    final Unit unit = infantry.create(germans);
    final JsonObject json = write(ChangeFactory.addUnits(germany, List.of(unit)));
    final GameData otherData = TestMapGameData.REVISED.getGameData();
    final Thread receiver =
        new Thread(() -> ChangeSavers.read(json, new GameRefResolver(otherData)));

    try (GameData.Unlocker ignored = otherData.acquireReadLock()) {
      receiver.start();
      await()
          .until(
              () ->
                  Set.of(Thread.State.WAITING, Thread.State.TERMINATED)
                      .contains(receiver.getState()));

      assertThat(otherData.getUnits().get(unit.getId())).isNull();
    }

    receiver.join();
    assertThat(otherData.getUnits().get(unit.getId())).isNotNull();
  }

  /** Units converted on capture get their properties first, and are only then added. */
  @Test
  void unitsThatTheGameLacksAreCreatedBeforeTheirPropertiesAreSet() {
    final Unit unit = infantry.create(germans);
    final JsonObject json =
        write(
            new CompositeChange(
                ChangeFactory.markNoMovementChange(unit),
                new CompositeChange(ChangeFactory.addUnits(germany, List.of(unit)))));
    final GameData otherData = TestMapGameData.REVISED.getGameData();

    otherData.performChange(ChangeSavers.read(json, new GameRefResolver(otherData)));

    final Unit created = otherData.getUnits().get(unit.getId());
    assertThat(created.getType().getName()).isEqualTo("infantry");
    assertThat(created.getOwner()).isSameAs(otherData.getPlayerList().getPlayerId("Germans"));
    assertThat(created.getAlreadyMoved()).isEqualByComparingTo("2");
    assertThat(otherData.getMap().getTerritoryOrNull("Germany").getUnits())
        .filteredOn(u -> u.getId().equals(unit.getId()))
        .singleElement()
        .isSameAs(created);
  }

  /** Like {@link AddUnits}, which follows its units and not its owners. */
  @Test
  void unitsAreAddedInTheOrderOfTheOriginalChange() {
    final Unit first = infantry.create(germans);
    final Unit second = infantry.create(germans);
    final Map<UUID, String> owners = new LinkedHashMap<>();
    owners.put(second.getId(), "Germans");
    owners.put(first.getId(), "Germans");
    final JsonObject json =
        write(new AddUnits("Germany", UnitHolderType.TERRITORY, List.of(first, second), owners));
    final GameData otherData = TestMapGameData.REVISED.getGameData();

    otherData.performChange(ChangeSavers.read(json, new GameRefResolver(otherData)));

    assertThat(otherData.getMap().getTerritoryOrNull("Germany").getUnits())
        .extracting(Unit::getId)
        .endsWith(first.getId(), second.getId());
  }

  /** Changes that move many units nest deeply, and JSON readers limit the depth. */
  @Test
  void deepNestingIsReadable() {
    Change nested = ChangeFactory.changeOwner(germany, russians);
    for (int i = 0; i < 1000; i++) {
      nested = new CompositeChange(nested);
    }

    final CompositeChange read = (CompositeChange) ChangeSavers.read(write(nested), refs);

    assertThat(read.getChanges()).singleElement().isInstanceOf(OwnerChange.class);
  }

  /** Goes through text, as a save does. */
  private static JsonObject write(final Change change) {
    return parse(ChangeSavers.write(change, refs).toString());
  }

  private static JsonObject parse(final String json) {
    return JsonParser.parseString(json).getAsJsonObject();
  }
}
