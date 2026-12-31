package games.strategy.triplea.ui;

import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.triplea.attachments.UnitSupportAttachment;
import games.strategy.triplea.delegate.battle.BattleState.Side;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.ui.panels.map.BattleCard.UnitStrength;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class BattleStrengthsTest {
  private final GameData gameData = TestMapGameData.REVISED.getGameData();
  private final List<Unit> attackers = new ArrayList<>();
  private final List<Unit> defenders = units(russians(gameData), "infantry", 2);

  @Test
  void attackersCountWithTheSupportTheyGet() {
    attackers.addAll(units(germans(gameData), "infantry", 2));
    attackers.addAll(units(germans(gameData), "artillery", 1));

    assertThat(power(strengths(Side.OFFENSE, true))).isEqualTo(2 + 1 + 2);
    assertThat(power(strengths(Side.OFFENSE, false))).isEqualTo(1 + 1 + 2);
  }

  @Test
  void defendersCountWithTheirDefense() {
    assertThat(strengths(Side.DEFENSE, true).values())
        .containsOnly(new UnitStrength(2, 1, 2, Map.of(), Map.of()))
        .hasSize(2);
  }

  @Test
  void factoriesTakeNoPart() {
    defenders.addAll(units(russians(gameData), "factory", 1));

    assertThat(strengths(Side.DEFENSE, true)).hasSize(2);
  }

  @Test
  void fortsThatWeakenTheEnemyCountThoughTheyAreInfrastructure() throws Exception {
    final UnitType fort = gameData.getUnitTypeList().getUnitTypeOrThrow("artillery");
    fort.getUnitAttachment().getPropertyOrThrow("isInfrastructure").setValue(true);
    suppress(fort, "infantry");
    attackers.addAll(units(germans(gameData), "infantry", 2));
    attackers.addAll(units(germans(gameData), "armour", 1));
    defenders.addAll(units(russians(gameData), "artillery", 1));

    assertThat(power(strengths(Side.OFFENSE, true))).isEqualTo(0 + 1 + 3);
  }

  private void suppress(final UnitType by, final String suppressed) throws Exception {
    final UnitSupportAttachment rule = UnitSupportAttachment.get(by).iterator().next();
    rule.getPropertyOrThrow("faction").setValue("enemy");
    rule.getPropertyOrThrow("side").setValue("offence:defence");
    rule.getPropertyOrThrow("bonus").setValue(-1);
    rule.getPropertyOrThrow("unitType")
        .setValue(Set.of(gameData.getUnitTypeList().getUnitTypeOrThrow(suppressed)));
  }

  private Map<Unit, UnitStrength> strengths(final Side side, final boolean supported) {
    final BattleStrengths strengths =
        new BattleStrengths(gameData, BattleType.NORMAL, territory("Karelia S.S.R.", gameData));
    return side == Side.OFFENSE
        ? strengths.of(side, attackers, defenders, supported)
        : strengths.of(side, defenders, attackers, supported);
  }

  private static int power(final Map<Unit, UnitStrength> strengths) {
    return strengths.values().stream().mapToInt(UnitStrength::power).sum();
  }

  private List<Unit> units(final GamePlayer owner, final String type, final int count) {
    return new ArrayList<>(
        gameData.getUnitTypeList().getUnitTypeOrThrow(type).create(count, owner));
  }
}
