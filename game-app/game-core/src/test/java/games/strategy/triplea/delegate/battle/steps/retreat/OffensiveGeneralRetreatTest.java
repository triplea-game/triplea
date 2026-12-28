package games.strategy.triplea.delegate.battle.steps.retreat;

import static games.strategy.triplea.Constants.TERRITORYEFFECT_ATTACHMENT_NAME;
import static games.strategy.triplea.Constants.TERRITORY_ATTACHMENT_NAME;
import static games.strategy.triplea.Constants.UNIT_ATTACHMENT_NAME;
import static games.strategy.triplea.delegate.battle.BattleState.Side.OFFENSE;
import static games.strategy.triplea.delegate.battle.FakeBattleState.givenBattleStateBuilder;
import static games.strategy.triplea.delegate.battle.steps.BattleStepsTest.givenAnyUnit;
import static games.strategy.triplea.delegate.battle.steps.BattleStepsTest.givenUnitIsAir;
import static games.strategy.triplea.delegate.battle.steps.BattleStepsTest.givenUnitSeaTransport;
import static games.strategy.triplea.delegate.battle.steps.BattleStepsTest.givenUnitWasAmphibious;
import static games.strategy.triplea.delegate.battle.steps.MockGameData.givenGameData;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.TerritoryEffect;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitCollection;
import games.strategy.engine.data.UnitHolderType;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.display.IDisplay;
import games.strategy.engine.history.IDelegateHistoryWriter;
import games.strategy.triplea.attachments.TerritoryAttachment;
import games.strategy.triplea.attachments.TerritoryEffectAttachment;
import games.strategy.triplea.attachments.UnitAttachment;
import games.strategy.triplea.delegate.ExecutionStack;
import games.strategy.triplea.delegate.battle.BattleActions;
import games.strategy.triplea.delegate.battle.BattleState;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.triplea.sound.ISound;

@ExtendWith(MockitoExtension.class)
class OffensiveGeneralRetreatTest extends AbstractClientSettingTestCase {

  @Mock ExecutionStack executionStack;
  @Mock IDelegateBridge delegateBridge;
  @Mock BattleActions battleActions;
  @Mock Territory battleSite;

  // Production land territories always carry a TerritoryAttachment; mock retreat sites
  // need one stubbed so territory-effect lookups during retreat don't throw.
  private static Territory givenLandRetreatSite() {
    final Territory retreatSite = mock(Territory.class);
    final UnitCollection collection = mock(UnitCollection.class);
    when(retreatSite.getUnitCollection()).thenReturn(collection);
    when(collection.getHolder()).thenReturn(retreatSite);
    when(retreatSite.getType()).thenReturn(UnitHolderType.TERRITORY);
    final TerritoryAttachment territoryAttachment = mock(TerritoryAttachment.class);
    when(territoryAttachment.getTerritoryEffect()).thenReturn(List.of());
    when(retreatSite.getAttachment(TERRITORY_ATTACHMENT_NAME)).thenReturn(territoryAttachment);
    return retreatSite;
  }

  // Land retreat site whose territory effect blocks the given unit's type from entering.
  // The site is filtered out before retreat executes, so collection stubs are not exercised.
  private static Territory givenLandRetreatSiteBlockedFor(final Unit unit) {
    final Territory retreatSite = mock(Territory.class);
    final TerritoryEffect effect = mock(TerritoryEffect.class);
    final TerritoryEffectAttachment effectAttachment = mock(TerritoryEffectAttachment.class);
    lenient().doReturn(List.of(unit.getType())).when(effectAttachment).getUnitsNotAllowed();
    lenient()
        .doReturn(effectAttachment)
        .when(effect)
        .getAttachment(TERRITORYEFFECT_ATTACHMENT_NAME);
    final TerritoryAttachment territoryAttachment = mock(TerritoryAttachment.class);
    lenient().when(territoryAttachment.getTerritoryEffect()).thenReturn(List.of(effect));
    lenient()
        .when(retreatSite.getAttachment(TERRITORY_ATTACHMENT_NAME))
        .thenReturn(territoryAttachment);
    return retreatSite;
  }

  @Nested
  class GetNames {

    @Nested
    class AirAmphibiousRetreat {

      @Test
      void noIfAmphibiousEvenWithWW2V2AndHasPlanes() {
        final Unit unit = givenAnyUnit();
        final BattleState battleState =
            givenBattleStateBuilder()
                .amphibious(false)
                .attackingUnits(List.of(unit))
                .gameData(givenGameData().withWW2V2(true).build())
                .build();

        final OffensiveGeneralRetreat offensiveGeneralRetreat =
            new OffensiveGeneralRetreat(battleState, battleActions);
        assertThat(offensiveGeneralRetreat.getAllStepDetails()).isEmpty();
        final UnitAttachment unitAttachment =
            (UnitAttachment) unit.getType().getAttachment(UNIT_ATTACHMENT_NAME);
        // ensure it didn't even try to check if there are planes
        verify(unitAttachment, never()).isAir();
      }

      @Test
      void yesIfWW2V2AndHasPlanes() {
        final Unit unit = givenUnitIsAir();
        final BattleState battleState =
            givenBattleStateBuilder()
                .amphibious(true)
                .attackingUnits(List.of(unit))
                .gameData(givenGameData().withWW2V2(true).build())
                .build();

        final OffensiveGeneralRetreat offensiveGeneralRetreat =
            new OffensiveGeneralRetreat(battleState, battleActions);
        assertThat(offensiveGeneralRetreat.getAllStepDetails()).hasSize(1);
        final UnitAttachment unitAttachment =
            (UnitAttachment) unit.getType().getAttachment(UNIT_ATTACHMENT_NAME);
        verify(unitAttachment).isAir();
      }

      @Test
      void yesIfAttackerAirCanRetreatAndHasPlanes() {
        final BattleState battleState =
            givenBattleStateBuilder()
                .amphibious(true)
                .attackingUnits(List.of(givenUnitIsAir()))
                .gameData(
                    givenGameData()
                        .withWW2V2(false)
                        .withPartialAmphibiousRetreat(false)
                        .withAttackerRetreatPlanes(true)
                        .build())
                .build();

        final OffensiveGeneralRetreat offensiveGeneralRetreat =
            new OffensiveGeneralRetreat(battleState, battleActions);
        assertThat(offensiveGeneralRetreat.getAllStepDetails()).hasSize(1);
      }

      @Test
      void yesIfPartialAmphibiousRetreatAndHasPlanes() {
        final BattleState battleState =
            givenBattleStateBuilder()
                .amphibious(true)
                .attackingUnits(List.of(givenUnitIsAir()))
                .gameData(
                    givenGameData().withWW2V2(false).withPartialAmphibiousRetreat(true).build())
                .build();

        final OffensiveGeneralRetreat offensiveGeneralRetreat =
            new OffensiveGeneralRetreat(battleState, battleActions);
        assertThat(offensiveGeneralRetreat.getAllStepDetails()).hasSize(1);
      }

      @Test
      void noIfWW2V2AndNoPlanes() {
        final BattleState battleState =
            givenBattleStateBuilder()
                .amphibious(true)
                .attackingUnits(List.of(givenAnyUnit()))
                .gameData(givenGameData().withWW2V2(true).build())
                .build();

        final OffensiveGeneralRetreat offensiveGeneralRetreat =
            new OffensiveGeneralRetreat(battleState, battleActions);
        assertThat(offensiveGeneralRetreat.getAllStepDetails()).isEmpty();
      }

      @Test
      void noIfAttackerAirCanRetreatAndNoPlanes() {
        final BattleState battleState =
            givenBattleStateBuilder()
                .amphibious(true)
                .attackingUnits(List.of(givenAnyUnit()))
                .gameData(
                    givenGameData()
                        .withWW2V2(false)
                        .withPartialAmphibiousRetreat(false)
                        .withAttackerRetreatPlanes(true)
                        .build())
                .build();

        final OffensiveGeneralRetreat offensiveGeneralRetreat =
            new OffensiveGeneralRetreat(battleState, battleActions);
        assertThat(offensiveGeneralRetreat.getAllStepDetails()).isEmpty();
      }
    }

    @Nested
    class PartialAmphibiousRetreat {

      @Test
      void yesIfNonAmphibUnits() {
        final Unit amphibiousUnit = givenUnitWasAmphibious();
        final Unit nonAmphibiousUnit = givenAnyUnit();
        final BattleState battleState =
            givenBattleStateBuilder()
                .amphibious(true)
                .attackingUnits(List.of(amphibiousUnit, nonAmphibiousUnit))
                .gameData(givenGameData().withPartialAmphibiousRetreat(true).build())
                .build();

        final OffensiveGeneralRetreat offensiveGeneralRetreat =
            new OffensiveGeneralRetreat(battleState, battleActions);
        assertThat(offensiveGeneralRetreat.getAllStepDetails()).hasSize(1);
      }

      @Test
      void noIfNoNonAmphibUnits() {
        final Unit amphibiousUnit = givenUnitWasAmphibious();
        final BattleState battleState =
            givenBattleStateBuilder()
                .amphibious(true)
                .attackingUnits(List.of(amphibiousUnit))
                .gameData(givenGameData().withPartialAmphibiousRetreat(true).build())
                .build();

        final OffensiveGeneralRetreat offensiveGeneralRetreat =
            new OffensiveGeneralRetreat(battleState, battleActions);
        assertThat(offensiveGeneralRetreat.getAllStepDetails()).isEmpty();
      }

      @Test
      void noIfPartialNotAllowed() {
        final Unit amphibiousUnit = mock(Unit.class);
        final BattleState battleState =
            givenBattleStateBuilder()
                .amphibious(true)
                .attackingUnits(List.of(amphibiousUnit))
                .gameData(givenGameData().withPartialAmphibiousRetreat(false).build())
                .build();

        final OffensiveGeneralRetreat offensiveGeneralRetreat =
            new OffensiveGeneralRetreat(battleState, battleActions);
        assertThat(offensiveGeneralRetreat.getAllStepDetails()).isEmpty();
        // ensure that it doesn't even check for amphibious units
        verify(amphibiousUnit, never()).getWasAmphibious();
      }
    }

    @Test
    void airUnitsAtSeaAlwaysCanRetreat() {
      when(battleSite.isWater()).thenReturn(true);
      final BattleState battleState =
          givenBattleStateBuilder()
              .battleSite(battleSite)
              .attackingUnits(List.of(givenUnitIsAir()))
              .gameData(givenGameData().build())
              .build();

      final OffensiveGeneralRetreat offensiveGeneralRetreat =
          new OffensiveGeneralRetreat(battleState, battleActions);
      assertThat(offensiveGeneralRetreat.getAllStepDetails()).hasSize(1);
    }

    @Nested
    class NonAmphibiousRetreat {

      @Test
      void noIfNoRetreatTerritories() {
        final BattleState battleState =
            givenBattleStateBuilder()
                .attackerRetreatTerritories(List.of())
                .gameData(givenGameData().build())
                .build();

        final OffensiveGeneralRetreat offensiveGeneralRetreat =
            new OffensiveGeneralRetreat(battleState, battleActions);
        assertThat(offensiveGeneralRetreat.getAllStepDetails()).isEmpty();
      }

      @Test
      void yesIfRetreatTerritories() {
        final BattleState battleState =
            givenBattleStateBuilder()
                .attackerRetreatTerritories(List.of(mock(Territory.class)))
                .gameData(givenGameData().build())
                .build();

        final OffensiveGeneralRetreat offensiveGeneralRetreat =
            new OffensiveGeneralRetreat(battleState, battleActions);
        assertThat(offensiveGeneralRetreat.getAllStepDetails()).hasSize(1);
      }

      @Test
      void noIfDefenselessTransportsAndRestrictedCasualties() {
        final BattleState battleState =
            givenBattleStateBuilder()
                .defendingUnits(List.of(givenUnitSeaTransport()))
                .attackerRetreatTerritories(List.of(mock(Territory.class)))
                .gameData(givenGameData().withTransportCasualtiesRestricted(true).build())
                .build();

        final OffensiveGeneralRetreat offensiveGeneralRetreat =
            new OffensiveGeneralRetreat(battleState, battleActions);
        assertThat(offensiveGeneralRetreat.getAllStepDetails()).isEmpty();
      }

      @Test
      void yesIfNoRestrictedCasualtiesAndRetreatTerritories() {
        final BattleState battleState =
            givenBattleStateBuilder()
                .attackingUnits(List.of(mock(Unit.class)))
                .attackerRetreatTerritories(List.of(mock(Territory.class)))
                .gameData(givenGameData().withTransportCasualtiesRestricted(false).build())
                .build();

        final OffensiveGeneralRetreat offensiveGeneralRetreat =
            new OffensiveGeneralRetreat(battleState, battleActions);
        assertThat(offensiveGeneralRetreat.getAllStepDetails()).hasSize(1);
      }
    }
  }

  @Nested
  class Execute {

    @Mock GamePlayer attacker;
    @Mock IDisplay display;
    @Mock ISound sound;
    @Mock IDelegateHistoryWriter historyWriter;
    @Mock UnitCollection battleSiteCollection;

    @Test
    void noIfOver() {
      final BattleState battleState = givenBattleStateBuilder().over(true).build();

      final OffensiveGeneralRetreat offensiveGeneralRetreat =
          new OffensiveGeneralRetreat(battleState, battleActions);
      offensiveGeneralRetreat.execute(executionStack, delegateBridge);
      verify(battleActions, never())
          .queryRetreatTerritory(any(), any(), any(), anyCollection(), anyString());
    }

    @Nested
    class AmphibRetreatPlanesAllowed {

      @BeforeEach
      public void setupMocks() {
        when(delegateBridge.getDisplayChannelBroadcaster()).thenReturn(display);
        when(delegateBridge.getSoundChannelBroadcaster()).thenReturn(sound);
        when(delegateBridge.getHistoryWriter()).thenReturn(historyWriter);
        when(attacker.getName()).thenReturn("attacker");
      }

      @Test
      void yesIfWW2V2AndHasPlanesDuringAmphibAttack() {
        final Unit unit = givenUnitIsAir();
        when(unit.getOwner()).thenReturn(attacker);
        final Collection<Unit> retreatingUnits = List.of(unit);
        final BattleState battleState =
            spy(
                givenBattleStateBuilder()
                    .battleSite(battleSite)
                    .attacker(attacker)
                    .amphibious(true)
                    .attackingUnits(retreatingUnits)
                    .gameData(givenGameData().withWW2V2(true).build())
                    .build());

        when(battleActions.queryRetreatTerritory(
                battleState,
                delegateBridge,
                attacker,
                List.of(battleSite),
                "attacker retreat planes?"))
            .thenReturn(Optional.of(battleSite));

        final OffensiveGeneralRetreat offensiveGeneralRetreat =
            new OffensiveGeneralRetreat(battleState, battleActions);
        offensiveGeneralRetreat.execute(executionStack, delegateBridge);

        verify(battleState).retreatUnits(OFFENSE, retreatingUnits);
      }

      @Test
      void yesIfAttackerAirCanRetreatAndHasPlanesDuringAmphibAttack() {
        final Unit unit = givenUnitIsAir();
        when(unit.getOwner()).thenReturn(attacker);
        final Collection<Unit> retreatingUnits = List.of(unit);
        final BattleState battleState =
            spy(
                givenBattleStateBuilder()
                    .battleSite(battleSite)
                    .attacker(attacker)
                    .amphibious(true)
                    .attackingUnits(retreatingUnits)
                    .gameData(
                        givenGameData()
                            .withWW2V2(false)
                            .withPartialAmphibiousRetreat(false)
                            .withAttackerRetreatPlanes(true)
                            .build())
                    .build());

        when(battleActions.queryRetreatTerritory(
                battleState,
                delegateBridge,
                attacker,
                List.of(battleSite),
                "attacker retreat planes?"))
            .thenReturn(Optional.of(battleSite));

        final OffensiveGeneralRetreat offensiveGeneralRetreat =
            new OffensiveGeneralRetreat(battleState, battleActions);
        offensiveGeneralRetreat.execute(executionStack, delegateBridge);

        verify(battleState).retreatUnits(OFFENSE, retreatingUnits);
      }

      @Test
      void yesIfPartialAmphibiousRetreatAndHasPlanes() {
        final Unit unit = givenUnitIsAir();
        when(unit.getOwner()).thenReturn(attacker);
        final Collection<Unit> retreatingUnits = List.of(unit);
        final BattleState battleState =
            spy(
                givenBattleStateBuilder()
                    .battleSite(battleSite)
                    .attacker(attacker)
                    .amphibious(true)
                    .attackingUnits(retreatingUnits)
                    .gameData(
                        givenGameData().withWW2V2(false).withPartialAmphibiousRetreat(true).build())
                    .build());

        when(battleActions.queryRetreatTerritory(
                battleState,
                delegateBridge,
                attacker,
                List.of(battleSite),
                "attacker retreat planes?"))
            .thenReturn(Optional.of(battleSite));

        final OffensiveGeneralRetreat offensiveGeneralRetreat =
            new OffensiveGeneralRetreat(battleState, battleActions);
        offensiveGeneralRetreat.execute(executionStack, delegateBridge);
        verify(battleState).retreatUnits(OFFENSE, retreatingUnits);
      }
    }

    @Nested
    class AmphibRetreatPartialAllowed {

      @BeforeEach
      public void setupMocks() {
        when(delegateBridge.getDisplayChannelBroadcaster()).thenReturn(display);
        when(delegateBridge.getSoundChannelBroadcaster()).thenReturn(sound);
        when(delegateBridge.getHistoryWriter()).thenReturn(historyWriter);
        when(attacker.getName()).thenReturn("attacker");
        when(battleSite.getUnitCollection()).thenReturn(battleSiteCollection);
        when(battleSiteCollection.getHolder()).thenReturn(battleSite);
        when(battleSite.getType()).thenReturn(UnitHolderType.TERRITORY);
      }

      @Test
      void yesIfNonAmphibUnitsDuringAmphibAttack() {
        final Unit amphibiousUnit = givenUnitWasAmphibious();
        final Unit nonAmphibiousUnit = givenAnyUnit();
        when(nonAmphibiousUnit.getOwner()).thenReturn(attacker);
        final Collection<Unit> retreatingUnits = Set.of(nonAmphibiousUnit);
        final Territory retreatSite = givenLandRetreatSite();
        final BattleState battleState =
            spy(
                givenBattleStateBuilder()
                    .battleSite(battleSite)
                    .attacker(attacker)
                    .amphibious(true)
                    .attackerRetreatTerritories(List.of(retreatSite))
                    .attackingUnits(List.of(amphibiousUnit, nonAmphibiousUnit))
                    .gameData(givenGameData().withPartialAmphibiousRetreat(true).build())
                    .build());

        when(battleActions.queryRetreatTerritory(
                battleState,
                delegateBridge,
                attacker,
                List.of(retreatSite),
                "attacker retreat non-amphibious units?"))
            .thenReturn(Optional.of(retreatSite));

        final OffensiveGeneralRetreat offensiveGeneralRetreat =
            new OffensiveGeneralRetreat(battleState, battleActions);
        offensiveGeneralRetreat.execute(executionStack, delegateBridge);
        verify(battleState).retreatUnits(OFFENSE, retreatingUnits);
      }
    }

    @Nested
    class AmphibRetreatNotAllowed {
      @Test
      void noIfWW2V2AndNoPlanes() {
        final BattleState battleState =
            givenBattleStateBuilder()
                .battleSite(battleSite)
                .attacker(attacker)
                .amphibious(true)
                .attackingUnits(List.of(givenAnyUnit()))
                .gameData(givenGameData().withWW2V2(true).build())
                .build();

        final OffensiveGeneralRetreat offensiveGeneralRetreat =
            new OffensiveGeneralRetreat(battleState, battleActions);
        offensiveGeneralRetreat.execute(executionStack, delegateBridge);
        verify(battleActions, never())
            .queryRetreatTerritory(any(), any(), any(), anyCollection(), anyString());
      }

      @Test
      void noIfAttackerAirCanRetreatAndNoPlanes() {
        final BattleState battleState =
            givenBattleStateBuilder()
                .battleSite(battleSite)
                .attacker(attacker)
                .amphibious(true)
                .attackingUnits(List.of(givenAnyUnit()))
                .gameData(
                    givenGameData()
                        .withWW2V2(false)
                        .withPartialAmphibiousRetreat(false)
                        .withAttackerRetreatPlanes(true)
                        .build())
                .build();

        final OffensiveGeneralRetreat offensiveGeneralRetreat =
            new OffensiveGeneralRetreat(battleState, battleActions);
        offensiveGeneralRetreat.execute(executionStack, delegateBridge);
        verify(battleActions, never())
            .queryRetreatTerritory(any(), any(), any(), anyCollection(), anyString());
      }

      @Test
      void noIfNoNonAmphibUnitsDuringAmphibAttack() {
        final Unit amphibiousUnit = givenUnitWasAmphibious();
        final BattleState battleState =
            givenBattleStateBuilder()
                .battleSite(battleSite)
                .attacker(attacker)
                .amphibious(true)
                .attackingUnits(List.of(amphibiousUnit))
                .gameData(givenGameData().withPartialAmphibiousRetreat(true).build())
                .build();

        final OffensiveGeneralRetreat offensiveGeneralRetreat =
            new OffensiveGeneralRetreat(battleState, battleActions);
        offensiveGeneralRetreat.execute(executionStack, delegateBridge);
        verify(battleActions, never())
            .queryRetreatTerritory(any(), any(), any(), anyCollection(), anyString());
      }

      @Test
      void noIfPartialNotAllowedDuringAmphibAttack() {
        final Unit amphibiousUnit = mock(Unit.class);
        final BattleState battleState =
            givenBattleStateBuilder()
                .battleSite(battleSite)
                .attacker(attacker)
                .amphibious(true)
                .attackingUnits(List.of(amphibiousUnit))
                .gameData(givenGameData().withPartialAmphibiousRetreat(false).build())
                .build();

        final OffensiveGeneralRetreat offensiveGeneralRetreat =
            new OffensiveGeneralRetreat(battleState, battleActions);
        offensiveGeneralRetreat.execute(executionStack, delegateBridge);
        verify(battleActions, never())
            .queryRetreatTerritory(any(), any(), any(), anyCollection(), anyString());
      }
    }

    @Nested
    class NonAmphibRetreatAllowed {

      @BeforeEach
      public void setupMocks() {
        when(delegateBridge.getDisplayChannelBroadcaster()).thenReturn(display);
        when(delegateBridge.getSoundChannelBroadcaster()).thenReturn(sound);
        when(delegateBridge.getHistoryWriter()).thenReturn(historyWriter);
        when(attacker.getName()).thenReturn("attacker");
        when(battleSite.getUnitCollection()).thenReturn(battleSiteCollection);
        when(battleSiteCollection.getHolder()).thenReturn(battleSite);
        when(battleSite.getType()).thenReturn(UnitHolderType.TERRITORY);
      }

      @Test
      void yesIfRetreatTerritories() {
        final Unit unit = givenAnyUnit();
        when(unit.getOwner()).thenReturn(attacker);
        final Collection<Unit> retreatingUnits = Set.of(unit);
        final Territory retreatSite = givenLandRetreatSite();
        final BattleState battleState =
            spy(
                givenBattleStateBuilder()
                    .battleSite(battleSite)
                    .attacker(attacker)
                    .attackingUnits(retreatingUnits)
                    .attackerRetreatTerritories(List.of(retreatSite))
                    .gameData(givenGameData().build())
                    .build());

        when(battleActions.queryRetreatTerritory(
                battleState, delegateBridge, attacker, List.of(retreatSite), "attacker retreat?"))
            .thenReturn(Optional.of(retreatSite));

        final OffensiveGeneralRetreat offensiveGeneralRetreat =
            new OffensiveGeneralRetreat(battleState, battleActions);
        offensiveGeneralRetreat.execute(executionStack, delegateBridge);
        verify(battleState).retreatUnits(OFFENSE, retreatingUnits);
      }

      @Test
      void yesIfNoRestrictedCasualtiesAndRetreatTerritories() {
        final Unit unit = givenAnyUnit();
        when(unit.getOwner()).thenReturn(attacker);
        final Collection<Unit> retreatingUnits = Set.of(unit);
        final Territory retreatSite = givenLandRetreatSite();
        final BattleState battleState =
            spy(
                givenBattleStateBuilder()
                    .battleSite(battleSite)
                    .attacker(attacker)
                    .attackingUnits(retreatingUnits)
                    .attackerRetreatTerritories(List.of(retreatSite))
                    .gameData(
                        givenGameData()
                            .withWW2V2(false)
                            .withTransportCasualtiesRestricted(false)
                            .build())
                    .build());

        when(battleActions.queryRetreatTerritory(
                battleState, delegateBridge, attacker, List.of(retreatSite), "attacker retreat?"))
            .thenReturn(Optional.of(retreatSite));

        final OffensiveGeneralRetreat offensiveGeneralRetreat =
            new OffensiveGeneralRetreat(battleState, battleActions);
        offensiveGeneralRetreat.execute(executionStack, delegateBridge);
        verify(battleState).retreatUnits(OFFENSE, retreatingUnits);
      }

      @Test
      void territoryEffectBlocksRetreatToRestrictedSite() {
        // Regression test for https://github.com/triplea-game/triplea/issues/9480.
        // A retreat target whose territory effect bars the retreating unit's type
        // must be filtered out of the offered retreat sites.
        final Unit unit = givenAnyUnit();
        when(unit.getOwner()).thenReturn(attacker);
        final Collection<Unit> retreatingUnits = Set.of(unit);
        final Territory allowedSite = givenLandRetreatSite();
        final Territory blockedSite = givenLandRetreatSiteBlockedFor(unit);
        final BattleState battleState =
            spy(
                givenBattleStateBuilder()
                    .battleSite(battleSite)
                    .attacker(attacker)
                    .attackingUnits(retreatingUnits)
                    .attackerRetreatTerritories(List.of(allowedSite, blockedSite))
                    .gameData(givenGameData().build())
                    .build());

        when(battleActions.queryRetreatTerritory(
                battleState, delegateBridge, attacker, List.of(allowedSite), "attacker retreat?"))
            .thenReturn(Optional.of(allowedSite));

        final OffensiveGeneralRetreat offensiveGeneralRetreat =
            new OffensiveGeneralRetreat(battleState, battleActions);
        offensiveGeneralRetreat.execute(executionStack, delegateBridge);
        verify(battleState).retreatUnits(OFFENSE, retreatingUnits);
      }
    }

    @Nested
    class NonAmphibRetreatNotAllowed {

      @Test
      void noIfNoRetreatTerritories() {
        final BattleState battleState =
            givenBattleStateBuilder()
                .battleSite(battleSite)
                .attacker(attacker)
                .attackerRetreatTerritories(List.of())
                .gameData(givenGameData().build())
                .build();

        final OffensiveGeneralRetreat offensiveGeneralRetreat =
            new OffensiveGeneralRetreat(battleState, battleActions);
        offensiveGeneralRetreat.execute(executionStack, delegateBridge);
        verify(battleActions, never())
            .queryRetreatTerritory(any(), any(), any(), anyCollection(), anyString());
      }

      @Test
      void noIfAllRetreatTerritoriesAreBlockedForTheRetreatingUnits() {
        // Regression test for https://github.com/triplea-game/triplea/issues/15056.
        // The player must not be asked to retreat when no retreat site is left to choose from.
        final Unit unit = givenAnyUnit();
        when(battleSite.getUnitCollection()).thenReturn(battleSiteCollection);
        final BattleState battleState =
            givenBattleStateBuilder()
                .battleSite(battleSite)
                .attacker(attacker)
                .attackingUnits(Set.of(unit))
                .attackerRetreatTerritories(List.of(givenLandRetreatSiteBlockedFor(unit)))
                .gameData(givenGameData().build())
                .build();

        final OffensiveGeneralRetreat offensiveGeneralRetreat =
            new OffensiveGeneralRetreat(battleState, battleActions);
        offensiveGeneralRetreat.execute(executionStack, delegateBridge);
        verify(battleActions, never())
            .queryRetreatTerritory(any(), any(), any(), anyCollection(), anyString());
      }

      @Test
      void noIfDefenselessTransportsAndRestrictedCasualties() {
        final BattleState battleState =
            givenBattleStateBuilder()
                .battleSite(battleSite)
                .attacker(attacker)
                .defendingUnits(List.of(givenUnitSeaTransport()))
                .attackerRetreatTerritories(List.of(mock(Territory.class)))
                .gameData(
                    givenGameData()
                        .withWW2V2(false)
                        .withTransportCasualtiesRestricted(true)
                        .build())
                .build();

        final OffensiveGeneralRetreat offensiveGeneralRetreat =
            new OffensiveGeneralRetreat(battleState, battleActions);
        offensiveGeneralRetreat.execute(executionStack, delegateBridge);
        verify(battleActions, never())
            .queryRetreatTerritory(any(), any(), any(), anyCollection(), anyString());
      }
    }
  }
}
