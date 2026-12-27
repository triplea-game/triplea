package games.strategy.triplea.delegate.battle.casualty;

import static games.strategy.triplea.Constants.UNIT_ATTACHMENT_NAME;
import static games.strategy.triplea.delegate.battle.steps.MockGameData.givenGameData;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameSequence;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.triplea.attachments.UnitAttachment;
import games.strategy.triplea.delegate.battle.BattleState;
import games.strategy.triplea.delegate.power.calculator.CombatValueBuilder;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.triplea.java.collections.IntegerMap;

@ExtendWith(MockitoExtension.class)
class CasualtyOrderOfLossesTest {
  final GameData gameData = givenGameData().build();
  @Mock GamePlayer player;
  @Mock UnitAttachment unitAttachment;

  @BeforeEach
  void clearCache() {
    CasualtyOrderOfLosses.clearOolCache();
  }

  @Test
  void oolCacheKeyIsUniqueWhenUnitTypeHashCodesHaveSameSum() {
    final UnitType typePikemen = new UnitType("Pikemen", gameData);
    typePikemen.addAttachment(UNIT_ATTACHMENT_NAME, unitAttachment);
    final UnitType typeFootmen = new UnitType("Footmen", gameData);
    typeFootmen.addAttachment(UNIT_ATTACHMENT_NAME, unitAttachment);
    final UnitType typeVeteranPikemen = new UnitType("Veteran-Pikemen", gameData);
    typeVeteranPikemen.addAttachment(UNIT_ATTACHMENT_NAME, unitAttachment);
    final UnitType typeVeteranFootmen = new UnitType("Veteran-Footmen", gameData);
    typeVeteranFootmen.addAttachment(UNIT_ATTACHMENT_NAME, unitAttachment);

    final CasualtyOrderOfLosses.OolCacheKey key1 =
        CasualtyOrderOfLosses.computeOolCacheKey(
            withFakeParameters(),
            List.of(
                CasualtyOrderOfLosses.AmphibType.of(typePikemen.createTemp(1, player).get(0)),
                CasualtyOrderOfLosses.AmphibType.of(
                    typeVeteranFootmen.createTemp(1, player).get(0))));

    final CasualtyOrderOfLosses.OolCacheKey key2 =
        CasualtyOrderOfLosses.computeOolCacheKey(
            withFakeParameters(),
            List.of(
                CasualtyOrderOfLosses.AmphibType.of(typeFootmen.createTemp(1, player).get(0)),
                CasualtyOrderOfLosses.AmphibType.of(
                    typeVeteranPikemen.createTemp(1, player).get(0))));

    assertThat(key1).isNotEqualTo(key2);
  }

  @Test
  @DisplayName("An order cached for a unit type is not read after its strength changed")
  void oolCacheKeyChangesWithTheStrengthOfAUnitType() {
    final UnitType typePikemen = new UnitType("Pikemen", gameData);
    typePikemen.addAttachment(UNIT_ATTACHMENT_NAME, unitAttachment);
    final Unit pikeman = typePikemen.createTemp(1, player).get(0);
    when(unitAttachment.getAttack(player)).thenReturn(1);
    final CasualtyOrderOfLosses.OolCacheKey keyWithAttack1 =
        CasualtyOrderOfLosses.computeOolCacheKey(
            withFakeParameters(), List.of(CasualtyOrderOfLosses.AmphibType.of(pikeman)));

    // what a battle trigger does in a battle
    when(unitAttachment.getAttack(player)).thenReturn(3);
    final CasualtyOrderOfLosses.OolCacheKey keyWithAttack3 =
        CasualtyOrderOfLosses.computeOolCacheKey(
            withFakeParameters(), List.of(CasualtyOrderOfLosses.AmphibType.of(pikeman)));

    assertThat(keyWithAttack3)
        .as("same player, territory, side and unit type, but another attack value")
        .isNotEqualTo(keyWithAttack1);
  }

  private CasualtyOrderOfLosses.Parameters withFakeParameters() {
    final GamePlayer player = mock(GamePlayer.class);
    when(player.getName()).thenReturn("player");
    final Territory territory = mock(Territory.class);
    when(territory.getName()).thenReturn("territory");
    return CasualtyOrderOfLosses.Parameters.builder()
        .targetsToPickFrom(List.of())
        .player(player)
        .combatValue(
            CombatValueBuilder.mainCombatValue()
                .enemyUnits(List.of())
                .friendlyUnits(List.of())
                .side(BattleState.Side.OFFENSE)
                .gameSequence(mock(GameSequence.class))
                .supportAttachments(List.of())
                .lhtrHeavyBombers(false)
                .gameDiceSides(gameData.getDiceSides())
                .territoryEffects(List.of())
                .build())
        .battlesite(territory)
        .costs(IntegerMap.of(Map.of()))
        .data(gameData)
        .build();
  }
}
