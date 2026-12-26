package games.strategy.triplea.delegate.battle;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.armour;
import static games.strategy.triplea.delegate.GameDataTestUtil.bomber;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.destroyer;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.removeFrom;
import static games.strategy.triplea.delegate.GameDataTestUtil.submarine;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static games.strategy.triplea.delegate.battle.BattleSaves.FIELDS_NOT_SAVED;
import static games.strategy.triplea.delegate.battle.BattleSaves.findDifferences;
import static games.strategy.triplea.delegate.battle.BattleSaves.loadSave;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.TerritoryEffect;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.SaverSupport;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.triplea.delegate.DiceRoll;
import games.strategy.triplea.delegate.Die;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.delegate.battle.IBattle.WhoWon;
import games.strategy.triplea.delegate.battle.steps.fire.FireRoundState;
import games.strategy.triplea.delegate.battle.steps.fire.FiringGroup;
import games.strategy.triplea.delegate.data.BattleRecord.BattleResultDescription;
import games.strategy.triplea.delegate.data.CasualtyDetails;
import games.strategy.triplea.delegate.data.CasualtyList;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.Parameter;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.triplea.util.Tuple;

/** {@link BattleTextSaveTest} covers what can be saved of a battle in progress. */
class BattleTrackerSaverTest extends AbstractClientSettingTestCase {

  private static JsonObject write(final BattleTracker tracker, final GameData gameData) {
    final JsonObject json = SaverSupport.writeNested(tracker, new GameRefResolver(gameData));
    return JsonParser.parseString(json.toString()).getAsJsonObject();
  }

  private static BattleTracker read(final JsonObject json, final GameData gameData) {
    return (BattleTracker) SaverSupport.readNested(json, new GameRefResolver(gameData));
  }

  /**
   * The British are about to attack Germany from the sea. First they have to win the sea zone, bomb
   * Germany and win an air battle. They also land in an empty Norway, and have taken an empty
   * Libya.
   */
  @Nested
  class BeforeTheFirstBattle {
    private final GameData gameData = TestMapGameData.REVISED.getGameData();
    private final GamePlayer british = british(gameData);
    private final GamePlayer germans = germans(gameData);
    private final IDelegateBridge bridge = newDelegateBridge(british);
    private final Territory seaZone = territory("5 Sea Zone", gameData);
    private final Territory germany = territory("Germany", gameData);
    private final Territory norway = territory("Norway", gameData);
    private final Territory libya = territory("Libya", gameData);
    private final BattleTracker tracker = new BattleTracker();

    BeforeTheFirstBattle() {
      addTo(seaZone, submarine(gameData).create(1, germans));
      removeFrom(norway, List.copyOf(norway.getUnits()));
      removeFrom(libya, List.copyOf(libya.getUnits()));
      attack(territory("6 Sea Zone", gameData), seaZone, destroyer(gameData));
      tracker.addBattle(
          new Route(territory("United Kingdom", gameData), germany),
          addUnits(bomber(gameData), germany),
          true,
          british,
          bridge,
          null,
          List.of(),
          null,
          true);
      attack(seaZone, germany, infantry(gameData));
      attack(seaZone, norway, infantry(gameData));
      attack(territory("Anglo Egypt", gameData), libya, armour(gameData));
      final AirBattle airBattle =
          new AirBattle(germany, BattleType.AIR_BATTLE, gameData, british, tracker);
      airBattle.attackingUnits.addAll(addUnits(fighter(gameData), germany));
      tracker.pendingBattles.add(airBattle);
      tracker.addDependency(tracker.getPendingBattle(germany, BattleType.NORMAL), airBattle);
    }

    private void attack(final Territory from, final Territory to, final UnitType unitType) {
      tracker.addBattle(
          new Route(from, to), addUnits(unitType, to), british, bridge, null, List.of());
    }

    private List<Unit> addUnits(final UnitType unitType, final Territory territory) {
      final List<Unit> units = unitType.create(2, british);
      addTo(territory, units);
      return units;
    }

    @Test
    void everythingInTheTrackerIsReadAsItWas() throws Exception {
      final List<Unit> planes = fighter(gameData).create(2, germans);
      tracker.addToDefendingAirThatCanNotLand(planes, seaZone);
      tracker.addNoBombardAllowedFromHere(seaZone);
      tracker.foughtBattles.add(norway);
      tracker.getFinishedBattlesUnitAttackFromMap().put(libya, Map.of(seaZone, planes));
      tracker.addRelationshipChangesThisTurn(
          british,
          germans,
          gameData.getRelationshipTypeList().getDefaultAlliedRelationship(),
          gameData.getRelationshipTypeList().getDefaultWarRelationship());
      for (final Field field : getFields(BattleTracker.class)) {
        field.setAccessible(true);
        assertThat(field.get(tracker))
            .as("%s, which has to hold something for this test to notice its loss", field)
            .isNotNull()
            .isNotIn(List.of(), Set.of(), Map.of());
      }
      assertThat(tracker.pendingBattles)
          .extracting(IBattle::getClass)
          .containsOnlyOnce(
              NonFightingBattle.class,
              FinishedBattle.class,
              AirBattle.class,
              StrategicBombingRaidBattle.class);

      final BattleTracker read = read(write(tracker, gameData), gameData);

      assertThat(findDifferences(tracker, read)).isEmpty();
      assertThat(read.pendingBattles)
          .as("order")
          .extracting(IBattle::getBattleId)
          .containsExactlyElementsOf(
              tracker.pendingBattles.stream().map(IBattle::getBattleId).toList());
    }

    @Test
    void everyFieldOfEachBattleIsReadAsItWas() throws Exception {
      final List<Unit> units = addUnits(fighter(gameData), libya);
      final TerritoryEffect effect = new TerritoryEffect("fog", gameData);
      gameData.getTerritoryEffectList().put("fog", effect);
      for (final IBattle battle : tracker.pendingBattles) {
        fill((AbstractBattle) battle, units, effect);
        assertThat(findFieldsWithoutContent(battle)).as(battle.toString()).isEmpty();
      }

      final BattleTracker read = read(write(tracker, gameData), gameData);

      assertThat(findDifferences(tracker, read)).isEmpty();
    }

    private void fill(
        final AbstractBattle battle, final List<Unit> units, final TerritoryEffect effect) {
      battle.round = 2;
      battle.isAmphibious = true;
      battle.isOver = true;
      battle.attackingUnits = List.of(units.get(0));
      battle.defendingUnits = List.of(units.get(1));
      battle.bombardingUnits = units;
      battle.territoryEffects = List.of(effect);
      battle.battleResultDescription = BattleResultDescription.STALEMATE;
      battle.whoWon = WhoWon.DRAW;
      battle.attackerLostTuv = 3;
      battle.defenderLostTuv = 4;
      final Map<Territory, Collection<Unit>> attackingFrom = Map.of(seaZone, units);
      switch (battle) {
        case MustFightBattle normal -> {
          normal.getAttackingFromMap().putAll(attackingFrom);
          normal.getAmphibiousAttackTerritories().add(seaZone);
          normal.attackingWaitingToDie.add(units.get(0));
          normal.defendingWaitingToDie.add(units.get(1));
          normal.killed.addAll(units);
          normal.killedDuringCurrentRound.add(units.get(0));
          normal.attackingUnitsRetreated.add(units.get(0));
          normal.defendingUnitsRetreated.add(units.get(1));
          normal.getSameLuckDiePool().set(6, 5);
          normal.stepStrings = List.of("a", "b");
          normal.stepFiringUnits = Map.of("a", units);
        }
        case NonFightingBattle nonFighting -> {
          nonFighting.getAttackingFromMap().putAll(attackingFrom);
          nonFighting.getAmphibiousAttackTerritories().add(seaZone);
        }
        case FinishedBattle finished -> {
          finished.getAttackingFromMap().putAll(attackingFrom);
          finished.amphibiousAttackFrom.add(seaZone);
        }
        case AirBattle air -> {
          air.steps = List.of("a", "b");
          air.attackingWaitingToDie.add(units.get(0));
          air.defendingWaitingToDie.add(units.get(1));
          air.intercept = true;
        }
        case StrategicBombingRaidBattle raid -> {
          raid.targetsForAaFire.put(units.get(0), new HashSet<>(units));
          raid.bombingRaidDamage.put(units.get(0), 5);
          raid.bombingRaidTotal = 6;
          raid.damageMessages.add(Tuple.of("text", "title"));
          raid.steps = List.of("a", "b");
          raid.defendingAa = List.of(units.get(1));
          raid.aaTypes = List.of("AA");
        }
        default -> throw new IllegalArgumentException("Unknown battle: " + battle);
      }
    }

    private static List<String> findFieldsWithoutContent(final Object battle) throws Exception {
      final List<String> found = new ArrayList<>();
      for (Class<?> type = battle.getClass(); type != Object.class; type = type.getSuperclass()) {
        for (final Field field : getFields(type)) {
          field.setAccessible(true);
          final Object value = field.get(battle);
          final String name = type.getSimpleName() + "." + field.getName();
          if (!FIELDS_NOT_SAVED.contains(name)
              // follows from the type of battle
              && !name.equals("AbstractBattle.isBombingRun")
              && (value == null
                  || Set.of(0, false, List.of(), Set.of(), Map.of()).contains(value))) {
            found.add(name);
          }
        }
      }
      return found;
    }

    @Test
    void battlesReferToTheSameTrackerAndToEachOther() {
      final BattleTracker read = read(write(tracker, gameData), gameData);

      assertThat(read.pendingBattles)
          .allSatisfy(battle -> assertThat(((AbstractBattle) battle).battleTracker).isSameAs(read));
      assertThat(read.getDependentOn(read.getPendingBattle(germany, BattleType.NORMAL)))
          .usingElementComparator((a, b) -> a == b ? 0 : 1)
          .containsExactlyInAnyOrder(
              read.getPendingBattle(seaZone, BattleType.NORMAL),
              read.getPendingBattle(germany, BattleType.BOMBING_RAID),
              read.getPendingBattle(germany, BattleType.AIR_BATTLE));
    }

    /** An air battle without attackers left stays among the dependencies when it is removed. */
    @Test
    void battleThatIsOverStaysInTheDependencies() {
      final AbstractBattle airBattle =
          (AbstractBattle) tracker.getPendingBattle(germany, BattleType.AIR_BATTLE);
      airBattle.attackingUnits.clear();
      airBattle.isOver = true;
      tracker.removeBattle(airBattle, gameData);

      final BattleTracker read = read(write(tracker, gameData), gameData);

      assertThat(findDifferences(tracker, read)).isEmpty();
      assertThat(read.dependencies.get(read.getPendingBattle(germany, BattleType.NORMAL)))
          .extracting(IBattle::getBattleId)
          .contains(airBattle.getBattleId());
      assertThat(read.getPendingBattle(airBattle.getBattleId())).isNull();
    }

    @Test
    void unknownBattleIsRefused() {
      final JsonObject json = write(tracker, gameData);
      final String unknown = "00000000-0000-0000-0000-000000000001";
      final JsonObject state = json.getAsJsonObject("state");
      final JsonObject dependency = state.getAsJsonArray("dependencies").get(0).getAsJsonObject();

      assertRefusedWith("blocked", new JsonPrimitive(unknown), dependency, json, gameData);
      assertRefusedWith("blocking", arrayOf(unknown), dependency, json, gameData);
      assertRefusedWith("pending", arrayOf(unknown), state, json, gameData);
    }

    @Test
    void twoBattlesWithOneIdAreRefused() {
      final JsonObject json = write(tracker, gameData);
      final JsonArray battles = json.getAsJsonObject("state").getAsJsonArray("battles");
      final JsonElement idOfAnother = battles.get(1).getAsJsonObject().get("id");

      assertRefusedWith("id", idOfAnother, battles.get(0).getAsJsonObject(), json, gameData);
    }

    @Test
    void battleTypeThatDoesNotFitIsRefused() {
      final JsonObject json = write(tracker, gameData);
      forEachObject(
          json,
          object -> {
            if (object.has("battleType") && !object.get("type").getAsString().equals("finished")) {
              final boolean isNormal = object.get("battleType").getAsString().equals("NORMAL");
              final JsonPrimitive other = new JsonPrimitive(isNormal ? "AIR_RAID" : "NORMAL");
              assertRefusedWith("battleType", other, object, json, gameData);
            }
          });
    }
  }

  /** Changes every field of a tracker with a battle in progress, one at a time. */
  @Nested
  @ParameterizedClass
  @ValueSource(
      strings = {
        "2026-12_revised_raid_confirming_aa_casualties.tsvg",
        "2026-12_minimap_air_battle_before_defenders_roll.tsvg",
        "2026-12_minimap_sea_battle_selecting_casualties.tsvg"
      })
  class DamagedText {
    @Parameter private String saveGame;
    private GameData gameData;
    private JsonObject json;

    @BeforeEach
    void writeTracker() throws Exception {
      gameData = loadSave(saveGame);
      json = write(gameData.getBattleDelegate().getBattleTracker(), gameData);
      assertThat(read(json, gameData)).isNotNull();
    }

    @Test
    void missingFieldIsRefused() {
      forEachField(
          (field, object) -> {
            final JsonElement value = object.remove(field);
            assertRefused("without " + field, object, json, gameData);
            object.add(field, value);
          });
    }

    @Test
    void unknownFieldIsIgnored() {
      forEachObject(json, object -> object.addProperty("fieldOfLaterVersion", 1));

      final BattleTracker read = read(json, gameData);

      final BattleTracker original = gameData.getBattleDelegate().getBattleTracker();
      assertThat(findDifferences(original, read)).isEmpty();
    }

    /** The reference to the game itself is valid, but nothing in a tracker is a game. */
    @Test
    void referenceToAnotherTypeOfEntityIsRefused() {
      final JsonObject game = new JsonObject();
      game.addProperty("kind", "GAME_DATA");
      game.addProperty("id", "");
      forEachField(
          (field, object) -> {
            if (isReference(object.get(field))) {
              assertRefusedWith(field, game, object, json, gameData);
            } else if (object.get(field) instanceof JsonArray array
                && !array.isEmpty()
                && isReference(array.get(0))) {
              final JsonArray games = new JsonArray();
              games.add(game);
              assertRefusedWith(field, games, object, json, gameData);
            }
          });
    }

    @Test
    void numberThatIsNoIntegerIsRefused() {
      forEachField(
          (field, object) -> {
            if (isNumber(object.get(field))) {
              assertRefusedWith(field, new JsonPrimitive(1.5), object, json, gameData);
              assertRefusedWith(field, new JsonPrimitive(1L << 32), object, json, gameData);
              assertRefusedWith(field, new JsonPrimitive("1"), object, json, gameData);
            }
          });
    }

    @Test
    void unknownNameIsRefused() {
      final Set<String> freeText = Set.of("displayName", "groupName", "player", "step");
      forEachField(
          (field, object) -> {
            if (object.get(field) instanceof JsonPrimitive value
                && value.isString()
                && !freeText.contains(field)) {
              assertRefusedWith(field, new JsonPrimitive("unknown"), object, json, gameData);
            }
          });
    }

    private void forEachField(final BiConsumer<String, JsonObject> action) {
      final JsonObject state = json.getAsJsonObject("state");
      for (final String part : List.copyOf(state.keySet())) {
        action.accept(part, state);
        // battle records have a saver of their own
        if (!part.equals("records")) {
          forEachObject(
              state.get(part),
              object -> {
                if (!isReference(object)) {
                  List.copyOf(object.keySet()).forEach(field -> action.accept(field, object));
                }
              });
        }
      }
    }
  }

  @ParameterizedTest
  @CsvSource({"round,0", "round,10001", "hits,-1", "value,-1"})
  void numberOutOfRangeIsRefused(final String field, final int number) throws Exception {
    final GameData gameData = loadSave("2026-12_minimap_sea_battle_selecting_casualties.tsvg");
    final JsonObject json = write(gameData.getBattleDelegate().getBattleTracker(), gameData);
    final List<JsonObject> found = new ArrayList<>();
    forEachObject(
        json,
        object -> {
          if (object.has(field)) {
            found.add(object);
          }
        });

    assertThat(found).isNotEmpty();
    found.forEach(
        object -> assertRefusedWith(field, new JsonPrimitive(number), object, json, gameData));
  }

  @ParameterizedTest
  @ValueSource(ints = {-1, 1000})
  void sharedObjectThatIsNotInTheListIsRefused(final int position) throws Exception {
    final GameData gameData = loadSave("2026-12_minimap_sea_battle_selecting_casualties.tsvg");
    final JsonObject json = write(gameData.getBattleDelegate().getBattleTracker(), gameData);
    final JsonObject step = findCurrentStep(json);
    final JsonArray positions = new JsonArray();
    positions.add(position);

    assertRefusedWith("shared", positions, step, json, gameData);
  }

  /** The step that selects casualties needs a firing group and a fire round. */
  @Test
  void sharedObjectOfAnotherTypeIsRefused() throws Exception {
    final GameData gameData = loadSave("2026-12_minimap_sea_battle_selecting_casualties.tsvg");
    final JsonObject json = write(gameData.getBattleDelegate().getBattleTracker(), gameData);
    final JsonObject step = findCurrentStep(json);
    assertThat(step.get("name").getAsString()).isEqualTo("SELECT_CASUALTIES");
    final JsonArray twiceTheSame = new JsonArray();
    twiceTheSame.add(step.getAsJsonArray("shared").get(0));
    twiceTheSame.add(step.getAsJsonArray("shared").get(0));

    assertRefusedWith("shared", twiceTheSame, step, json, gameData);
  }

  @Test
  void sharedObjectsAreWrittenOnce() throws Exception {
    final GameData gameData = loadSave("2026-12_minimap_sea_battle_selecting_casualties.tsvg");
    final JsonObject json = write(gameData.getBattleDelegate().getBattleTracker(), gameData);
    final Set<Integer> positions = new TreeSet<>();
    final List<JsonArray> lists = new ArrayList<>();
    forEachObject(
        json,
        object -> {
          if (object.get("shared") instanceof JsonArray shared) {
            shared.forEach(position -> positions.add(position.getAsInt()));
          }
          if (object.get("sharedBySteps") instanceof JsonArray list) {
            lists.add(list);
          }
        });

    // the submarine is still to roll: another firing group and fire round
    assertThat(positions).containsExactly(0, 1, 2, 3);
    assertThat(lists).singleElement().satisfies(list -> assertThat(list).hasSize(4));
  }

  /** Nobody is asked anything between damaging a unit and marking the casualties. */
  @Test
  void damagedUnitsAreReadAsTheyWere() throws Exception {
    final GameData gameData = loadSave("2026-12_minimap_sea_battle_selecting_casualties.tsvg");
    final BattleTracker tracker = gameData.getBattleDelegate().getBattleTracker();
    final MustFightBattle battle =
        (MustFightBattle)
            tracker.getPendingBattle(territory("sea zone 1", gameData), BattleType.NORMAL);
    final Unit unit = battle.defendingUnits.get(0);
    battle
        .getStack()
        .describeRemainingSteps()
        .get(0)
        .getShared(FireRoundState.class)
        .setCasualties(new CasualtyDetails(List.of(), List.of(unit, unit), false));

    final BattleTracker read = read(write(tracker, gameData), gameData);

    assertThat(findDifferences(tracker, read)).isEmpty();
  }

  private static JsonObject findCurrentStep(final JsonObject json) {
    final List<JsonObject> current = new ArrayList<>();
    forEachObject(
        json,
        object -> {
          if (object.get("steps") instanceof JsonArray steps && !steps.isEmpty()) {
            current.add(steps.get(0).getAsJsonObject());
          }
        });
    assertThat(current).hasSize(1);
    return current.get(0);
  }

  /**
   * A field that is new in one of these classes needs a line in its saver, or a reason in {@link
   * BattleSavers} why it has none. Then add it here.
   */
  @Test
  void fieldsAreUnchanged() {
    assertThat(
            Stream.of(
                    BattleTracker.class,
                    AbstractBattle.class,
                    DependentBattle.class,
                    MustFightBattle.class,
                    NonFightingBattle.class,
                    FinishedBattle.class,
                    AirBattle.class,
                    StrategicBombingRaidBattle.class,
                    StrategicBombingRaidBattle.FireAa.class,
                    StrategicBombingRaidBattle.ConductBombing.class,
                    AirBattle.AttackersFire.class,
                    AirBattle.DefendersFire.class,
                    FiringGroup.class,
                    FireRoundState.class,
                    SameLuckDiePool.class,
                    DiceRoll.class,
                    Die.class,
                    CasualtyList.class,
                    CasualtyDetails.class)
                .map(BattleTrackerSaverTest::describeFields))
        .containsExactly(
            "BattleTracker[battleRecords, blitzed, conquered, defendingAirThatCanNotLand,"
                + " defendingUnitsAtStartOfBattle, dependencies, finishedBattlesUnitAttackFromMap, foughtBattles,"
                + " noBombardAllowed, pendingBattles, relationshipChangesThisTurn]",
            "AbstractBattle[amphibiousLandAttackers, attacker, attackerLostTuv, attackingUnits,"
                + " battleId, battleResultDescription, battleSite, battleTracker, battleType,"
                + " bombardingUnits, defender, defenderLostTuv, defendingUnits, dependentUnits,"
                + " gameData, headless, isAmphibious, isBombingRun, isOver, round,"
                + " territoryEffects, whoWon]",
            "DependentBattle[amphibiousAttackFrom, attackingFrom, attackingFromMap]",
            "MustFightBattle[attackingUnitsRetreated, attackingWaitingToDie, defendingAa,"
                + " defendingAaTypes, defendingUnitsRetreated, defendingWaitingToDie, killed,"
                + " killedDuringCurrentRound, maxRounds, offensiveAa, offensiveAaTypes,"
                + " sameLuckDiePool, stack, stepFiringUnits, stepStrings]",
            "NonFightingBattle[]",
            "FinishedBattle[amphibiousAttackFrom, attackingFromMap]",
            "AirBattle[attackingWaitingToDie, defendingWaitingToDie, intercept, maxRounds, stack,"
                + " steps]",
            "StrategicBombingRaidBattle[aaTypes, bombingRaidDamage, bombingRaidTotal,"
                + " damageMessages, defendingAa, stack, steps, targets, targetsForAaFire]",
            "FireAa[casualties, casualtiesSoFar, determineAttackers, dice, target,"
                + " validAttackingUnitsForThisRoll]",
            "ConductBombing[dice]",
            "AttackersFire[details, dice]",
            "DefendersFire[details, dice]",
            "FiringGroup[displayName, firingUnits, groupName, suicideOnHit, targetUnits]",
            "FireRoundState[casualties, dice]",
            "SameLuckDiePool[die, dieSides]",
            "DiceRoll[expectedHits, hits, playerName, rolls]",
            "Die[rolledAt, type, value]",
            "CasualtyList[damaged, killed]",
            "CasualtyDetails[autoCalculated]");
  }

  private static String describeFields(final Class<?> type) {
    return type.getSimpleName()
        + getFields(type).stream().map(Field::getName).sorted().collect(Collectors.toList());
  }

  private static List<Field> getFields(final Class<?> type) {
    return Stream.of(type.getDeclaredFields())
        .filter(field -> !Modifier.isStatic(field.getModifiers()))
        .filter(field -> !field.isSynthetic())
        .toList();
  }

  private static void assertRefusedWith(
      final String field,
      final JsonElement value,
      final JsonObject object,
      final JsonObject json,
      final GameData gameData) {
    final JsonElement original = object.get(field);
    object.add(field, value);
    assertRefused("with this " + field, object, json, gameData);
    object.add(field, original);
  }

  private static void assertRefused(
      final String change, final JsonObject object, final JsonObject json, final GameData data) {
    assertThatThrownBy(() -> read(json, data), "%s: %s", change, object)
        .isInstanceOf(RuntimeException.class)
        .isNotInstanceOf(NullPointerException.class);
  }

  private static JsonArray arrayOf(final String value) {
    final JsonArray array = new JsonArray();
    array.add(value);
    return array;
  }

  private static boolean isReference(final JsonElement json) {
    return json instanceof JsonObject object && object.has("kind");
  }

  private static boolean isNumber(final JsonElement json) {
    return json instanceof JsonPrimitive primitive && primitive.isNumber();
  }

  private static void forEachObject(final JsonElement json, final Consumer<JsonObject> action) {
    if (json instanceof JsonArray array) {
      array.forEach(element -> forEachObject(element, action));
    } else if (json instanceof JsonObject object) {
      action.accept(object);
      List.copyOf(object.asMap().values()).forEach(value -> forEachObject(value, action));
    }
  }
}
