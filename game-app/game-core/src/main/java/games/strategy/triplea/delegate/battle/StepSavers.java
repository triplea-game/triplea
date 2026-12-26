package games.strategy.triplea.delegate.battle;

import games.strategy.engine.data.Unit;
import games.strategy.engine.data.serializer.SaveFields;
import games.strategy.triplea.delegate.DiceRoll;
import games.strategy.triplea.delegate.DiceRollJson;
import games.strategy.triplea.delegate.ExecutionStack;
import games.strategy.triplea.delegate.ExecutionStackJson;
import games.strategy.triplea.delegate.IExecutable;
import games.strategy.triplea.delegate.StepDescription;
import games.strategy.triplea.delegate.battle.AirBattle.AttackersFire;
import games.strategy.triplea.delegate.battle.AirBattle.DefendersFire;
import games.strategy.triplea.delegate.battle.StrategicBombingRaidBattle.ConductBombing;
import games.strategy.triplea.delegate.battle.StrategicBombingRaidBattle.FireAa;
import games.strategy.triplea.delegate.battle.steps.fire.FireRoundState;
import games.strategy.triplea.delegate.battle.steps.fire.FiringGroup;
import games.strategy.triplea.delegate.data.CasualtyDetails;
import java.util.Collection;
import java.util.List;
import java.util.Map.Entry;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.IntStream;
import javax.annotation.Nullable;

/**
 * Turns the steps that a battle still has to run into JSON and back. {@link ExecutionStackJson}
 * writes and reads the steps themselves, and this class the objects through which they pass results
 * on to each other.
 */
final class StepSavers {
  private static final String LABEL = "type";

  /** Saves hold the labels, so they never change. */
  private static final List<SharedSaver<?>> SAVERS =
      List.of(
          new SharedSaver<>(
              "raidAaFire", FireAa.class, StepSavers::writeRaidAaFire, StepSavers::readRaidAaFire),
          new SharedSaver<>(
              "raidBombing",
              ConductBombing.class,
              (bombing, battle, out) ->
                  out.putNumbers(
                      "dice",
                      bombing.dice == null ? null : IntStream.of(bombing.dice).boxed().toList()),
              (battle, in) -> {
                final ConductBombing bombing =
                    ((StrategicBombingRaidBattle) battle).new ConductBombing();
                bombing.dice =
                    in.orNull(
                        "dice",
                        field ->
                            in.numbers(field, -1, Integer.MAX_VALUE).stream()
                                .mapToInt(Integer::intValue)
                                .toArray());
                return bombing;
              }),
          new SharedSaver<>(
              "airAttackersFire",
              AttackersFire.class,
              (fire, battle, out) -> writeResults(fire.dice, fire.details, out),
              (battle, in) -> {
                final AttackersFire fire = ((AirBattle) battle).new AttackersFire();
                fire.dice = readDice(in);
                fire.details = readCasualties(in);
                return fire;
              }),
          new SharedSaver<>(
              "airDefendersFire",
              DefendersFire.class,
              (fire, battle, out) -> writeResults(fire.dice, fire.details, out),
              (battle, in) -> {
                final DefendersFire fire = ((AirBattle) battle).new DefendersFire();
                fire.dice = readDice(in);
                fire.details = readCasualties(in);
                return fire;
              }),
          new SharedSaver<>(
              "firingGroup",
              FiringGroup.class,
              (group, battle, out) -> {
                out.put("displayName", group.getDisplayName());
                out.put("groupName", group.getGroupName());
                out.putEntities("firingUnits", group.getFiringUnits());
                out.putEntities("targetUnits", group.getTargetUnits());
                out.put("suicideOnHit", group.isSuicideOnHit());
              },
              (battle, in) ->
                  new FiringGroup(
                      in.string("displayName"),
                      in.string("groupName"),
                      in.entities("firingUnits", Unit.class),
                      in.entities("targetUnits", Unit.class),
                      in.flag("suicideOnHit"))),
          new SharedSaver<>(
              "fireRound",
              FireRoundState.class,
              (round, battle, out) -> writeResults(round.getDice(), round.getCasualties(), out),
              (battle, in) -> {
                final FireRoundState round = new FireRoundState();
                round.setDice(readDice(in));
                round.setCasualties(readCasualties(in));
                return round;
              }));

  private StepSavers() {}

  /**
   * Writes the steps on the stack of {@code battle}.
   *
   * @throws IllegalStateException if there is one that only old saves hold.
   */
  static void write(final ExecutionStack stack, final IBattle battle, final SaveFields out) {
    ExecutionStackJson.write(
        stack,
        (shared, sharedOut) -> {
          final SharedSaver<?> saver = getSaver(shared);
          sharedOut.put(LABEL, saver.label());
          saver.write(shared, battle, sharedOut);
        },
        out);
  }

  /** Puts the steps back on the stack of a battle that is restored but for them. */
  static void read(
      final SaveFields in,
      final IBattle battle,
      final ExecutionStack stack,
      final Function<StepDescription, IExecutable> createStep) {
    ExecutionStackJson.read(
        in,
        sharedIn -> getSaver(sharedIn.string(LABEL)).reader().apply(battle, sharedIn),
        stack,
        createStep);
  }

  private static SharedSaver<?> getSaver(final Object shared) {
    return SAVERS.stream()
        .filter(saver -> saver.type() == shared.getClass())
        .findAny()
        .orElseThrow(() -> new IllegalArgumentException("Cannot save what steps share: " + shared));
  }

  private static SharedSaver<?> getSaver(final String label) {
    return SAVERS.stream()
        .filter(saver -> saver.label().equals(label))
        .findAny()
        .orElseThrow(
            () -> new IllegalArgumentException("Unknown type of what steps share: " + label));
  }

  /**
   * Until the AA of a target has rolled, the attackers are the very set that the raid has for this
   * target, so that a bomber that is lost disappears from both.
   */
  private static void writeRaidAaFire(
      final FireAa fire, final IBattle battle, final SaveFields out) {
    final @Nullable Unit attackersOf =
        ((StrategicBombingRaidBattle) battle)
            .targetsForAaFire.entrySet().stream()
                .filter(entry -> entry.getValue() == fire.validAttackingUnitsForThisRoll)
                .map(Entry::getKey)
                .findAny()
                .orElse(null);
    out.putEntity("target", fire.target);
    out.putEntity("attackersOf", attackersOf);
    out.putEntities("attackers", attackersOf == null ? fire.validAttackingUnitsForThisRoll : null);
    out.put("determineAttackers", fire.determineAttackers);
    out.putEntities("casualtiesSoFar", fire.casualtiesSoFar);
    writeResults(fire.dice, fire.casualties, out);
  }

  private static FireAa readRaidAaFire(final IBattle battle, final SaveFields in) {
    final StrategicBombingRaidBattle raid = (StrategicBombingRaidBattle) battle;
    final @Nullable Unit target = in.orNull("target", field -> in.entity(field, Unit.class));
    final @Nullable Unit attackersOf =
        in.orNull("attackersOf", field -> in.entity(field, Unit.class));
    final @Nullable Collection<Unit> otherAttackers =
        in.orNull("attackers", field -> in.entities(field, Unit.class));
    final @Nullable Collection<Unit> attackers =
        attackersOf == null ? otherAttackers : raid.targetsForAaFire.get(attackersOf);
    if (attackers == null) {
      throw new IllegalStateException("AA fires at the attackers of no target of the raid");
    }
    final FireAa fire = raid.new FireAa(target, attackers, in.flag("determineAttackers"));
    fire.casualtiesSoFar.addAll(in.entities("casualtiesSoFar", Unit.class));
    fire.dice = readDice(in);
    fire.casualties = readCasualties(in);
    return fire;
  }

  private static void writeResults(
      final @Nullable DiceRoll dice,
      final @Nullable CasualtyDetails casualties,
      final SaveFields out) {
    out.putObject("dice", dice, DiceRollJson::write);
    out.putObject(
        "casualties",
        casualties,
        (details, detailsOut) -> {
          detailsOut.putEntities("killed", details.getKilled());
          detailsOut.putEntities("damaged", details.getDamaged());
          detailsOut.put("autoCalculated", details.getAutoCalculated());
        });
  }

  private static @Nullable DiceRoll readDice(final SaveFields in) {
    return in.orNull("dice", field -> DiceRollJson.read(in.fields(field)));
  }

  private static @Nullable CasualtyDetails readCasualties(final SaveFields in) {
    return in.orNull(
        "casualties",
        field -> {
          final SaveFields details = in.fields(field);
          return new CasualtyDetails(
              details.entities("killed", Unit.class),
              details.entities("damaged", Unit.class),
              details.flag("autoCalculated"));
        });
  }

  /** Writes and reads one type of object that steps share, for the battle that they are part of. */
  private record SharedSaver<T>(
      String label,
      Class<T> type,
      SharedWriter<T> writer,
      BiFunction<IBattle, SaveFields, T> reader) {

    void write(final Object shared, final IBattle battle, final SaveFields out) {
      writer.write(type.cast(shared), battle, out);
    }
  }

  private interface SharedWriter<T> {
    void write(T shared, IBattle battle, SaveFields out);
  }
}
