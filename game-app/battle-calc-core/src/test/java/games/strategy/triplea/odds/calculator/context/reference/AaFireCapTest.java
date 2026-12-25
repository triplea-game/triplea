package games.strategy.triplea.odds.calculator.context.reference;

import static games.strategy.triplea.odds.calculator.context.CombatProfileFixtures.aa;
import static games.strategy.triplea.odds.calculator.context.CombatProfileFixtures.sea;
import static games.strategy.triplea.odds.calculator.context.CombatProfileFixtures.withAntiAir;
import static games.strategy.triplea.odds.calculator.context.CombatProfileFixtures.withFlags;
import static games.strategy.triplea.odds.calculator.context.CombatProfileFixtures.withMaxAaAttacks;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.triplea.odds.calculator.context.model.CombatFlag;
import games.strategy.triplea.odds.calculator.context.model.CombatProfile;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Pins the wired per-round AA dice cap ({@link AaFireCap#cappedFiring}) against the engine's {@code
 * AaPowerStrengthAndRolls} allocation: total AA dice never exceed the live air-target count, finite
 * guns take dice strongest-first up to their per-gun cap, and a single infinite gun fills whatever
 * targets the finite guns leave. Each case reads the returned firing vector — the dice a gun rolls
 * are its {@code count * rolls} — since that vector is exactly what the simulator hands the roller.
 */
class AaFireCapTest {

  @Test
  void infiniteGunFiresOneDiePerAirTarget() {
    final Map<CombatProfile, Integer> firing = Map.of(aa("aaGun", 1), 1);

    assertThat(totalDice(AaFireCap.cappedFiring(firing, 3))).isEqualTo(3);
  }

  @Test
  void finiteGunIsCappedAtItsPerGunLimitWhenAirIsPlentiful() {
    final Map<CombatProfile, Integer> firing = Map.of(withMaxAaAttacks(aa("aaGun", 1), 3), 1);

    assertThat(totalDice(AaFireCap.cappedFiring(firing, 5))).isEqualTo(3);
  }

  @Test
  void finiteGunFiresEveryDieWhenAirExactlyMatchesItsCap() {
    final Map<CombatProfile, Integer> firing = Map.of(withMaxAaAttacks(aa("aaGun", 1), 3), 1);

    assertThat(totalDice(AaFireCap.cappedFiring(firing, 3))).isEqualTo(3);
  }

  @Test
  void finiteGunIsCappedAtTheAirTargetCountWhenAirIsScarce() {
    final Map<CombatProfile, Integer> firing = Map.of(withMaxAaAttacks(aa("aaGun", 1), 3), 1);

    assertThat(totalDice(AaFireCap.cappedFiring(firing, 2))).isEqualTo(2);
  }

  @Test
  void manyOneShotGunsAreCappedAtTheAirTargetCount() {
    final Map<CombatProfile, Integer> firing = Map.of(withMaxAaAttacks(aa("aaGun", 1), 1), 5);

    assertThat(totalDice(AaFireCap.cappedFiring(firing, 2))).isEqualTo(2);
  }

  @Test
  void noAirTargetsFiresNoDice() {
    final Map<CombatProfile, Integer> firing = Map.of(aa("aaGun", 1), 1);

    assertThat(AaFireCap.cappedFiring(firing, 0)).isEmpty();
  }

  @Test
  void infiniteGunFillsTheTargetsAFiniteGunLeaves() {
    final Map<CombatProfile, Integer> firing = new LinkedHashMap<>();
    firing.put(withMaxAaAttacks(aa("finiteGun", 2), 2), 1);
    firing.put(aa("infiniteGun", 1), 1);

    final Map<CombatProfile, Integer> rolled = AaFireCap.cappedFiring(firing, 3);

    assertThat(totalDice(rolled)).isEqualTo(3);
    assertThat(diceForGun(rolled, "finiteGun")).isEqualTo(2);
    assertThat(diceForGun(rolled, "infiniteGun")).isEqualTo(1);
  }

  @Test
  void twoFiniteGunsFireStrongestFirstAndTruncateTheWeaker() {
    final Map<CombatProfile, Integer> firing = new LinkedHashMap<>();
    firing.put(withMaxAaAttacks(aa("strongGun", 2), 3), 1);
    firing.put(withMaxAaAttacks(aa("weakGun", 1), 2), 1);

    final Map<CombatProfile, Integer> rolled = AaFireCap.cappedFiring(firing, 4);

    assertThat(totalDice(rolled)).isEqualTo(4);
    assertThat(diceForGun(rolled, "strongGun")).isEqualTo(3);
    assertThat(diceForGun(rolled, "weakGun")).isEqualTo(1);
  }

  /** The engine never applies best-of-rolls to AA fire, though LHTR sets it on every unit. */
  @Test
  void rollsItsAaStrengthAndNeverABestRoll() {
    final CombatProfile cruiser =
        withAntiAir(
            withFlags(sea("cruiser", 5, 5, 1), CombatFlag.CHOOSE_BEST_ROLL),
            aa("aaGun", 1).antiAir());

    final CombatProfile fired =
        AaFireCap.cappedFiring(Map.of(cruiser, 1), 3).keySet().iterator().next();

    assertThat(fired.attack()).isEqualTo(1);
    assertThat(fired.defense()).isEqualTo(1);
    assertThat(fired.flags()).doesNotContain(CombatFlag.CHOOSE_BEST_ROLL);
  }

  private static int totalDice(final Map<CombatProfile, Integer> firing) {
    return firing.entrySet().stream().mapToInt(e -> e.getValue() * e.getKey().rolls()).sum();
  }

  private static int diceForGun(final Map<CombatProfile, Integer> firing, final String typeName) {
    return firing.entrySet().stream()
        .filter(e -> e.getKey().type().name().equals(typeName))
        .mapToInt(e -> e.getValue() * e.getKey().rolls())
        .sum();
  }
}
