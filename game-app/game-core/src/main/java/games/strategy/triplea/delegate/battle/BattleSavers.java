package games.strategy.triplea.delegate.battle;

import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.TerritoryEffect;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.serializer.SaveFields;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.delegate.battle.IBattle.WhoWon;
import games.strategy.triplea.delegate.data.BattleRecord.BattleResultDescription;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import org.triplea.util.Tuple;

/**
 * Turns battles into JSON and back, for {@link BattleTrackerSaver}.
 *
 * <p>Left out are the fields that make no difference to a battle that is read:
 *
 * <ul>
 *   <li>{@code headless}: only the battle calculator has headless battles, and it doesn't save
 *       them.
 *   <li>{@code dependentUnits}, {@code amphibiousLandAttackers}, {@code attackingFrom}, {@code
 *       targets}, and of a {@link MustFightBattle} {@code defendingAa}, {@code offensiveAa}, {@code
 *       defendingAaTypes} and {@code offensiveAaTypes}: nothing uses them.
 * </ul>
 */
final class BattleSavers {
  private static final String LABEL = "type";

  /** Saves hold the labels, so they never change. */
  private static final List<Saver<?>> SAVERS =
      List.of(
          new Saver<>(
              "mustFight",
              MustFightBattle.class,
              Set.of(BattleType.NORMAL),
              (saved, in) -> new MustFightBattle(saved, in.number("maxRounds")),
              BattleSavers::writeMustFight,
              BattleSavers::readMustFight),
          new Saver<>(
              "nonFighting",
              NonFightingBattle.class,
              Set.of(BattleType.NORMAL),
              (saved, in) -> new NonFightingBattle(saved),
              BattleSavers::writeOrigins,
              BattleSavers::readOrigins),
          new Saver<>(
              "finished",
              FinishedBattle.class,
              Set.of(BattleType.values()),
              (saved, in) -> new FinishedBattle(saved),
              (battle, out) ->
                  writeOrigins(battle.getAttackingFromMap(), battle.amphibiousAttackFrom, out),
              (battle, in) ->
                  readOrigins(battle.getAttackingFromMap(), battle.amphibiousAttackFrom, in)),
          new Saver<>(
              "air",
              AirBattle.class,
              Set.of(BattleType.AIR_BATTLE, BattleType.AIR_RAID),
              (saved, in) -> new AirBattle(saved, in.number("maxRounds")),
              BattleSavers::writeAirBattle,
              BattleSavers::readAirBattle),
          new Saver<>(
              "bombingRaid",
              StrategicBombingRaidBattle.class,
              Set.of(BattleType.BOMBING_RAID),
              (saved, in) -> new StrategicBombingRaidBattle(saved),
              BattleSavers::writeRaid,
              BattleSavers::readRaid));

  private BattleSavers() {}

  /**
   * Writes {@code battle}, but not the tracker that holds it.
   *
   * @throws IllegalStateException if the battle still has to run a step that only old saves hold.
   */
  static void write(final IBattle battle, final SaveFields out) {
    final Saver<?> saver =
        SAVERS.stream()
            .filter(candidate -> candidate.type() == battle.getClass())
            .findAny()
            .orElseThrow(
                () -> new IllegalArgumentException("Cannot save a " + battle.getClass().getName()));
    out.put(LABEL, saver.label());
    saver.write(battle, out);
  }

  /** Returns the battle that {@link #write} was given, with {@code tracker} as its tracker. */
  static IBattle read(final SaveFields in, final BattleTracker tracker) {
    final String label = in.string(LABEL);
    return SAVERS.stream()
        .filter(candidate -> candidate.label().equals(label))
        .findAny()
        .orElseThrow(() -> new IllegalArgumentException("Unknown type of battle: " + label))
        .read(in, tracker);
  }

  private static void writeCommon(final AbstractBattle battle, final SaveFields out) {
    out.put("id", battle.battleId.toString());
    out.put("battleType", battle.battleType);
    out.putEntity("site", battle.battleSite);
    out.putEntity("attacker", battle.attacker);
    out.putEntity("defender", battle.defender);
    out.put("round", battle.round);
    out.put("isAmphibious", battle.isAmphibious);
    out.put("isOver", battle.isOver);
    out.putEntities("attackingUnits", battle.attackingUnits);
    out.putEntities("defendingUnits", battle.defendingUnits);
    out.putEntities("bombardingUnits", battle.bombardingUnits);
    out.putEntities("territoryEffects", battle.territoryEffects);
    out.put("result", battle.battleResultDescription);
    out.put("whoWon", battle.whoWon);
    out.put("attackerLostTuv", battle.attackerLostTuv);
    out.put("defenderLostTuv", battle.defenderLostTuv);
  }

  private static SavedBattle readIdentity(final SaveFields in, final BattleTracker tracker) {
    return new SavedBattle(
        in.id("id"),
        in.entity("site", Territory.class),
        in.entity("attacker", GamePlayer.class),
        in.entity("defender", GamePlayer.class),
        in.constant("battleType", BattleType.class),
        tracker,
        in.refs().getData());
  }

  private static void readCommon(final AbstractBattle battle, final SaveFields in) {
    battle.round = in.number("round", 1, MustFightBattle.MAX_ROUNDS);
    battle.isAmphibious = in.flag("isAmphibious");
    battle.isOver = in.flag("isOver");
    battle.attackingUnits = in.entities("attackingUnits", Unit.class);
    battle.defendingUnits = in.entities("defendingUnits", Unit.class);
    battle.bombardingUnits = in.entities("bombardingUnits", Unit.class);
    battle.territoryEffects = in.entities("territoryEffects", TerritoryEffect.class);
    battle.battleResultDescription =
        in.orNull("result", field -> in.constant(field, BattleResultDescription.class));
    battle.whoWon = in.constant("whoWon", WhoWon.class);
    battle.attackerLostTuv = in.number("attackerLostTuv");
    battle.defenderLostTuv = in.number("defenderLostTuv");
  }

  private static void writeMustFight(final MustFightBattle battle, final SaveFields out) {
    writeOrigins(battle, out);
    out.put("maxRounds", battle.maxRounds);
    out.putEntities("attackingWaitingToDie", battle.attackingWaitingToDie);
    out.putEntities("defendingWaitingToDie", battle.defendingWaitingToDie);
    out.putEntities("killed", battle.killed);
    out.putEntities("killedDuringCurrentRound", battle.killedDuringCurrentRound);
    out.putEntities("attackingUnitsRetreated", battle.attackingUnitsRetreated);
    out.putEntities("defendingUnitsRetreated", battle.defendingUnitsRetreated);
    out.put("sameLuckDie", battle.getSameLuckDiePool().die);
    out.put("sameLuckDieSides", battle.getSameLuckDiePool().dieSides);
    out.putNames("stepStrings", battle.stepStrings);
    out.putObjects(
        "stepFiringUnits",
        battle.stepFiringUnits == null ? null : battle.stepFiringUnits.entrySet(),
        (entry, entryOut) -> {
          entryOut.put("step", entry.getKey());
          entryOut.putEntities("units", entry.getValue());
        });
    StepSavers.write(battle.getStack(), battle, out);
  }

  private static void readMustFight(final MustFightBattle battle, final SaveFields in) {
    readOrigins(battle, in);
    battle.attackingWaitingToDie.addAll(in.entities("attackingWaitingToDie", Unit.class));
    battle.defendingWaitingToDie.addAll(in.entities("defendingWaitingToDie", Unit.class));
    battle.killed.addAll(in.entities("killed", Unit.class));
    battle.killedDuringCurrentRound.addAll(in.entities("killedDuringCurrentRound", Unit.class));
    battle.attackingUnitsRetreated.addAll(in.entities("attackingUnitsRetreated", Unit.class));
    battle.defendingUnitsRetreated.addAll(in.entities("defendingUnitsRetreated", Unit.class));
    final SameLuckDiePool pool = battle.getSameLuckDiePool();
    pool.dieSides = in.number("sameLuckDieSides", 0, Integer.MAX_VALUE);
    pool.die = in.orNull("sameLuckDie", field -> in.number(field, 0, pool.dieSides - 1));
    battle.stepStrings = in.orNull("stepStrings", in::strings);
    battle.stepFiringUnits =
        in.orNull(
            "stepFiringUnits",
            field -> {
              final Map<String, Collection<Unit>> units = new HashMap<>();
              in.forEach(
                  field,
                  entry -> units.put(entry.string("step"), entry.entities("units", Unit.class)));
              return units;
            });
    StepSavers.read(in, battle, battle.getStack(), battle::createStep);
  }

  private static void writeAirBattle(final AirBattle battle, final SaveFields out) {
    out.put("maxRounds", battle.maxRounds);
    out.put("intercept", battle.intercept);
    out.putEntities("attackingWaitingToDie", battle.attackingWaitingToDie);
    out.putEntities("defendingWaitingToDie", battle.defendingWaitingToDie);
    out.putNames("stepStrings", battle.steps);
    StepSavers.write(battle.getStack(), battle, out);
  }

  private static void readAirBattle(final AirBattle battle, final SaveFields in) {
    battle.intercept = in.flag("intercept");
    battle.attackingWaitingToDie.addAll(in.entities("attackingWaitingToDie", Unit.class));
    battle.defendingWaitingToDie.addAll(in.entities("defendingWaitingToDie", Unit.class));
    battle.steps = in.orNull("stepStrings", in::strings);
    StepSavers.read(in, battle, battle.getStack(), battle::createStep);
  }

  private static void writeRaid(final StrategicBombingRaidBattle battle, final SaveFields out) {
    out.putObjects(
        "targets",
        battle.targetsForAaFire.entrySet(),
        (entry, entryOut) -> {
          entryOut.putEntity("target", entry.getKey());
          entryOut.putEntities("attackers", entry.getValue());
        });
    out.putObjects(
        "damage",
        battle.bombingRaidDamage.entrySet(),
        (entry, entryOut) -> {
          entryOut.putEntity("target", entry.getKey());
          entryOut.put("damage", (int) entry.getValue());
        });
    out.put("totalDamage", battle.bombingRaidTotal);
    out.putObjects(
        "damageMessages",
        battle.damageMessages,
        (message, messageOut) -> {
          messageOut.put("text", message.getFirst());
          messageOut.put("title", message.getSecond());
        });
    out.putEntities("defendingAa", battle.defendingAa);
    out.putNames("aaTypes", battle.aaTypes);
    out.putNames("stepStrings", battle.steps);
    StepSavers.write(battle.getStack(), battle, out);
  }

  private static void readRaid(final StrategicBombingRaidBattle battle, final SaveFields in) {
    in.forEach(
        "targets",
        entry ->
            battle.targetsForAaFire.put(
                entry.entity("target", Unit.class),
                new HashSet<>(entry.entities("attackers", Unit.class))));
    in.forEach(
        "damage",
        entry ->
            battle.bombingRaidDamage.put(
                entry.entity("target", Unit.class), entry.number("damage", 0, Integer.MAX_VALUE)));
    battle.bombingRaidTotal = in.number("totalDamage", 0, Integer.MAX_VALUE);
    in.forEach(
        "damageMessages",
        message ->
            battle.damageMessages.add(Tuple.of(message.string("text"), message.string("title"))));
    battle.defendingAa = in.orNull("defendingAa", field -> in.entities(field, Unit.class));
    battle.aaTypes = in.orNull("aaTypes", in::strings);
    battle.steps = in.orNull("stepStrings", in::strings);
    StepSavers.read(in, battle, battle.getStack(), battle::createStep);
  }

  private static void writeOrigins(final DependentBattle battle, final SaveFields out) {
    writeOrigins(battle.getAttackingFromMap(), battle.getAmphibiousAttackTerritories(), out);
  }

  private static void readOrigins(final DependentBattle battle, final SaveFields in) {
    readOrigins(battle.getAttackingFromMap(), battle.getAmphibiousAttackTerritories(), in);
  }

  private static void writeOrigins(
      final Map<Territory, Collection<Unit>> attackingFrom,
      final Collection<Territory> amphibiousAttackFrom,
      final SaveFields out) {
    writeUnitsByTerritory("attackingFrom", attackingFrom, out);
    out.putEntities("amphibiousAttackFrom", amphibiousAttackFrom);
  }

  private static void readOrigins(
      final Map<Territory, Collection<Unit>> attackingFrom,
      final Collection<Territory> amphibiousAttackFrom,
      final SaveFields in) {
    attackingFrom.putAll(readUnitsByTerritory("attackingFrom", in));
    amphibiousAttackFrom.addAll(in.entities("amphibiousAttackFrom", Territory.class));
  }

  static void writeUnitsByTerritory(
      final String field, final Map<Territory, Collection<Unit>> units, final SaveFields out) {
    out.putObjects(
        field,
        units.entrySet(),
        (entry, entryOut) -> {
          entryOut.putEntity("territory", entry.getKey());
          entryOut.putEntities("units", entry.getValue());
        });
  }

  static Map<Territory, Collection<Unit>> readUnitsByTerritory(
      final String field, final SaveFields in) {
    final Map<Territory, Collection<Unit>> units = new HashMap<>();
    in.forEach(
        field,
        entry ->
            units.put(
                entry.entity("territory", Territory.class), entry.entities("units", Unit.class)));
    return units;
  }

  /** Writes and reads one type of battle. The writer and the reader skip what all types have. */
  private record Saver<T extends AbstractBattle>(
      String label,
      Class<T> type,
      Set<BattleType> battleTypes,
      BiFunction<SavedBattle, SaveFields, T> constructor,
      BiConsumer<T, SaveFields> writer,
      BiConsumer<T, SaveFields> reader) {

    void write(final IBattle battle, final SaveFields out) {
      writeCommon(type.cast(battle), out);
      writer.accept(type.cast(battle), out);
    }

    T read(final SaveFields in, final BattleTracker tracker) {
      final SavedBattle saved = readIdentity(in, tracker);
      if (!battleTypes.contains(saved.type())) {
        throw new IllegalArgumentException("A battle of type " + label + " is no " + saved.type());
      }
      final T battle = constructor.apply(saved, in);
      readCommon(battle, in);
      reader.accept(battle, in);
      return battle;
    }
  }
}
