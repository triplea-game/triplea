package games.strategy.triplea.odds.calculator;

import static games.strategy.triplea.delegate.GameDataTestUtil.aaGun;
import static games.strategy.triplea.delegate.GameDataTestUtil.americans;
import static games.strategy.triplea.delegate.GameDataTestUtil.armour;
import static games.strategy.triplea.delegate.GameDataTestUtil.artillery;
import static games.strategy.triplea.delegate.GameDataTestUtil.battleship;
import static games.strategy.triplea.delegate.GameDataTestUtil.bomber;
import static games.strategy.triplea.delegate.GameDataTestUtil.carrier;
import static games.strategy.triplea.delegate.GameDataTestUtil.destroyer;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.makeGameLowLuck;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static games.strategy.triplea.delegate.GameDataTestUtil.submarine;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.GameDataTestUtil.transport;
import static games.strategy.triplea.odds.calculator.BattleCalcAgreement.assertIdenticalSurvivorsUnderAlwaysHits;
import static games.strategy.triplea.odds.calculator.BattleCalcAgreement.countByType;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.data.gameparser.GameParseException;
import games.strategy.engine.data.properties.BooleanProperty;
import games.strategy.engine.data.properties.IEditableProperty;
import games.strategy.engine.random.PlainRandomSource;
import games.strategy.engine.random.ScriptedRandomSource;
import games.strategy.triplea.Constants;
import games.strategy.triplea.attachments.UnitSupportAttachment;
import games.strategy.triplea.delegate.TechAdvance;
import games.strategy.triplea.delegate.TerritoryEffectHelper;
import games.strategy.triplea.odds.calculator.adapter.EngineRandomSource;
import games.strategy.triplea.odds.calculator.adapter.GameDataBattleAdapter;
import games.strategy.triplea.odds.calculator.context.model.BattleOptions;
import games.strategy.triplea.odds.calculator.context.model.BattleResult;
import games.strategy.triplea.odds.calculator.context.model.BattleScenario;
import games.strategy.triplea.odds.calculator.context.reference.ReferenceBattleSimulator;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.triplea.util.Tuple;

/**
 * The differential harness (design §9, the permanent CI gate) — the acceptance bar that keeps the
 * new {@code GameData}-free calc bit-honest against the engine it replaces. The oracle is the
 * <em>existing</em> {@link BattleCalculator} (a real {@code MustFightBattle} over a cloned {@code
 * GameData}); it is never reimplemented, only called. The same units and the same {@code
 * IRandomSource} feed both the oracle and the new {@link ReferenceBattleSimulator} (via the {@link
 * GameDataBattleAdapter}, the one acceptance test allowed to touch {@code GameData} because it
 * drives the oracle side).
 *
 * <p>Two oracles by regime: under {@code alwaysHits} luck is removed and the outcome is
 * rules-determined, so survivor counts must be <em>identical</em>; under a seeded source only the
 * distribution is comparable, so win% is asserted within a tolerance.
 *
 * <p>The adapter and reference simulator are wired, so these cases run green and hold the bar. The
 * matrix seeds the seams the model reshapes most — casualty timing, targeting, damage migration,
 * and the per-flag rules baked from map Properties; V2-vs-V3 bombard and the broad random sweep are
 * deferred to the Phase-3 fuzzing gate.
 */
class BattleCalcDifferentialTest extends AbstractClientSettingTestCase {

  /** Fixed so the seeded comparison is reproducible build to build. */
  private static final long SEED = 20260906L;

  @Test
  void alwaysHitsGivesIdenticalSurvivorsForAnInfantryBrawl() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    final Territory germany = territory("Germany", gameData);

    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData,
        russians(gameData),
        germans(gameData),
        germany,
        infantry(gameData).create(3, russians(gameData)),
        infantry(gameData).create(2, germans(gameData)));
  }

  /**
   * The oracle for default-casualty-order fidelity: a mixed-unit fight with NO order-of-losses set,
   * so both paths take casualties by the engine default ({@code CasualtyOrderOfLosses}, a power/TUV
   * sort — NOT cost-ascending). Under {@code alwaysHits} the survivors on the winning side are
   * exactly whatever that order spared, so identical survivor counts by type pin that the new path
   * reproduces the default order rather than guessing. This, not {@code OolCasualtyOrderTest}'s
   * fallback case, is what owns default-order correctness.
   */
  @Test
  void alwaysHitsWithMixedUnitTypesAndNoOolAgreesOnSurvivorsByType() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    final Territory germany = territory("Germany", gameData);
    final Collection<Unit> attacking = infantry(gameData).create(4, russians(gameData));
    attacking.addAll(armour(gameData).create(2, russians(gameData)));

    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData,
        russians(gameData),
        germans(gameData),
        germany,
        attacking,
        infantry(gameData).create(3, germans(gameData)));
  }

  /**
   * The low-luck + non-standard-dice oracle: with low luck on and eight-sided dice, {@code
   * alwaysHits} still exercises the low-luck arithmetic (guaranteed hits are {@code power /
   * diceSides} plus a remainder die that the always-0 source resolves deterministically), so
   * survivors stay exactly comparable. A one-round wipe isolates the dice model — the attacker
   * removes all four defenders whatever the dice, so the attacker's survivor count is driven purely
   * by the defender's low-luck return fire (power 8 → one guaranteed hit at eight sides, versus two
   * at six sides, versus four under all-hit normal dice). Identical survivors therefore pin that
   * the new path reads both {@code lowLuck} and {@code diceSides} off the scenario rather than
   * baking in normal six-sided dice.
   */
  @Test
  void alwaysHitsUnderLowLuckAndEightSidedDiceMatchesTheEngine() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    makeGameLowLuck(gameData);
    gameData.setDiceSides(8);
    final Territory germany = territory("Germany", gameData);

    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData,
        russians(gameData),
        germans(gameData),
        germany,
        infantry(gameData).create(30, russians(gameData)),
        infantry(gameData).create(4, germans(gameData)));
  }

  /**
   * Maps such as Civil War stop a battle after a fixed number of rounds and call it a draw. Under
   * low luck one round leaves both sides standing, where a fight to the end would not.
   */
  @Test
  void landBattleStopsAtTheMapsRoundLimit() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    makeGameLowLuck(gameData);
    gameData.getProperties().set(Constants.LAND_BATTLE_ROUNDS, 1);

    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData,
        russians(gameData),
        germans(gameData),
        territory("Germany", gameData),
        infantry(gameData).create(6, russians(gameData)),
        infantry(gameData).create(6, germans(gameData)));
  }

  @Test
  void seaBattleStopsAtTheMapsRoundLimit() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    makeGameLowLuck(gameData);
    gameData.getProperties().set(Constants.SEA_BATTLE_ROUNDS, 2);

    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData,
        americans(gameData),
        germans(gameData),
        territory("1 Sea Zone", gameData),
        destroyer(gameData).create(6, americans(gameData)),
        destroyer(gameData).create(6, germans(gameData)));
  }

  /**
   * Support fidelity in the one regime where a strength bonus is observable: low luck plus {@code
   * alwaysHits}. Normal all-hit dice saturate strength (everything hits), but low luck derives its
   * guaranteed hits from summed power, so artillery support raising {@code floor(power /
   * diceSides)} changes the result. Four artillery lend +1 attack to four infantry; with the bonus
   * the attacker clears the three defenders in one round, without it the fight runs a second round
   * and costs an extra attacker — so identical survivors pin that the adapter bakes the artillery
   * support the engine applies. If the support list were still empty, the new path would lose the
   * extra hit and diverge here.
   */
  @Test
  void alwaysHitsUnderLowLuckWithArtillerySupportMatchesTheEngine() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    makeGameLowLuck(gameData);
    final Territory germany = territory("Germany", gameData);
    final Collection<Unit> attacking = artillery(gameData).create(4, russians(gameData));
    attacking.addAll(infantry(gameData).create(4, russians(gameData)));

    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData,
        russians(gameData),
        germans(gameData),
        germany,
        attacking,
        infantry(gameData).create(3, germans(gameData)));
  }

  /**
   * Infrastructure that fights, eg: a fort, rolls in main combat but is never a casualty of it. The
   * defending artillery is made that fort, weaker than the infantry so the default casualty order
   * would lose it first.
   */
  @Test
  void hitsPassOverInfrastructureThatFights() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    artillery(gameData).getUnitAttachment().setIsInfrastructure(true).setDefense(1);
    final Collection<Unit> defending = infantry(gameData).create(2, germans(gameData));
    defending.addAll(artillery(gameData).create(1, germans(gameData)));

    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData,
        russians(gameData),
        germans(gameData),
        territory("Germany", gameData),
        infantry(gameData).create(2, russians(gameData)),
        defending);
  }

  /**
   * A cannon that attacks beside infantry, eg: in House of Habsburg, takes no hit but is lost with
   * the attack once the infantry is dead.
   */
  @Test
  void attackingInfrastructureIsLostWithTheBattle() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();

    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData,
        russians(gameData),
        germans(gameData),
        territory("Germany", gameData),
        infantryAndInfrastructureArtillery(gameData, 1),
        infantry(gameData).create(3, germans(gameData)));
  }

  @Test
  void attackingInfrastructureIsLostWhenBothSidesDie() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();

    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData,
        russians(gameData),
        germans(gameData),
        territory("Germany", gameData),
        infantryAndInfrastructureArtillery(gameData, 1),
        infantry(gameData).create(2, germans(gameData)));
  }

  @Test
  void attackingInfrastructureAloneIsLostWithoutABattle() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();

    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData,
        russians(gameData),
        germans(gameData),
        territory("Germany", gameData),
        infantryAndInfrastructureArtillery(gameData, 0),
        infantry(gameData).create(1, germans(gameData)));
  }

  /** The planes alone would leave the factory to the defender. */
  @Test
  void planesWithInfrastructureThatFightsCaptureTheFactory() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    final Collection<Unit> attacking = infantryAndInfrastructureArtillery(gameData, 0);
    attacking.addAll(fighter(gameData).create(2, russians(gameData)));
    final Collection<Unit> defending = infantry(gameData).create(1, germans(gameData));
    defending.addAll(units(gameData, Constants.UNIT_TYPE_FACTORY, 1, germans(gameData)));

    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData,
        russians(gameData),
        germans(gameData),
        territory("Germany", gameData),
        attacking,
        defending);
  }

  /** Each side scores two low-luck hits at most, so there is something left to retreat. */
  @Test
  void attackingInfrastructureThatRetreatsSurvives() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    makeGameLowLuck(gameData);
    final BattleOptions retreatAfterOneRound =
        new BattleOptions(false, List.of(), List.of(), 1, -1, false, false);

    final BattleResult result =
        new ReferenceBattleSimulator()
            .simulate(
                new GameDataBattleAdapter()
                    .toScenario(
                        russians(gameData),
                        germans(gameData),
                        territory("Germany", gameData),
                        infantryAndInfrastructureArtillery(gameData, 6),
                        infantry(gameData).create(3, germans(gameData)),
                        List.of(),
                        List.of(),
                        retreatAfterOneRound),
                1,
                new EngineRandomSource(ScriptedRandomSource.alwaysHits()))
            .results()
            .get(0);

    assertThat(countByType(result.attackerSurvivors())).containsEntry("artillery", 1);
    assertThat(countByType(result.defenderSurvivors())).containsOnlyKeys("infantry");
  }

  /** The Russian infantry and one artillery, which is made infrastructure that still fights. */
  private static Collection<Unit> infantryAndInfrastructureArtillery(
      final GameData gameData, final int infantry) {
    artillery(gameData).getUnitAttachment().setIsInfrastructure(true);
    final Collection<Unit> units = infantry(gameData).create(infantry, russians(gameData));
    units.addAll(artillery(gameData).create(1, russians(gameData)));
    return units;
  }

  /**
   * Enemy (debuff) support fidelity, the §5.5 headline. No bundled map carries a normal-combat
   * enemy support — TWW's only one is AA — so an enemy strength rule is synthesized onto a loaded
   * REVISED the same way REVISED's own old-artillery support is synthesized: russian armour cuts
   * german infantry defense by two, to zero. Under low luck plus {@code alwaysHits} the debuffed
   * defenders score no hits, so the attacker keeps all four armour; the old allied-only gate
   * dropped enemy support entirely and would leave the defenders defending at two, scoring a hit
   * that costs the attacker an armour — so identical survivors pin that the adapter now bakes the
   * enemy debuff the engine applies.
   */
  @Test
  void alwaysHitsUnderLowLuckWithEnemyStrengthDebuffMatchesTheEngine() throws GameParseException {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    makeGameLowLuck(gameData);
    injectEnemyStrengthDebuff(
        gameData, armour(gameData), infantry(gameData), russians(gameData), -2);
    // Compute the lazily-cached support list now, so the oracle and the new path both read the
    // injected rule, and guard against a silent no-op where the debuff reaches neither calculator.
    assertThat(gameData.getUnitTypeList().getSupportRules())
        .anyMatch(UnitSupportAttachment::getEnemy);

    final Territory germany = territory("Germany", gameData);

    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData,
        russians(gameData),
        germans(gameData),
        germany,
        armour(gameData).create(4, russians(gameData)),
        infantry(gameData).create(3, germans(gameData)));
  }

  /**
   * With "Choose AA Casualties" on, as Global 1940 has it, AA hits take the weakest planes instead
   * of random ones. The bombers come last so that a random pick, all zeros here, reaches them.
   */
  @Test
  void chosenAaCasualtiesAreTheWeakestPlanes() {
    final GameData gameData = TestMapGameData.GLOBAL1940.getGameData();
    // The Russians are not at war with Germany yet, and AA fires only at enemies.
    final GamePlayer british = player(gameData, "British");
    final Collection<Unit> attacking = infantry(gameData).create(1, british);
    attacking.addAll(fighter(gameData).create(2, british));
    attacking.addAll(bomber(gameData).create(2, british));
    final Collection<Unit> defending = infantry(gameData).create(1, germans(gameData));
    defending.addAll(aaGun(gameData).create(1, germans(gameData)));

    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData, british, germans(gameData), territory("Germany", gameData), attacking, defending);
  }

  /**
   * An AA hit destroys a fighter with two hit points, unless the gun is {@code damageableAA}. Only
   * damaged, it would outlive the infantry in main combat.
   */
  @Test
  void anAaHitKillsAMultiHitPlaneOutright() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    fighter(gameData).getUnitAttachment().setHitPoints(2);
    final Collection<Unit> attacking = infantry(gameData).create(2, russians(gameData));
    attacking.addAll(fighter(gameData).create(1, russians(gameData)));
    final Collection<Unit> defending = infantry(gameData).create(2, germans(gameData));
    defending.addAll(aaGun(gameData).create(1, germans(gameData)));

    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData,
        russians(gameData),
        germans(gameData),
        territory("Germany", gameData),
        attacking,
        defending);
  }

  @Test
  void aChosenAaHitKillsAMultiHitPlaneOutright() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    setBooleanProperty(gameData, Constants.CHOOSE_AA, true);
    fighter(gameData).getUnitAttachment().setHitPoints(2);
    final Collection<Unit> attacking = fighter(gameData).create(1, russians(gameData));
    attacking.addAll(bomber(gameData).create(1, russians(gameData)));
    final Collection<Unit> defending = infantry(gameData).create(1, germans(gameData));
    defending.addAll(aaGun(gameData).create(1, germans(gameData)));

    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData,
        russians(gameData),
        germans(gameData),
        territory("Germany", gameData),
        attacking,
        defending);
  }

  /**
   * Each hit point is a target of its own for {@code damageableAA}, so with all zeros drawn two of
   * the three hits take the first fighter down.
   */
  @Test
  void damageableAaHitsTakeSingleHitPoints() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    fighter(gameData).getUnitAttachment().setHitPoints(2);
    aaGun(gameData).getUnitAttachment().setDamageableAa(true);
    infantry(gameData).getUnitAttachment().setDefense(0);
    final Collection<Unit> defending = infantry(gameData).create(1, germans(gameData));
    defending.addAll(aaGun(gameData).create(1, germans(gameData)));

    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData,
        russians(gameData),
        germans(gameData),
        territory("Germany", gameData),
        fighter(gameData).create(3, russians(gameData)),
        defending);
  }

  /** The two hits go to the fighter as a whole, not to the bomber, whose loss would cost more. */
  @Test
  void chosenDamageableAaHitsTakeSingleHitPoints() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    setBooleanProperty(gameData, Constants.CHOOSE_AA, true);
    fighter(gameData).getUnitAttachment().setHitPoints(2);
    aaGun(gameData).getUnitAttachment().setDamageableAa(true);
    infantry(gameData).getUnitAttachment().setDefense(0);
    final Collection<Unit> attacking = fighter(gameData).create(1, russians(gameData));
    attacking.addAll(bomber(gameData).create(1, russians(gameData)));
    final Collection<Unit> defending = infantry(gameData).create(1, germans(gameData));
    defending.addAll(aaGun(gameData).create(1, germans(gameData)));

    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData,
        russians(gameData),
        germans(gameData),
        territory("Germany", gameData),
        attacking,
        defending);
  }

  /**
   * Guns of another {@code typeAA} fire on their own. The damageable artillery only damages a
   * fighter; the ordinary gun then destroys one. As one group, they would destroy both.
   */
  @Test
  void aaGunsOfDifferentKindsFireSeparately() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    fighter(gameData).getUnitAttachment().setHitPoints(2);
    infantry(gameData).getUnitAttachment().setDefense(0);
    aaGun(gameData).getUnitAttachment().setMaxAaAttacks(1);
    final var flak = artillery(gameData).getUnitAttachment();
    flak.setIsAaForCombatOnly(true).setAttackAa(1).setMaxAaAttacks(1).setDefense(0);
    flak.setTypeAa("A first");
    flak.setDamageableAa(true);
    final Collection<Unit> defending = infantry(gameData).create(1, germans(gameData));
    defending.addAll(artillery(gameData).create(1, germans(gameData)));
    defending.addAll(aaGun(gameData).create(1, germans(gameData)));

    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData,
        russians(gameData),
        germans(gameData),
        territory("Germany", gameData),
        fighter(gameData).create(2, russians(gameData)),
        defending);
  }

  /** Two kinds of gun roll a die each at a lone fighter, enough to shoot down both hit points. */
  @Test
  void eachKindOfAaGunHasItsOwnDice() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    fighter(gameData).getUnitAttachment().setHitPoints(2);
    aaGun(gameData).getUnitAttachment().setDamageableAa(true);
    infantry(gameData).getUnitAttachment().setDefense(0);
    final var flak = artillery(gameData).getUnitAttachment();
    flak.setIsAaForCombatOnly(true).setAttackAa(1).setMaxAaAttacks(1).setDefense(0);
    flak.setTypeAa("A first");
    flak.setDamageableAa(true);
    final Collection<Unit> defending = infantry(gameData).create(1, germans(gameData));
    defending.addAll(artillery(gameData).create(1, germans(gameData)));
    defending.addAll(aaGun(gameData).create(1, germans(gameData)));

    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData,
        russians(gameData),
        germans(gameData),
        territory("Germany", gameData),
        fighter(gameData).create(1, russians(gameData)),
        defending);
  }

  /** "Low Luck for AntiAircraft" makes AA fire low luck while the rest of the battle rolls dice. */
  @Test
  void aaFireIsLowLuckWhenOnlyAaIsSetTo() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    setBooleanProperty(gameData, Constants.LL_AA_ONLY, true);
    final Collection<Unit> attacking = fighter(gameData).create(6, russians(gameData));
    final Collection<Unit> defending = infantry(gameData).create(1, germans(gameData));
    defending.addAll(aaGun(gameData).create(1, germans(gameData)));

    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData,
        russians(gameData),
        germans(gameData),
        territory("Germany", gameData),
        attacking,
        defending);
  }

  /**
   * A support that is both strength and roll ({@code dice="roll:strength"}) must apply in both the
   * engine's strength and roll pools. No bundled map declares one, so an allied dual support is
   * synthesized onto REVISED: russian armour lends each attacking infantry +1 attack and +1 roll.
   * Under low luck the roll half turns each supported infantry's single die into two, so the
   * attacker scores an extra hit and wipes the defenders a round sooner; the old adapter filed the
   * attachment as strength-only and dropped the roll half, losing that hit and an extra attacker —
   * so identical survivors pin that both halves are now baked.
   */
  @Test
  void alwaysHitsUnderLowLuckWithDualStrengthAndRollSupportMatchesTheEngine()
      throws GameParseException {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    makeGameLowLuck(gameData);
    injectDualStrengthAndRollSupport(
        gameData, armour(gameData), infantry(gameData), russians(gameData), 1);
    // Compute the lazily-cached support list now, so the oracle and the new path both read the
    // injected rule, and guard against a silent no-op where the dual support never reaches either.
    assertThat(gameData.getUnitTypeList().getSupportRules())
        .anyMatch(rule -> rule.getStrength() && rule.getRoll());

    final Territory germany = territory("Germany", gameData);
    final Collection<Unit> attacking = infantry(gameData).create(3, russians(gameData));
    attacking.addAll(armour(gameData).create(1, russians(gameData)));

    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData,
        russians(gameData),
        germans(gameData),
        germany,
        attacking,
        infantry(gameData).create(3, germans(gameData)));
  }

  /**
   * Suicide units, eg: gas or a V2 rocket, fire once and are gone, and no enemy hit is spent on
   * them. The other attackers win the battle or take the return fire.
   */
  @Test
  void attackingSuicideUnitsFireOnceAndAreGone() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    armour(gameData).getUnitAttachment().setIsSuicideOnAttack(true);
    final Collection<Unit> attacking = infantry(gameData).create(4, russians(gameData));
    attacking.addAll(armour(gameData).create(2, russians(gameData)));

    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData,
        russians(gameData),
        germans(gameData),
        territory("Germany", gameData),
        attacking,
        infantry(gameData).create(3, germans(gameData)));
  }

  @Test
  void defendingSuicideUnitsFireOnceAndAreGone() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    artillery(gameData).getUnitAttachment().setIsSuicideOnDefense(true);
    final Collection<Unit> defending = infantry(gameData).create(2, germans(gameData));
    defending.addAll(artillery(gameData).create(2, germans(gameData)));

    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData,
        russians(gameData),
        germans(gameData),
        territory("Germany", gameData),
        infantry(gameData).create(3, russians(gameData)),
        defending);
  }

  /** A first-strike suicide unit, eg: a midget submarine, is gone before main combat. */
  @Test
  void firstStrikeSuicideUnitsAreGoneBeforeMainCombat() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    submarine(gameData).getUnitAttachment().setIsSuicideOnAttack(true);
    final Collection<Unit> attacking = submarine(gameData).create(2, americans(gameData));
    attacking.addAll(battleship(gameData).create(1, americans(gameData)));

    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData,
        americans(gameData),
        germans(gameData),
        territory("1 Sea Zone", gameData),
        attacking,
        carrier(gameData).create(4, germans(gameData)));
  }

  /** A suicide land unit, eg: a Fallen Empire hellrider, takes no part in a sea battle. */
  @Test
  void suicideUnitsCarriedAtSeaSurvive() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    infantry(gameData).getUnitAttachment().setIsSuicideOnAttack(true);
    // The defender hits nothing, so only the suicide rule could cost the attacker a unit.
    destroyer(gameData).getUnitAttachment().setDefense(0);
    final List<Unit> transports = transport(gameData).create(1, americans(gameData));
    final Collection<Unit> cargo = infantry(gameData).create(2, americans(gameData));
    cargo.forEach(unit -> unit.setTransportedBy(transports.get(0)));
    final Collection<Unit> attacking = destroyer(gameData).create(2, americans(gameData));
    attacking.addAll(transports);
    attacking.addAll(cargo);

    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData,
        americans(gameData),
        germans(gameData),
        territory("1 Sea Zone", gameData),
        attacking,
        destroyer(gameData).create(1, germans(gameData)));
  }

  @Test
  void aSuicideTransportTakesItsCargoWithIt() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    transport(gameData).getUnitAttachment().setIsSuicideOnAttack(true);
    final List<Unit> transports = transport(gameData).create(1, americans(gameData));
    final Collection<Unit> cargo = infantry(gameData).create(2, americans(gameData));
    cargo.forEach(unit -> unit.setTransportedBy(transports.get(0)));
    final Collection<Unit> attacking = destroyer(gameData).create(2, americans(gameData));
    attacking.addAll(transports);
    attacking.addAll(cargo);

    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData,
        americans(gameData),
        germans(gameData),
        territory("1 Sea Zone", gameData),
        attacking,
        transport(gameData).create(1, germans(gameData)));
  }

  /**
   * §5.7 probe — support-adjusted casualty ordering. The engine ranks casualties by
   * support-adjusted power ({@code CasualtyOrderOfLosses}): a heavily supported infantry outranks
   * an armour, so the engine sheds the armour first, whereas the bounded calc ranks by base attack
   * and sheds the infantry. A synthesized artillery->infantry +3 attack support lifts the one
   * attacking infantry's attack to 5, above the armour's 3; the attacker takes exactly one casualty
   * (one defending infantry scores one low-luck hit, then dies), so the surviving TYPE differs —
   * engine keeps the infantry, base-order bounded keeps the armour. Pins whether §5.7 is
   * observable.
   */
  @Test
  void alwaysHitsUnderLowLuckSupportAdjustsCasualtyOrderLikeTheEngine() throws GameParseException {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    makeGameLowLuck(gameData);
    injectStrongOffenseSupport(
        gameData, artillery(gameData), infantry(gameData), russians(gameData), 3);

    final Territory germany = territory("Germany", gameData);
    final Collection<Unit> attacking = artillery(gameData).create(1, russians(gameData));
    attacking.addAll(infantry(gameData).create(1, russians(gameData)));
    attacking.addAll(armour(gameData).create(1, russians(gameData)));

    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData,
        russians(gameData),
        germans(gameData),
        germany,
        attacking,
        infantry(gameData).create(1, germans(gameData)));
  }

  /** Marines that land from the sea attack with their bonus. */
  @Test
  void marinesAttackStrongerWhenAmphibious() {
    final GameData gameData = TestMapGameData.GLOBAL1940.getGameData();
    makeGameLowLuck(gameData);
    final GamePlayer americans = player(gameData, "Americans");
    final Collection<Unit> marines = units(gameData, "marine", 6, americans);
    marines.forEach(marine -> marine.setWasAmphibious(true));

    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData,
        americans,
        germans(gameData),
        territory("Germany", gameData),
        marines,
        infantry(gameData).create(4, germans(gameData)));
  }

  /** Six British fighters with Jet Power score 5 low-luck hits in Russia's defense, not 4. */
  @Test
  void alliedDefendersFightWithTheirOwnTech() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    makeGameLowLuck(gameData);
    final GamePlayer british = player(gameData, "British");
    gameData.performChange(
        ChangeFactory.attachmentPropertyChange(
            british.getTechAttachment(), true, TechAdvance.TECH_PROPERTY_JET_POWER));
    final Collection<Unit> defending = infantry(gameData).create(1, russians(gameData));
    defending.addAll(fighter(gameData).create(6, british));

    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData,
        germans(gameData),
        russians(gameData),
        territory("Russia", gameData),
        armour(gameData).create(20, germans(gameData)),
        defending);
  }

  /** In Pacific, everyone Japan attacks in the first round defends at 1. */
  @Test
  void aDominatingFirstRoundAttackerFacesDefendersAtOne() {
    final GameData gameData = TestMapGameData.PACIFIC_INCOMPLETE.getGameData();
    makeGameLowLuck(gameData);
    final GamePlayer japanese = player(gameData, "Japanese");
    final GamePlayer americans = player(gameData, "Americans");
    while (!japanese.equals(gameData.getSequence().getStep().getPlayerId())) {
      gameData.getSequence().next();
    }

    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData,
        japanese,
        americans,
        territory("Hong Kong", gameData),
        infantry(gameData).create(12, japanese),
        infantry(gameData).create(6, americans));
  }

  /**
   * chooseBestRoll fidelity for a combat-AA unit that reaches no air. The engine fires such a unit
   * through the main phase ({@code MainOffenseCombatValue} honors chooseBestRoll irrespective of
   * {@code isAaForCombatOnly} — only {@code Aa*CombatValue} force it off), so its multi-roll power
   * is the best-of-dice value, not the summed value. A synthesized attacking armour is made
   * combat-AA with a non-air {@code targetsAa} and a zero {@code offensiveAttackAa} — so the engine
   * fires no AA strike and only the main-combat roll distinguishes — and given three attack rolls
   * with chooseBestRoll on. Under low luck the best-of-rolls power is {@code min(3 + (3 - 1), 6) =
   * 5} (one guaranteed hit), against the summed {@code 3 * 3 = 9} (two hits); the two defending
   * infantry trade their one low-luck hit to sink the lone armour either way, so the surviving
   * defender count is the discriminator — one infantry lives under best-of-rolls, none under
   * summed. A guard that suppressed chooseBestRoll for every {@code isAaForCombatOnly} unit would
   * sum the rolls, kill both defenders, and diverge from the engine here.
   */
  @Test
  void alwaysHitsUnderLowLuckCombatAaWithNoAirTargetHonorsChooseBestRoll() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    makeGameLowLuck(gameData);
    injectCombatAaWithNoAirTargetAndBestRoll(armour(gameData), artillery(gameData), 3, 3);

    final Territory germany = territory("Germany", gameData);

    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData,
        russians(gameData),
        germans(gameData),
        germany,
        armour(gameData).create(1, russians(gameData)),
        infantry(gameData).create(2, germans(gameData)));
  }

  @Test
  void seededRunsAgreeOnAttackerWinPercentWithinTolerance() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    final Territory germany = territory("Germany", gameData);
    final GamePlayer attacker = russians(gameData);
    final GamePlayer defender = germans(gameData);
    final Collection<Unit> attacking = infantry(gameData).create(5, attacker);
    final Collection<Unit> defending = infantry(gameData).create(5, defender);

    final BattleCalculator oracle = new BattleCalculator(gameData);
    oracle.setRandomSource(new PlainRandomSource(SEED));
    final double oracleWinPercent =
        oracle
            .calculate(
                attacker,
                defender,
                germany,
                attacking,
                defending,
                List.of(),
                TerritoryEffectHelper.getEffects(germany),
                false,
                2000)
            .getAttackerWinPercent();

    final BattleScenario scenario =
        new GameDataBattleAdapter()
            .toScenario(
                attacker,
                defender,
                germany,
                attacking,
                defending,
                List.of(),
                TerritoryEffectHelper.getEffects(germany),
                new BattleOptions(false, List.of(), List.of()));
    // Separate same-seed source per side: the oracle exhausts its 2000 runs before the new path
    // starts, so a shared instance would diverge — same seed keeps both sequences identical.
    final double newWinPercent =
        new ReferenceBattleSimulator()
            .simulate(scenario, 2000, new EngineRandomSource(new PlainRandomSource(SEED)))
            .attackerWinPercent();

    // Distributional guard, not an exact oracle — exact fidelity is owned by the alwaysHits cases.
    // within(0.1) (10 percentage points) was slack enough to pass a badly-wrong impl; 2000 runs
    // shrink the sampling spread enough to hold ~3 points, at the cost of 2000 engine clones here.
    assertThat(newWinPercent).isCloseTo(oracleWinPercent, within(0.03));
  }

  /**
   * The scenarios the vector model reshapes hardest — each one a place where casualty timing,
   * targeting, or damage migration diverges from naive per-unit iteration. All go green only after
   * Phase-2 integration wires the adapter and simulator.
   */
  @Nested
  class ReshapingMatrix {
    @Test
    void destroyerVersusSubmarineSurvivorsMatchTheEngine() {
      final GameData gameData = TestMapGameData.REVISED.getGameData();
      final Territory seaZone = territory("1 Sea Zone", gameData);

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans(gameData),
          seaZone,
          destroyer(gameData).create(2, americans(gameData)),
          submarine(gameData).create(2, germans(gameData)));
    }

    @Test
    void transportCasualtyRestrictionMatchesTheEngine() {
      final GameData gameData = TestMapGameData.REVISED.getGameData();
      final Territory seaZone = territory("1 Sea Zone", gameData);

      final Collection<Unit> defenders = transport(gameData).create(1, germans(gameData));
      defenders.addAll(submarine(gameData).create(1, germans(gameData)));

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans(gameData),
          seaZone,
          submarine(gameData).create(2, americans(gameData)),
          defenders);
    }

    /**
     * Submerge as a retreat migration: defending subs facing pure air with no destroyer evade under
     * water and survive, where naive per-unit iteration would let the planes grind them out. The
     * submerged subs must show up as defender survivors, matching the engine.
     */
    @Test
    void subsSubmergeAgainstPureAirMatchesTheEngine() {
      final GameData gameData = TestMapGameData.REVISED.getGameData();
      final Territory seaZone = territory("1 Sea Zone", gameData);

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans(gameData),
          seaZone,
          fighter(gameData).create(2, americans(gameData)),
          submarine(gameData).create(2, germans(gameData)));
    }

    /**
     * The submerge property gate: with {@code Submersible Subs} off (and no defending-submerge
     * variant), defending subs facing pure air cannot dive — they neither submerge nor can be hit
     * by the air, so both sides remain exactly as the engine leaves them. Contrast {@link
     * #subsSubmergeAgainstPureAirMatchesTheEngine}, which runs with the Revised default on.
     */
    @Test
    void subsCannotSubmergeAgainstPureAirWhenSubmersibleSubsIsOff() {
      final GameData gameData = TestMapGameData.REVISED.getGameData();
      setBooleanProperty(gameData, Constants.SUBMERSIBLE_SUBS, false);
      final Territory seaZone = territory("1 Sea Zone", gameData);

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans(gameData),
          seaZone,
          fighter(gameData).create(2, americans(gameData)),
          submarine(gameData).create(2, germans(gameData)));
    }

    /**
     * WW2V2 gives a defending sub a sneak attack: with no attacking destroyer, the defending sub
     * fires in the sub phase and sinks the lone attacking carrier before it returns fire, so the
     * sub survives untouched. REVISED runs WW2V2 on by default.
     */
    @Test
    void ww2v2GivesADefendingSubASneakAttack() {
      final GameData gameData = TestMapGameData.REVISED.getGameData();
      final Territory seaZone = territory("1 Sea Zone", gameData);

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans(gameData),
          seaZone,
          carrier(gameData).create(1, americans(gameData)),
          submarine(gameData).create(1, germans(gameData)));
    }

    /**
     * The defendingSubsSneakAttack rule grants the same sneak with WW2V2 off: the defending sub
     * still opens fire in the sub phase and survives. Contrast {@link
     * #withoutTheSneakRulesADefendingSubFiresInMainCombat}, the identical fight with neither rule.
     */
    @Test
    void defendingSubsSneakAttackGivesADefendingSubASneakWithoutWw2v2() {
      final GameData gameData = TestMapGameData.REVISED.getGameData();
      setBooleanProperty(gameData, Constants.WW2V2, false);
      setBooleanProperty(gameData, Constants.DEFENDING_SUBS_SNEAK_ATTACK, true);
      final Territory seaZone = territory("1 Sea Zone", gameData);

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans(gameData),
          seaZone,
          carrier(gameData).create(1, americans(gameData)),
          submarine(gameData).create(1, germans(gameData)));
    }

    /**
     * With neither WW2V2 nor defendingSubsSneakAttack, a defending sub has no sneak — it fires in
     * main combat, trading simultaneously with the carrier, so the carrier takes the sub down with
     * it and neither survives. This is the live-bug pin: a defender-blind first-strike rule would
     * wrongly let the sub open fire and spare it. The discriminator depends on the carrier being
     * 1-HP — a 2-HP attacker would survive the single sub hit and blur the sneak-vs-main outcome.
     */
    @Test
    void withoutTheSneakRulesADefendingSubFiresInMainCombat() {
      final GameData gameData = TestMapGameData.REVISED.getGameData();
      setBooleanProperty(gameData, Constants.WW2V2, false);
      setBooleanProperty(gameData, Constants.DEFENDING_SUBS_SNEAK_ATTACK, false);
      final Territory seaZone = territory("1 Sea Zone", gameData);

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans(gameData),
          seaZone,
          carrier(gameData).create(1, americans(gameData)),
          submarine(gameData).create(1, germans(gameData)));
    }

    /**
     * Under ww2v2 a destroyer-pinned first striker still fires in the sub phase and trades before
     * dying. Attacker one sub, defender one sub plus a destroyer — the defending sub's sneak and
     * the pinned attacking sub fire together, so the defender keeps only its destroyer; deferring
     * the attacking sub to main would let the sneak kill it before it fires and spare both
     * defenders.
     */
    @Test
    void ww2v2DestroyerPinnedFirstStrikeStillTradesInTheSubPhase() {
      final GameData gameData = TestMapGameData.REVISED.getGameData();
      final Territory seaZone = territory("1 Sea Zone", gameData);
      final Collection<Unit> defending =
          new ArrayList<>(submarine(gameData).create(1, germans(gameData)));
      defending.addAll(destroyer(gameData).create(1, germans(gameData)));

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans(gameData),
          seaZone,
          submarine(gameData).create(1, americans(gameData)),
          defending);
    }

    /**
     * The multi-HP damage chain composed with first strikers on both sides: a 2-hit battleship and
     * a first-strike sub attack two subs that also first strike (REVISED, WW2V2). The sub first
     * strikes fire off the round-start snapshot and the battleship's {@code onHit} migration is
     * applied as it takes hits, and the survivor counts must match the engine. It does not pin
     * concentration-to-sink: the battleship is paired with a sub, so the second incoming hit lands
     * on the sub by casualty order rather than on the battleship, and the lone-multi-HP allocator
     * path (a single 2-HP unit absorbing two hits from one volley) is not exercised here.
     */
    @Test
    void multiHitBattleshipWithAFirstStrikeSubMatchesTheEngine() {
      final GameData gameData = TestMapGameData.REVISED.getGameData();
      final Territory seaZone = territory("1 Sea Zone", gameData);

      final Collection<Unit> attacking = battleship(gameData).create(1, americans(gameData));
      attacking.addAll(submarine(gameData).create(1, americans(gameData)));

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans(gameData),
          seaZone,
          attacking,
          submarine(gameData).create(2, germans(gameData)));
    }

    /**
     * The transport cargo cascade under alwaysHits: two subs sink a transport carrying two
     * infantry, so the cargo — a non-combatant in the sea battle — must be gone from the defender
     * exactly as the engine drops it. Were the cargo left unflagged it would fire back and change
     * the survivors, so identical counts pin that the adapter marks it dependent and the allocator
     * sinks it with its transport.
     */
    @Test
    void transportCargoSinksWithItsTransportMatchingTheEngine() {
      final GameData gameData = TestMapGameData.REVISED.getGameData();
      final Territory seaZone = territory("1 Sea Zone", gameData);
      final List<Unit> transportUnit = transport(gameData).create(1, germans(gameData));
      final Collection<Unit> cargo = infantry(gameData).create(2, germans(gameData));
      cargo.forEach(unit -> unit.setTransportedBy(transportUnit.get(0)));
      final Collection<Unit> defending = new ArrayList<>(transportUnit);
      defending.addAll(cargo);

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans(gameData),
          seaZone,
          submarine(gameData).create(2, americans(gameData)),
          defending);
    }

    /**
     * The transport-casualty restriction as a targeting gate: with {@code Transport Casualties
     * Restricted} on, the engine bars the lone transport from being a casualty while its destroyer
     * escort is still alive, so the escort must die before the transport can ever be reached
     * (mirrors {@code CasualtySelector} line 77). A single attacking sub scores exactly one hit, so
     * the ordering is decisive: restricted the destroyer dies and the transport lives ({@code
     * {transport=1}}), unrestricted the cheaper transport dies instead ({@code {destroyer=1}}). Red
     * until the restriction is wired into casualty eligibility; the destroyer negates first strike,
     * so the exchange is simultaneous and the lone sub still trades away.
     */
    @Test
    void restrictedTransportIsNotACasualtyWhileItsEscortLives() {
      final GameData gameData = TestMapGameData.REVISED.getGameData();
      setBooleanProperty(gameData, Constants.TRANSPORT_CASUALTIES_RESTRICTED, true);
      final Territory seaZone = territory("1 Sea Zone", gameData);

      final Collection<Unit> defenders =
          new ArrayList<>(transport(gameData).create(1, germans(gameData)));
      defenders.addAll(destroyer(gameData).create(1, germans(gameData)));

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans(gameData),
          seaZone,
          submarine(gameData).create(1, americans(gameData)),
          defenders);
    }

    /**
     * The off-case contrast to {@link #restrictedTransportIsNotACasualtyWhileItsEscortLives} — the
     * same one-sub fixture with the restriction flipped off. The single hit now falls to the
     * cheaper transport under ordinary cost order, so the destroyer survives ({@code
     * {destroyer=1}}), the mirror of A1's flag-on {@code {transport=1}}. Because the ordering is
     * decisive it is a true guard: an over-restriction that wrongly protected the transport when
     * the flag is off would leave {@code {transport=1}} and diverge from the engine here.
     */
    @Test
    void unrestrictedTransportIsAnOrdinaryCasualtyAlongsideItsEscort() {
      final GameData gameData = TestMapGameData.REVISED.getGameData();
      setBooleanProperty(gameData, Constants.TRANSPORT_CASUALTIES_RESTRICTED, false);
      final Territory seaZone = territory("1 Sea Zone", gameData);

      final Collection<Unit> defenders =
          new ArrayList<>(transport(gameData).create(1, germans(gameData)));
      defenders.addAll(destroyer(gameData).create(1, germans(gameData)));

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans(gameData),
          seaZone,
          submarine(gameData).create(1, americans(gameData)),
          defenders);
    }

    /**
     * End-of-round force removal of unescorted transports: with the restriction on, once the escort
     * is dead the engine sweeps the now-defenseless transports off the board at round end even
     * though no hit was scored on them ({@code RemoveUnprotectedUnits} / {@code
     * RetreatChecks#onlyDefenselessTransportsLeft}). The sim has no such end-of-round step and no
     * consumer of the flag, so it keeps trading against the escort under ordinary casualty order
     * and diverges on who is left standing. Red until the removal step exists.
     */
    @Test
    void unescortedTransportsAreSweptAtRoundEndUnderTheRestriction() {
      final GameData gameData = TestMapGameData.REVISED.getGameData();
      setBooleanProperty(gameData, Constants.TRANSPORT_CASUALTIES_RESTRICTED, true);
      final Territory seaZone = territory("1 Sea Zone", gameData);

      final Collection<Unit> defenders =
          new ArrayList<>(transport(gameData).create(2, germans(gameData)));
      defenders.addAll(destroyer(gameData).create(1, germans(gameData)));

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans(gameData),
          seaZone,
          submarine(gameData).create(2, americans(gameData)),
          defenders);
    }

    /**
     * The restriction composed with the eligibility-overflow cargo cascade: two subs put two hits
     * on a destroyer plus two transports, all cargo loaded on the first transport. The escort
     * saturates the first hit; the second overflows onto a transport, and when that transport dies
     * its {@code IS_DEPENDENT} cargo must cascade off with it while the surviving transport is left
     * — restricted {@code {transport=1}} versus the unrestricted counterfactual that kills the two
     * cheaper transports and spares the destroyer ({@code {destroyer=1}}). Pins that overflow onto
     * a transport still cascades its cargo and that cargo never itself soaks the restriction; red
     * until the restriction is wired, green with it.
     */
    @Test
    void restrictedTransportStillCascadesItsCargoOnceItsEscortDies() {
      final GameData gameData = TestMapGameData.REVISED.getGameData();
      setBooleanProperty(gameData, Constants.TRANSPORT_CASUALTIES_RESTRICTED, true);
      final Territory seaZone = territory("1 Sea Zone", gameData);

      final List<Unit> transportUnit = transport(gameData).create(2, germans(gameData));
      final Collection<Unit> cargo = infantry(gameData).create(2, germans(gameData));
      // Green is fixture-dependent: all cargo rides transportUnit[0], the transport the engine's
      // limitTransportsToSelect().limit(1) picks first, so its cargo cascades on both paths.
      // Loading transportUnit[1] instead would diverge — the adapter pools cargo per side while the
      // engine links it per unit (the §E.1 v1 gap), so the pooled cascade would sink the wrong
      // transport's cargo.
      cargo.forEach(unit -> unit.setTransportedBy(transportUnit.get(0)));
      final Collection<Unit> defenders = new ArrayList<>(transportUnit);
      defenders.addAll(cargo);
      defenders.addAll(destroyer(gameData).create(1, germans(gameData)));

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans(gameData),
          seaZone,
          submarine(gameData).create(2, americans(gameData)),
          defenders);
    }

    /**
     * A restricted transport outlives its escorts by a round against the engine: four destroyers
     * face two 2-HP battleships escorting a transport. Under {@code alwaysHits} the attacker's four
     * round-one hits sink both battleships, but the engine does not sweep the now-unescorted
     * transport that round — {@code RemoveUnprotectedUnits#checkUndefendedTransports} counts the
     * escorts still waiting to die, so the transport survives to fire (defence 1) a second round,
     * trading its last shot with the final destroyer. Both sides are annihilated; the attacker does
     * not stand. Pins that the sweep is deferred a round rather than firing the round the escorts
     * die — without the deferral the sim sweeps the transport early and a destroyer survives.
     */
    @Test
    void restrictedTransportOutlivesItsEscortsByARoundThenTradesWithTheLastAttacker() {
      final GameData gameData = TestMapGameData.REVISED.getGameData();
      setBooleanProperty(gameData, Constants.TRANSPORT_CASUALTIES_RESTRICTED, true);
      final Territory seaZone = territory("1 Sea Zone", gameData);

      final Collection<Unit> defenders =
          new ArrayList<>(battleship(gameData).create(2, germans(gameData)));
      defenders.addAll(transport(gameData).create(1, germans(gameData)));

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans(gameData),
          seaZone,
          destroyer(gameData).create(4, americans(gameData)),
          defenders);
    }

    /**
     * Concentrated fire sinks a lone multi-HP unit exactly like the engine. Three fighters land two
     * guaranteed hits on a single defending battleship under {@code alwaysHits}; the second hit
     * follows the battleship onto its damaged {@code onHit()} successor rather than dropping, so
     * the sim sinks it as the engine does. Pins the onHit-closure in {@code
     * ReferenceCasualtyAllocator} that keeps a damaged successor a legal casualty though it is
     * absent from the undamaged-only eligibility filter.
     */
    @Test
    void loneMultiHitBattleshipSinksUnderConcentratedFire() {
      final GameData gameData = TestMapGameData.REVISED.getGameData();
      final Territory seaZone = territory("1 Sea Zone", gameData);

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans(gameData),
          seaZone,
          fighter(gameData).create(3, americans(gameData)),
          battleship(gameData).create(1, germans(gameData)));
    }

    /**
     * The AA stat-source gap (scope §2a bug 1) where it bites hardest: a defending aaGun with 0
     * normal defense but a real {@code getAttackAa} of 1. Under {@code alwaysHits} the engine's AA
     * fire kills the lone attacking fighter before it reaches the gun and its escorting infantry,
     * so both defenders survive; the sim bakes the gun's 0 normal defense as its firepower, so its
     * AA fire hits on {@code 0 < 0}, ie never — the fighter survives AA, trades in main combat, and
     * a defender dies. The fixture discriminates only because the gun's normal defense (0) and its
     * AA value (1) disagree; a same-stats bake would pass even under the bug.
     */
    @Test
    void aaGunWithZeroNormalAttackStillDamagesAirAttackers() {
      final GameData gameData = TestMapGameData.REVISED.getGameData();
      final Territory germany = territory("Germany", gameData);
      final Collection<Unit> defenders =
          new ArrayList<>(aaGun(gameData).create(1, germans(gameData)));
      defenders.addAll(infantry(gameData).create(1, germans(gameData)));

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          russians(gameData),
          germans(gameData),
          germany,
          fighter(gameData).create(1, russians(gameData)),
          defenders);
    }

    /**
     * The infinite-gun under-count (scope §2a bug 2), the face this oracle does see. REVISED's
     * aaGun has an infinite {@code maxAaAttacks}, so the engine ({@code AaPowerStrengthAndRolls})
     * fires one die per live air target — two dice against two fighters — killing both in AA under
     * {@code alwaysHits}; no attacker reaches main combat, so both defenders survive. Before the
     * per-round dice cap the sim baked a single static AA die regardless of air count, so it killed
     * one fighter and spared the other into main combat where it could kill the infantry — a
     * composition divergence the exact-equality oracle catches. The infantry forces a real battle
     * so the gun actually fires (a gun-only defender trips the engine's
     * no-battle-against-infrastructure rule). Complements {@link
     * #stackedAaGunsOverCountDiceButSurvivorsStillMatchUnderAlwaysHits}, whose over-count face
     * stays hidden from this oracle.
     */
    @Test
    void infiniteAaGunFiresOncePerAirTargetSoBothFightersDieInAa() {
      final GameData gameData = TestMapGameData.REVISED.getGameData();
      final Territory germany = territory("Germany", gameData);
      final Collection<Unit> defenders =
          new ArrayList<>(aaGun(gameData).create(1, germans(gameData)));
      defenders.addAll(infantry(gameData).create(1, germans(gameData)));
      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          russians(gameData),
          germans(gameData),
          germany,
          fighter(gameData).create(2, russians(gameData)),
          defenders);
    }

    /**
     * The stacked-AA over-count (scope §2a bug 2), and why it stays invisible to this oracle. Each
     * AA gun bakes its real firepower, and the per-round cap now clamps total AA dice at the live
     * air-target count — here one — so three defending guns roll one die, matching the engine
     * ({@code AaPowerStrengthAndRolls}) rather than three. The cap change is nonetheless invisible
     * to this oracle: under {@code alwaysHits} the pre-cap three dice and the engine's one both
     * land at least one hit on the lone fighter, and neither can kill more air than exists, so
     * survivors matched exactly before and after. The infantry is load-bearing — it forces a real
     * battle so AA actually fires; a gun-only defender would trip the engine's separate
     * no-battle-against-infrastructure rule instead. The over-count only moves the seeded win%, so
     * this pins that the cap does not regress the exact-equality survivors; its distributional
     * effect is a fuzz-pass concern.
     */
    @Test
    void stackedAaGunsOverCountDiceButSurvivorsStillMatchUnderAlwaysHits() {
      final GameData gameData = TestMapGameData.REVISED.getGameData();
      final Territory germany = territory("Germany", gameData);
      final Collection<Unit> defenders =
          new ArrayList<>(aaGun(gameData).create(3, germans(gameData)));
      defenders.addAll(infantry(gameData).create(1, germans(gameData)));
      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          russians(gameData),
          germans(gameData),
          germany,
          fighter(gameData).create(1, russians(gameData)),
          defenders);
    }

    /**
     * An infrastructure-only defender is no battle at all. A lone AA gun is infrastructure ({@code
     * isAA} sets {@code isInfrastructure}), so the engine ({@code MustFightBattle.fight}) ends the
     * battle for the attacker before any AA step: the gun never fires and, headless, is captured
     * rather than shot, so it stays a defender survivor. Without the same short-circuit the sim
     * fired the infinite AA gun once per air target and killed both fighters. The guard makes both
     * fighters pass through unharmed and the gun survive. The sibling AA tests add a defending
     * infantry precisely to avoid this rule so the gun actually fires.
     */
    @Test
    void infrastructureOnlyDefenderIsNoBattleSoAirAttackersPassUnharmed() {
      final GameData gameData = TestMapGameData.REVISED.getGameData();
      final Territory germany = territory("Germany", gameData);
      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          russians(gameData),
          germans(gameData),
          germany,
          fighter(gameData).create(2, russians(gameData)),
          aaGun(gameData).create(1, germans(gameData)));
    }

    /**
     * The no-battle short-circuit holds for a mixed air-and-land attack, exercising the engine's
     * other survivor branch. With a non-air attacker present, {@code getRemainingDefendingUnits}
     * keeps the AA gun a survivor without re-adding territory units, and every attacker passes
     * through — the land unit captures the gun at battle end rather than shooting it (headless, so
     * the gun still shows as a survivor). Before the guard the sim killed the fighter in AA and let
     * the infantry sink the gun in main combat.
     */
    @Test
    void infrastructureOnlyDefenderIsNoBattleForMixedAirAndLandAttackers() {
      final GameData gameData = TestMapGameData.REVISED.getGameData();
      final Territory germany = territory("Germany", gameData);
      final Collection<Unit> attackers =
          new ArrayList<>(fighter(gameData).create(1, russians(gameData)));
      attackers.addAll(infantry(gameData).create(1, russians(gameData)));
      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          russians(gameData),
          germans(gameData),
          germany,
          attackers,
          aaGun(gameData).create(1, germans(gameData)));
    }

    /**
     * A regression pin on the oracle's real pre-battle-submerge behavior — NOT evidence the engine
     * retreats here. With {@code subRetreatBeforeBattle} on and no defending destroyer the engine
     * does reach a pre-battle submerge check, but its headless AI ({@code
     * DummyPlayer#retreatQuery}) approves a submerge only when every enemy is a non-destroyer
     * plane; a surface carrier is not, so it declines. The sub stays, fires its first strike, and
     * sinks the 1-HP carrier — exactly what the sim does, since the sim has no pre-battle
     * checkpoint either. The property moves only <em>when</em> the doomed submerge is evaluated,
     * not whether it succeeds, so both paths agree. A general BEFORE_BATTLE retreat is deliberately
     * not modeled: it would be more permissive than the oracle, which has no all-arms pre-battle
     * evasion.
     */
    @Test
    void subDeclinesPreBattleSubmergeAgainstSurfaceDefender() {
      final GameData gameData = TestMapGameData.REVISED.getGameData();
      setBooleanProperty(gameData, Constants.SUB_RETREAT_BEFORE_BATTLE, true);
      final Territory seaZone = territory("1 Sea Zone", gameData);

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans(gameData),
          seaZone,
          submarine(gameData).create(1, americans(gameData)),
          carrier(gameData).create(1, germans(gameData)));
    }

    /**
     * The destroyer block on pre-battle sub evasion: {@code subRetreatBeforeBattle} is on, but a
     * defending destroyer trips {@code isDestroyerPresent} before any submerge query runs, so the
     * engine cannot evade the attacking sub before battle — a static structural rule both paths
     * honor, so they fight and agree. The destroyer also negates the sub's first strike, so under
     * {@code alwaysHits} the two trade simultaneously and neither survives.
     */
    @Test
    void defendingDestroyerBlocksPreBattleSubEvasion() {
      final GameData gameData = TestMapGameData.REVISED.getGameData();
      setBooleanProperty(gameData, Constants.SUB_RETREAT_BEFORE_BATTLE, true);
      final Territory seaZone = territory("1 Sea Zone", gameData);

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans(gameData),
          seaZone,
          submarine(gameData).create(1, americans(gameData)),
          destroyer(gameData).create(1, germans(gameData)));
    }

    /**
     * The invincible-sub bug: on WW2V3 ({@code Air Attack Sub Restricted} on, so the sub bakes
     * {@code CANNOT_BE_TARGETED_BY_ALL}), a fighter escorting a battleship against a lone protected
     * sub with no destroyer must NOT rob the battleship of its target. The engine resolves
     * eligibility per firing unit type, so the battleship sinks the sub even though the fighter
     * cannot touch it; group-wide resolution made the sub untargetable by both and thus immortal.
     * Run to resolution — the sub sneak-fires round 1, and the battleship only finishes it in main
     * combat, so the divergence shows across rounds, not in one.
     */
    @Test
    void mixedAirAndSurfaceAttackLetsTheSurfaceUnitSinkTheProtectedSub() {
      final GameData gameData = TestMapGameData.WW2V3_1942.getGameData();
      final Territory seaZone = territory("1 Sea Zone", gameData);

      final Collection<Unit> attackers = fighter(gameData).create(1, americans(gameData));
      attackers.addAll(battleship(gameData).create(1, americans(gameData)));

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans(gameData),
          seaZone,
          attackers,
          submarine(gameData).create(1, germans(gameData)));
    }

    /**
     * The immunity itself survives the per-firer split: a pure-air attack on the protected sub with
     * no destroyer still cannot hit it, so the sub lives on both paths. Guards against the split
     * accidentally handing air a target it should never have.
     */
    @Test
    void pureAirStillCannotHitAProtectedSubWithoutADestroyer() {
      final GameData gameData = TestMapGameData.WW2V3_1942.getGameData();
      final Territory seaZone = territory("1 Sea Zone", gameData);

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans(gameData),
          seaZone,
          fighter(gameData).create(2, americans(gameData)),
          submarine(gameData).create(1, germans(gameData)));
    }

    /**
     * A destroyer on the firing side strips the immunity side-wide, so the fighter beside it may
     * hit the protected sub — matching the engine's once-per-step {@code destroyerPresent}. Both
     * paths sink the sub.
     */
    @Test
    void anAttackingDestroyerLetsAirHitTheProtectedSub() {
      final GameData gameData = TestMapGameData.WW2V3_1942.getGameData();
      final Territory seaZone = territory("1 Sea Zone", gameData);

      final Collection<Unit> attackers = fighter(gameData).create(1, americans(gameData));
      attackers.addAll(destroyer(gameData).create(1, americans(gameData)));

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans(gameData),
          seaZone,
          attackers,
          submarine(gameData).create(1, germans(gameData)));
    }
  }

  /**
   * Next-step #1 completion gate — general {@code canNotBeTargetedBy} targeting eligibility. The
   * WW2V3 protected-sub cases above already pass because the adapter bakes a non-empty {@code
   * getCanNotBeTargetedBy} as the single {@code CANNOT_BE_TARGETED_BY_ALL} flag and {@code
   * ReferenceCombatRelations} applies it as blanket air-immunity. TWW is where that flattening
   * bites: its submarines carry a type-specific restriction that the flag cannot represent, so the
   * per-type targeting matrix ({@code TargetFilter}'s deferred "canNotTarget matrices") stays
   * unmodeled, so TWW submarine fights that genuinely need it still diverge. The case below needs
   * none of that — a lone protected sub versus pure air is fully covered by the blanket
   * air-immunity flag — and it matches once the adapter stops baking a combat-AA sub as an anti-air
   * gun, so the sub no longer fires back at the planes. The destroyer relationship is pinned on
   * WW2V3 in both directions: {@link
   * ReshapingMatrix#pureAirStillCannotHitAProtectedSubWithoutADestroyer} holds the no-destroyer
   * case, where air still cannot reach the sub (the same direction as this gate's TWW case), and
   * {@link ReshapingMatrix#anAttackingDestroyerLetsAirHitTheProtectedSub} the destroyer-present
   * case, where an escorting destroyer strips the blanket immunity so air can hit it. Owner and
   * sea-zone choices are incidental: TWW unit types are ownable by any player, and the sea zone
   * contributes only the {@code Sea} territory effect, applied identically to the oracle and the
   * adapter.
   */
  @Nested
  class CannotBeTargetedCompletionGate {

    /**
     * Pure air versus a TWW protected submarine, no destroyer: the engine resolves mutual
     * non-targeting — the air cannot reach the restricted sub, and the sub does not fire on the air
     * because the adapter no longer bakes its combat AA as an anti-air gun — so both stand. The
     * fighter's inability to hit the sub is targeting eligibility, carried by the blanket
     * air-immunity flag; the sub's silence on air is the anti-air-gun gating this change adds.
     */
    @Test
    void airCannotReachATwwProtectedSubAndTheSubCannotFireBack() {
      final GameData gameData = TestMapGameData.TWW.getGameData();
      final Territory seaZone = territory("1 Sea Zone", gameData);

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          player(gameData, "Turkey"),
          player(gameData, "Canada"),
          seaZone,
          units(gameData, "russianFighter", 1, player(gameData, "Turkey")),
          units(gameData, "americanSubmarine", 1, player(gameData, "Canada")));
    }
  }

  /**
   * Units whose anti-air fire is only part of what they do. Every TWW fighter carries combat AA
   * against rockets, and the Global 1940 AA gun is a unit that can be lost, with no defense.
   */
  @Nested
  class AaBesideMainCombat {

    @Test
    void twwFightersFightInMainCombat() {
      final GameData gameData = TestMapGameData.TWW.getGameData();
      final GamePlayer germany = player(gameData, "Germany");
      final GamePlayer britain = player(gameData, "Britain");

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          germany,
          britain,
          territory("Central Britain", gameData),
          units(gameData, "germanFighter", 3, germany),
          units(gameData, "britishInfantry", 2, britain));
    }

    /** The AA of a TWW fighter does not reach other fighters, so both sides fire once and die. */
    @Test
    void twwFightersDoNotFireAaAtFighters() {
      final GameData gameData = TestMapGameData.TWW.getGameData();
      final GamePlayer germany = player(gameData, "Germany");
      final GamePlayer britain = player(gameData, "Britain");

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          germany,
          britain,
          territory("Central Britain", gameData),
          units(gameData, "germanFighter", 2, germany),
          units(gameData, "britishFighter", 2, britain));
    }

    /**
     * The artillery fires first and only at the fighter, whose second hit point the AA gun then
     * takes. Both are {@code damageableAA}, so one hit does not kill the fighter.
     */
    @Test
    void aPlaneDamagedByOneAaGroupIsATargetOfTheNext() {
      final GameData gameData = TestMapGameData.REVISED.getGameData();
      fighter(gameData).getUnitAttachment().setHitPoints(2);
      aaGun(gameData).getUnitAttachment().setDamageableAa(true);
      final var flak = artillery(gameData).getUnitAttachment();
      flak.setIsAaForCombatOnly(true).setAttackAa(1).setMaxAaAttacks(1);
      flak.setTargetsAa(Set.of(fighter(gameData)));
      flak.setTypeAa("A first");
      flak.setDamageableAa(true);
      final Collection<Unit> attacking = fighter(gameData).create(1, russians(gameData));
      attacking.addAll(bomber(gameData).create(1, russians(gameData)));
      final Collection<Unit> defending = infantry(gameData).create(1, germans(gameData));
      defending.addAll(artillery(gameData).create(1, germans(gameData)));
      defending.addAll(aaGun(gameData).create(1, germans(gameData)));

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          russians(gameData),
          germans(gameData),
          territory("Germany", gameData),
          attacking,
          defending);
    }

    /** One hit on two infantry and a gun: the gun adds nothing to main combat, so it goes first. */
    @Test
    void anAaGunWithoutDefenseIsLostBeforeInfantry() {
      final GameData gameData = TestMapGameData.GLOBAL1940.getGameData();
      final Collection<Unit> defending = infantry(gameData).create(2, germans(gameData));
      defending.addAll(aaGun(gameData).create(1, germans(gameData)));

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          russians(gameData),
          germans(gameData),
          territory("Germany", gameData),
          infantry(gameData).create(1, russians(gameData)),
          defending);
    }
  }

  /**
   * Submarine first strike and evade on TWW, whose units bundle first strike, {@code canEvade}, and
   * {@code canNotBeTargetedBy} on the same hull (REVISED/WW2V3 sub fights already match, see {@code
   * ReshapingMatrix}). These engagements match once the adapter stops baking a TWW combat-AA
   * submarine — a Substrike hull whose "AA" strikes enemy destroyers, not air — as an anti-air gun,
   * so the sub fires its real attack through the ordinary first-strike and main phases. TWW is not
   * ww2v2, so none of these need the ww2v2 pinned-sub timing pinned by {@link
   * ReshapingMatrix#ww2v2DestroyerPinnedFirstStrikeStillTradesInTheSubPhase}. The enabled cases pin
   * first strike and its destroyer-negation; {@code canEvade} is part of the feature cluster this
   * gate tracks but is not yet exercised by an asserted submerge or retreat outcome. Owners and sea
   * zones are incidental: TWW unit types are ownable by any player, and each sea zone contributes
   * only the {@code Sea} territory effect, applied identically to the oracle and the adapter.
   */
  @Nested
  class FirstStrikeAndSubmarineEvadeCompletionGate {

    /**
     * Offensive first strike with no enemy destroyer: an attacking TWW submarine sneak-fires and
     * sinks the lone defending carrier before it can answer, surviving untouched. The carrier dies
     * in the sub phase and never fires back, so only the sub remains.
     */
    @Test
    void attackingSubSneaksAndSinksACarrierBeforeItAnswers() {
      final GameData gameData = TestMapGameData.TWW.getGameData();
      final Territory seaZone = territory("116 Sea Zone", gameData);

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          player(gameData, "VichyFrance"),
          player(gameData, "Manchuria"),
          seaZone,
          units(gameData, "russianAdvancedSubmarine", 1, player(gameData, "VichyFrance")),
          units(gameData, "italianCarrier", 1, player(gameData, "Manchuria")));
    }

    /**
     * Defensive first strike with no attacking destroyer: a defending TWW submarine sneak-fires and
     * sinks the attacking cruiser before it answers, surviving untouched. The cruiser dies in the
     * sub phase and never fires back, so only the sub remains.
     */
    @Test
    void defendingSubSneaksAndSinksACruiserBeforeItAnswers() {
      final GameData gameData = TestMapGameData.TWW.getGameData();
      final Territory seaZone = territory("152 Sea Zone", gameData);

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          player(gameData, "Italy"),
          player(gameData, "Spain"),
          seaZone,
          units(gameData, "japaneseCruiser", 1, player(gameData, "Italy")),
          units(gameData, "spanishSubmarine", 1, player(gameData, "Spain")));
    }

    /**
     * A defending destroyer negates the attacking submarine's first strike, so the negated sub
     * drops into general combat and trades simultaneously with the destroyer under {@code
     * alwaysHits} — both sink. TWW is not ww2v2, so this is the ordinary negated-first-striker-
     * fires-in-main path, not the ww2v2 waiting-to-die case.
     */
    @Test
    void destroyerNegatedAttackingSubStillTradesWithTheDestroyer() {
      final GameData gameData = TestMapGameData.TWW.getGameData();
      final Territory seaZone = territory("60 Sea Zone", gameData);

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          player(gameData, "Turkey"),
          player(gameData, "VichyFrance"),
          seaZone,
          units(gameData, "japaneseSubmarine", 1, player(gameData, "Turkey")),
          units(gameData, "russianHeavyDestroyer", 1, player(gameData, "VichyFrance")));
    }
  }

  /**
   * Units that change into another unit when killed, eg: the "Fate" of 11 Rings of Power, which
   * turns into "Wild-Things". The rules are put on REVISED units, as no bundled map has any.
   */
  @Nested
  class ChangesWhenKilled {
    private final GameData gameData = TestMapGameData.REVISED.getGameData();
    private final GamePlayer russians = russians(gameData);
    private final GamePlayer germans = germans(gameData);
    private final Territory germany = territory("Germany", gameData);
    private final Territory seaZone = territory("1 Sea Zone", gameData);

    @Test
    void theNewUnitFightsFromTheNextRoundOn() throws Exception {
      changesWhenKilled(infantry(gameData), armour(gameData), false);

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          russians,
          germans,
          germany,
          fighter(gameData).create(5, russians),
          infantry(gameData).create(2, germans));
    }

    @Test
    void anAttackerChangesToo() throws Exception {
      changesWhenKilled(infantry(gameData), armour(gameData), false);

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          russians,
          germans,
          germany,
          infantry(gameData).create(2, russians),
          artillery(gameData).create(5, germans));
    }

    /** The battleship the sunk carrier turns into fires back in the round of the first strike. */
    @Test
    void theNewUnitFightsInMainCombatAfterAFirstStrike() throws Exception {
      changesWhenKilled(carrier(gameData), battleship(gameData), false);
      final Collection<Unit> attacking = submarine(gameData).create(1, americans(gameData));
      attacking.addAll(transport(gameData).create(4, americans(gameData)));

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans,
          seaZone,
          attacking,
          carrier(gameData).create(1, germans));
    }

    /**
     * The destroyer the sunk carrier turns into does not make the submarines fire once more in main
     * combat, where they would fire beside a destroyer without WW2V2 rules.
     */
    @Test
    void firstStrikersFireOnceThoughACasualtyTurnsIntoADestroyer() throws Exception {
      setBooleanProperty(gameData, Constants.WW2V2, false);
      changesWhenKilled(carrier(gameData), destroyer(gameData), false);

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans,
          seaZone,
          submarine(gameData).create(2, americans(gameData)),
          carrier(gameData).create(1, germans));
    }

    @Test
    void theNewUnitFightsInMainCombatAfterAaFire() throws Exception {
      changesWhenKilled(fighter(gameData), armour(gameData), false);
      final Collection<Unit> defending = infantry(gameData).create(3, germans);
      defending.addAll(aaGun(gameData).create(1, germans));

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData, russians, germans, germany, fighter(gameData).create(2, russians), defending);
    }

    /** The one destroyer left in round 2 sinks the battleship only if it took over the damage. */
    @Test
    void theNewUnitIsOnItsLastHitPointWhenAttributesAreTranslated() throws Exception {
      changesWhenKilled(transport(gameData), battleship(gameData), true);

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans,
          seaZone,
          destroyer(gameData).create(2, americans(gameData)),
          transport(gameData).create(1, germans));
    }

    @Test
    void theNewUnitIsUndamagedWhenAttributesAreNotTranslated() throws Exception {
      changesWhenKilled(transport(gameData), battleship(gameData), false);

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans,
          seaZone,
          destroyer(gameData).create(2, americans(gameData)),
          transport(gameData).create(1, germans));
    }

    /** A unit with several hit points changes only once the last one is gone. */
    @Test
    void aMultiHitUnitChangesOnItsLastHit() throws Exception {
      changesWhenKilled(battleship(gameData), destroyer(gameData), false);

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans,
          seaZone,
          destroyer(gameData).create(3, americans(gameData)),
          battleship(gameData).create(1, germans));
    }

    @Test
    void aRuinIsLeftToTheDefenderThatHolds() throws Exception {
      changesWhenKilled(infantry(gameData), factory(), false);

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          russians,
          germans,
          germany,
          armour(gameData).create(2, russians),
          infantry(gameData).create(3, germans));
    }

    /** The two ruins of the first round are captured, but the engine still counts the last one. */
    @Test
    void ruinsAreCapturedByTheAttackerUnlessTheyAreNew() throws Exception {
      infantry(gameData).getUnitAttachment().setDefense(0);
      changesWhenKilled(infantry(gameData), factory(), false);

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          russians,
          germans,
          germany,
          armour(gameData).create(2, russians),
          infantry(gameData).create(3, germans));
    }

    @Test
    void unitsThatChangeIntoEachOtherEndTheBattleAtTheRoundLimit() throws Exception {
      gameData.getProperties().set(Constants.LAND_BATTLE_ROUNDS, 4);
      changesWhenKilled(infantry(gameData), armour(gameData), false);
      changesWhenKilled(armour(gameData), infantry(gameData), false);

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          russians,
          germans,
          germany,
          fighter(gameData).create(9, russians),
          infantry(gameData).create(2, germans));
    }

    private UnitType factory() {
      return gameData.getUnitTypeList().getUnitTypeOrThrow(Constants.UNIT_TYPE_FACTORY);
    }

    private static void changesWhenKilled(
        final UnitType type, final UnitType newType, final boolean translateAttributes)
        throws Exception {
      final var attachment = type.getUnitAttachment();
      attachment
          .getPropertyOrThrow("whenHitPointsDamagedChangesInto")
          .setValue(Map.of(attachment.getHitPoints(), Tuple.of(translateAttributes, newType)));
    }
  }

  private static GamePlayer player(final GameData gameData, final String name) {
    return gameData.getPlayerList().getPlayerId(name);
  }

  private static Collection<Unit> units(
      final GameData gameData, final String type, final int count, final GamePlayer owner) {
    return gameData.getUnitTypeList().getUnitTypeOrThrow(type).create(count, owner);
  }

  // An editable rule flag is read from the editable-property store before the map that set(String,
  // Object) writes, so it must be flipped in place; a non-editable flag lives only in that map, so
  // it falls through to set(). This override handles either kind.
  private static void setBooleanProperty(
      final GameData gameData, final String propertyName, final boolean value) {
    for (final IEditableProperty<?> property : gameData.getProperties().getEditableProperties()) {
      if (property.getName().equals(propertyName)) {
        ((BooleanProperty) property).setValue(value);
        return;
      }
    }
    gameData.getProperties().set(propertyName, value);
  }

  /**
   * Synthesizes an enemy strength support: {@code giver} (owned by {@code giverOwner}) cuts {@code
   * target}'s combat strength by {@code bonus} whenever the giver attacks. Attached to the loaded
   * data before the support list is cached, so both the engine and the adapter read it — the only
   * way to exercise normal-combat enemy support, since no bundled test map declares one.
   */
  private static void injectEnemyStrengthDebuff(
      final GameData gameData,
      final UnitType giver,
      final UnitType target,
      final GamePlayer giverOwner,
      final int bonus)
      throws GameParseException {
    final UnitSupportAttachment rule =
        new UnitSupportAttachment(
            Constants.SUPPORT_ATTACHMENT_PREFIX + "EnemyDebuffTest", giver, gameData);
    rule.setDice("strength");
    rule.setFaction("enemy");
    rule.setSide("offence");
    rule.setBonus(bonus);
    rule.setBonusType("enemyDebuff");
    rule.setNumber(3);
    rule.setUnitType(Set.of(target));
    rule.setPlayers(List.of(giverOwner));
    giver.addAttachment(rule.getName(), rule);
  }

  /**
   * Synthesizes an allied support that is both strength and roll: {@code giver} (owned by {@code
   * giverOwner}) lends {@code target} {@code bonus} attack and {@code bonus} rolls whenever it
   * attacks. {@code dice="roll:strength"} is the one shape no bundled test map declares, so it is
   * attached before the support list is cached, the way REVISED's old-artillery support is
   * synthesized.
   */
  private static void injectDualStrengthAndRollSupport(
      final GameData gameData,
      final UnitType giver,
      final UnitType target,
      final GamePlayer giverOwner,
      final int bonus)
      throws GameParseException {
    final UnitSupportAttachment rule =
        new UnitSupportAttachment(
            Constants.SUPPORT_ATTACHMENT_PREFIX + "DualSupportTest", giver, gameData);
    rule.setDice("roll:strength");
    rule.setFaction("allied");
    rule.setSide("offence");
    rule.setBonus(bonus);
    rule.setBonusType("dualSupport");
    rule.setNumber(10);
    rule.setUnitType(Set.of(target));
    rule.setPlayers(List.of(giverOwner));
    giver.addAttachment(rule.getName(), rule);
  }

  /**
   * Synthesizes a strong allied offense strength support: {@code giver} lends {@code target} {@code
   * bonus} attack when attacking. Used to lift a supported unit's power above a normally-stronger
   * type so support-adjusted casualty ordering (§5.7) becomes observable.
   */
  private static void injectStrongOffenseSupport(
      final GameData gameData,
      final UnitType giver,
      final UnitType target,
      final GamePlayer giverOwner,
      final int bonus)
      throws GameParseException {
    final UnitSupportAttachment rule =
        new UnitSupportAttachment(
            Constants.SUPPORT_ATTACHMENT_PREFIX + "OolSupportTest", giver, gameData);
    rule.setDice("strength");
    rule.setFaction("allied");
    rule.setSide("offence");
    rule.setBonus(bonus);
    rule.setBonusType("oolSupport");
    rule.setNumber(10);
    rule.setUnitType(Set.of(target));
    rule.setPlayers(List.of(giverOwner));
    giver.addAttachment(rule.getName(), rule);
  }

  /**
   * Turns {@code unitType} into a combat-AA unit that reaches no air: {@code isAaForCombatOnly}
   * with its {@code targetsAa} set to a single non-air {@code nonAirTarget} and a zero {@code
   * offensiveAttackAa}, so the engine fires no AA strike and the unit fights only through the main
   * phase. It is given {@code attack}/{@code attackRolls} and chooseBestRoll on, so its multi-roll
   * main-combat power is the best-of-dice value. Mutated on the loaded data before the battle runs,
   * the way the support helpers synthesize rules no bundled map declares.
   */
  private static void injectCombatAaWithNoAirTargetAndBestRoll(
      final UnitType unitType,
      final UnitType nonAirTarget,
      final int attack,
      final int attackRolls) {
    final var ua = unitType.getUnitAttachment();
    ua.setAttack(attack);
    ua.setAttackRolls(attackRolls);
    ua.setChooseBestRoll(true);
    ua.setIsAaForCombatOnly(true);
    ua.setOffensiveAttackAa(0);
    ua.setTargetsAa(Set.of(nonAirTarget));
  }
}
