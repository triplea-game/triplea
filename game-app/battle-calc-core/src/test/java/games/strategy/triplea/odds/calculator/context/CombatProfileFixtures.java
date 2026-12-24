package games.strategy.triplea.odds.calculator.context;

import games.strategy.triplea.odds.calculator.context.model.AntiAir;
import games.strategy.triplea.odds.calculator.context.model.CombatFlag;
import games.strategy.triplea.odds.calculator.context.model.CombatProfile;
import games.strategy.triplea.odds.calculator.context.model.DamageState;
import games.strategy.triplea.odds.calculator.context.model.Domain;
import games.strategy.triplea.odds.calculator.context.model.SupportCategory;
import games.strategy.triplea.odds.calculator.context.model.UnitTypeId;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;

/**
 * The one place tests build a {@link CombatProfile}, so each call site shows only the stats that
 * drive its outcome; combat-irrelevant fields default (single roll, undamaged, no support, no
 * flags, single hit-point).
 */
public final class CombatProfileFixtures {

  private CombatProfileFixtures() {}

  public static CombatProfile land(
      final String name, final int attack, final int defense, final int hitPoints) {
    return profile(name, attack, defense, hitPoints, Domain.LAND, null);
  }

  public static CombatProfile sea(
      final String name, final int attack, final int defense, final int hitPoints) {
    return profile(name, attack, defense, hitPoints, Domain.SEA, null);
  }

  public static CombatProfile air(
      final String name, final int attack, final int defense, final int hitPoints) {
    return profile(name, attack, defense, hitPoints, Domain.AIR, null);
  }

  /**
   * A multi-hit-point unit as a {@link CombatProfile#next} chain, full down to the last hit-point
   * whose successor is null (the hit that kills it).
   */
  public static CombatProfile multiHp(
      final String name,
      final int attack,
      final int defense,
      final int hitPoints,
      final Domain domain) {
    CombatProfile chain = null;
    for (int hp = 1; hp <= hitPoints; hp++) {
      chain = profile(name, attack, defense, hp, domain, chain);
    }
    return chain;
  }

  /** A first-strike sea unit (eg a submarine's sneak attack), FIRST_STRIKE flag set. */
  public static CombatProfile firstStrikeSea(
      final String name, final int attack, final int defense, final int hitPoints) {
    return withFlags(sea(name, attack, defense, hitPoints), CombatFlag.FIRST_STRIKE);
  }

  /** A pure AA gun: IS_AA flag set, no normal attack or defense, one die per plane each round. */
  public static CombatProfile aa(final String name, final int strength) {
    return withAntiAir(land(name, 0, 0, 1), new AntiAir(strength, -1, -1, Set.of(), "AA", false));
  }

  /** Copies {@code profile} with {@code antiAir} fire, IS_AA flag set. */
  public static CombatProfile withAntiAir(final CombatProfile profile, final AntiAir antiAir) {
    final EnumSet<CombatFlag> flags = EnumSet.copyOf(profile.flags());
    flags.add(CombatFlag.IS_AA);
    return new CombatProfile(
        profile.type(),
        profile.attack(),
        profile.defense(),
        profile.rolls(),
        antiAir,
        profile.hitPoints(),
        profile.domain(),
        profile.damage(),
        profile.gives(),
        profile.receives(),
        flags,
        profile.next());
  }

  /** A non-combatant cargo profile (eg a land unit riding a transport), IS_DEPENDENT flag set. */
  public static CombatProfile cargo(
      final String name, final int attack, final int defense, final int hitPoints) {
    return withFlags(land(name, attack, defense, hitPoints), CombatFlag.IS_DEPENDENT);
  }

  /**
   * A classic air-immune submarine: eligible to submerge (CAN_SUBMERGE) and untargetable by
   * aircraft without a friendly destroyer (CANNOT_BE_TARGETED_BY_ALL). A Revised sub carries only
   * the former — see {@code submarineTargetableByAir}.
   */
  public static CombatProfile submarine(
      final String name, final int attack, final int defense, final int hitPoints) {
    return withFlags(
        sea(name, attack, defense, hitPoints),
        CombatFlag.CAN_SUBMERGE,
        CombatFlag.CANNOT_BE_TARGETED_BY_ALL);
  }

  /** A Revised-style submarine: evades (CAN_SUBMERGE) yet is still targetable by aircraft. */
  public static CombatProfile submarineTargetableByAir(
      final String name, final int attack, final int defense, final int hitPoints) {
    return withFlags(sea(name, attack, defense, hitPoints), CombatFlag.CAN_SUBMERGE);
  }

  /** Copies {@code profile} firing {@code rolls} dice per body instead of the default one. */
  public static CombatProfile rolls(final CombatProfile profile, final int rolls) {
    return new CombatProfile(
        profile.type(),
        profile.attack(),
        profile.defense(),
        rolls,
        profile.antiAir(),
        profile.hitPoints(),
        profile.domain(),
        profile.damage(),
        profile.gives(),
        profile.receives(),
        profile.flags(),
        profile.next());
  }

  /** Copies {@code profile} firing AA only through {@code maxRoundsAa} (-1 = every round). */
  public static CombatProfile withMaxRoundsAa(final CombatProfile profile, final int maxRoundsAa) {
    final AntiAir aa = profile.antiAir();
    return withAntiAir(
        profile,
        new AntiAir(
            aa.strength(), maxRoundsAa, aa.maxAttacks(), aa.targets(), aa.type(), aa.damageable()));
  }

  /** Copies {@code profile} with a raw per-gun AA dice cap (-1 = infinite, else the finite cap). */
  public static CombatProfile withMaxAaAttacks(
      final CombatProfile profile, final int maxAaAttacks) {
    final AntiAir aa = profile.antiAir();
    return withAntiAir(
        profile,
        new AntiAir(
            aa.strength(), aa.maxRounds(), maxAaAttacks, aa.targets(), aa.type(), aa.damageable()));
  }

  /** Copies {@code profile} carrying exactly {@code flags}. */
  public static CombatProfile withFlags(final CombatProfile profile, final CombatFlag... flags) {
    final EnumSet<CombatFlag> flagSet = EnumSet.noneOf(CombatFlag.class);
    flagSet.addAll(Arrays.asList(flags));
    return new CombatProfile(
        profile.type(),
        profile.attack(),
        profile.defense(),
        profile.rolls(),
        profile.antiAir(),
        profile.hitPoints(),
        profile.domain(),
        profile.damage(),
        profile.gives(),
        profile.receives(),
        flagSet,
        profile.next());
  }

  /** Copies {@code profile} with a support bonus it emits. */
  public static CombatProfile gives(final CombatProfile profile, final SupportCategory category) {
    return new CombatProfile(
        profile.type(),
        profile.attack(),
        profile.defense(),
        profile.rolls(),
        profile.antiAir(),
        profile.hitPoints(),
        profile.domain(),
        profile.damage(),
        Set.of(category),
        profile.receives(),
        profile.flags(),
        profile.next());
  }

  /** Copies {@code profile} with a support bonus it consumes. */
  public static CombatProfile receives(
      final CombatProfile profile, final SupportCategory category) {
    return new CombatProfile(
        profile.type(),
        profile.attack(),
        profile.defense(),
        profile.rolls(),
        profile.antiAir(),
        profile.hitPoints(),
        profile.domain(),
        profile.damage(),
        profile.gives(),
        Set.of(category),
        profile.flags(),
        profile.next());
  }

  private static CombatProfile profile(
      final String name,
      final int attack,
      final int defense,
      final int hitPoints,
      final Domain domain,
      final CombatProfile next) {
    return new CombatProfile(
        new UnitTypeId(name),
        attack,
        defense,
        1,
        AntiAir.NONE,
        hitPoints,
        domain,
        new DamageState(0),
        Set.of(),
        Set.of(),
        EnumSet.noneOf(CombatFlag.class),
        next);
  }
}
