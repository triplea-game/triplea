package games.strategy.triplea.attachments;

import static games.strategy.triplea.Constants.AIR_ATTACK_SUB_RESTRICTED;
import static games.strategy.triplea.Constants.IGNORE_SUB_IN_MOVEMENT;
import static games.strategy.triplea.Constants.SUBMERSIBLE_SUBS;
import static games.strategy.triplea.Constants.UNIT_ATTACHMENT_NAME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.google.common.collect.ImmutableMap;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GameMap;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.MutableProperty;
import games.strategy.engine.data.PlayerList;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.data.UnitTypeList;
import games.strategy.engine.data.gameparser.GameParseException;
import games.strategy.engine.data.properties.BooleanProperty;
import games.strategy.engine.data.properties.GameProperties;
import games.strategy.triplea.xml.TestMapGameData;
import java.security.SecureRandom;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.triplea.java.collections.IntegerMap;
import org.triplea.util.Tuple;

@ExtendWith(MockitoExtension.class)
class UnitAttachmentTest {

  private final GameData gameData = mock(GameData.class);
  private final UnitAttachment attachment = new UnitAttachment("Test attachment", null, gameData);

  @Mock private UnitTypeList unitTypeList;

  @BeforeEach
  void setUp() {
    when(gameData.getUnitTypeList()).thenReturn(unitTypeList);
  }

  @Test
  void unitHelpShowsMovementPenalty() throws MutableProperty.InvalidValueException {
    final GameData global1940 = TestMapGameData.GLOBAL1940.getGameData();
    final UnitAttachment harbour =
        global1940.getUnitTypeList().getUnitTypeOrThrow("harbour").getUnitAttachment();
    final MutableProperty<?> givesMovement = harbour.getPropertyOrThrow("givesMovement");
    givesMovement.resetValue();
    givesMovement.setValue("-8:transport");

    final String unitHelp =
        harbour.toStringShortAndOnlyImportantDifferences(
            global1940.getPlayerList().getPlayerId("Germans"));

    assertThat(unitHelp.replace("&nbsp;", ""))
        .contains("Can Modify Unit Movement: <b>transport=-8</b>");
  }

  @Nested
  class WhenCapturedChangesInto {

    @Mock private PlayerList playerList;

    private final String player1String = "Player1";
    private final String player2String = "Player2";
    private final String unit1String = "Unit1";
    private final String unit2String = "Unit2";

    @Mock private GamePlayer player1;
    @Mock private GamePlayer player2;
    @Mock private UnitType unit1;
    @Mock private UnitType unit2;

    @BeforeEach
    void setUp() {
      when(gameData.getUnitTypeList()).thenReturn(unitTypeList);
      when(gameData.getPlayerList()).thenReturn(playerList);
      lenient().when(unitTypeList.getUnitType(unit1String)).thenReturn(Optional.of(unit1));
      lenient().when(unitTypeList.getUnitType(unit2String)).thenReturn(Optional.of(unit2));
      lenient().when(playerList.getPlayerId(player1String)).thenReturn(player1);
      lenient().when(playerList.getPlayerId(player2String)).thenReturn(player2);
    }

    @Test
    void setWhenCapturedChangesIntoWithInvalidLength() {
      assertThrows(GameParseException.class, () -> attachment.setWhenCapturedChangesInto(""));
      assertThrows(GameParseException.class, () -> attachment.setWhenCapturedChangesInto(":"));
      assertThrows(GameParseException.class, () -> attachment.setWhenCapturedChangesInto("::"));
      assertThrows(GameParseException.class, () -> attachment.setWhenCapturedChangesInto(":::"));
      assertThrows(GameParseException.class, () -> attachment.setWhenCapturedChangesInto(":::::"));
      assertThrows(
          GameParseException.class, () -> attachment.setWhenCapturedChangesInto(":::::::"));

      assertThrows(GameParseException.class, () -> attachment.setWhenCapturedChangesInto("a"));
      assertThrows(GameParseException.class, () -> attachment.setWhenCapturedChangesInto("a:b"));
      assertThrows(GameParseException.class, () -> attachment.setWhenCapturedChangesInto("a:b:c"));
      assertThrows(
          GameParseException.class, () -> attachment.setWhenCapturedChangesInto("a:b:c:d"));
      assertThrows(
          GameParseException.class, () -> attachment.setWhenCapturedChangesInto("a:b:c:d:e:f"));
      assertThrows(
          GameParseException.class, () -> attachment.setWhenCapturedChangesInto("a:b:c:d:e:f:g:h"));
    }

    @Test
    void setWhenCapturedChangesIntoWithInvalidArgs() {
      assertThrows(
          GameParseException.class,
          () -> attachment.setWhenCapturedChangesInto("NOT A PLAYER:any:true:Unit1:1"));
      // Testing for fail-fast here
      verify(playerList).getPlayerId("NOT A PLAYER");
      verify(unitTypeList, times(0)).getUnitTypeOrThrow(any());
      assertThrows(
          GameParseException.class,
          () -> attachment.setWhenCapturedChangesInto("any:NOT A PLAYER:false:Unit2:1"));
      verify(playerList, times(2)).getPlayerId("NOT A PLAYER");
      verify(unitTypeList, times(0)).getUnitTypeOrThrow(any());
      assertThrows(
          IllegalArgumentException.class,
          () -> attachment.setWhenCapturedChangesInto("Player1:any:NOT A BOOLEAN:Unit1:1"));
      verify(playerList).getPlayerId("Player1");
      verify(unitTypeList, times(0)).getUnitTypeOrThrow(any());
      assertThrows(
          GameParseException.class,
          () -> attachment.setWhenCapturedChangesInto("any:Player2:true:NOT A UNIT:1"));
      verify(playerList).getPlayerId("Player1");
      verify(unitTypeList).getUnitType("NOT A UNIT");
      verify(unitTypeList).getUnitType(any());
      assertThrows(
          IllegalArgumentException.class,
          () -> attachment.setWhenCapturedChangesInto("any:any:false:Unit2:NOT A NUMBER"));
      verify(unitTypeList).getUnitType(unit2String);
      verify(unitTypeList, times(2)).getUnitType(any());

      assertThrows(
          GameParseException.class, () -> attachment.setWhenCapturedChangesInto("q:w:e:r:t"));
      assertThrows(
          GameParseException.class, () -> attachment.setWhenCapturedChangesInto("q:w:e:r:t:z:u"));
    }

    @Test
    void setWhenCapturedChangesInto() throws Exception {
      final SecureRandom rand = new SecureRandom();

      final String from = "any";
      final String to = "any";
      final String trueString = Boolean.toString(true);
      final String falseString = Boolean.toString(false);

      final int random1 = rand.nextInt();
      final IntegerMap<UnitType> expected1 = new IntegerMap<>(ImmutableMap.of(unit1, random1));

      attachment.setWhenCapturedChangesInto(
          concatWithColon(from, to, trueString, unit1String, String.valueOf(random1)));
      assertEquals(
          Tuple.of(trueString, expected1),
          attachment.getWhenCapturedChangesInto().get(from + ":" + to));

      final int random2 = rand.nextInt();
      final int random3 = rand.nextInt();
      final IntegerMap<UnitType> expected2 = new IntegerMap<>();
      expected2.put(unit1, random2);
      expected2.put(unit2, random3);

      attachment.setWhenCapturedChangesInto(
          concatWithColon(
              from,
              to,
              falseString,
              unit1String,
              String.valueOf(random2),
              unit2String,
              String.valueOf(random3)));
      assertEquals(
          Tuple.of(falseString, expected2),
          attachment.getWhenCapturedChangesInto().get(from + ":" + to));
    }

    private String concatWithColon(final String... args) {
      return String.join(":", args);
    }
  }

  @Nested
  class IsSub {

    @Test
    void relatedPropertiesAreSet() throws MutableProperty.InvalidValueException {

      final UnitType sub = mock(UnitType.class);
      when(sub.getAttachment(UNIT_ATTACHMENT_NAME)).thenReturn(mock(UnitAttachment.class));
      final UnitType air = mock(UnitType.class);
      final UnitAttachment airAttachment = mock(UnitAttachment.class);
      when(airAttachment.isAir()).thenReturn(true);
      when(air.getAttachment(UNIT_ATTACHMENT_NAME)).thenReturn(airAttachment);
      when(unitTypeList.getAllUnitTypes()).thenReturn(Set.of(sub, air));

      final GameProperties properties = new GameProperties(gameData);
      when(gameData.getProperties()).thenReturn(properties);
      final BooleanProperty submersibleSubs = new BooleanProperty(SUBMERSIBLE_SUBS, "", true);
      properties.addEditableProperty(submersibleSubs);
      final BooleanProperty ignoreSubInMovement =
          new BooleanProperty(IGNORE_SUB_IN_MOVEMENT, "", true);
      properties.addEditableProperty(ignoreSubInMovement);
      final BooleanProperty airAttackSubRestricted =
          new BooleanProperty(AIR_ATTACK_SUB_RESTRICTED, "", true);
      properties.addEditableProperty(airAttackSubRestricted);

      attachment.getPropertyOrThrow("isSub").setValue(true);

      assertThat(attachment.getIsFirstStrike()).isTrue();
      assertThat(attachment.getCanEvade()).isTrue();
      assertThat(attachment.getCanMoveThroughEnemies()).isTrue();
      assertThat(attachment.getCanBeMovedThroughByEnemies()).isTrue();
      assertThat(attachment.getCanNotTarget()).containsExactlyInAnyOrder(air);
      assertThat(attachment.getCanNotBeTargetedBy()).containsExactlyInAnyOrder(air);
    }

    @Test
    void mapPropertyChangesAreReflected() throws MutableProperty.InvalidValueException {

      final GameProperties properties = new GameProperties(gameData);
      when(gameData.getProperties()).thenReturn(properties);
      final BooleanProperty submersibleSubs = new BooleanProperty(SUBMERSIBLE_SUBS, "", true);
      properties.addEditableProperty(submersibleSubs);
      final BooleanProperty ignoreSubInMovement =
          new BooleanProperty(IGNORE_SUB_IN_MOVEMENT, "", true);
      properties.addEditableProperty(ignoreSubInMovement);
      final BooleanProperty airAttackSubRestricted =
          new BooleanProperty(AIR_ATTACK_SUB_RESTRICTED, "", true);
      properties.addEditableProperty(airAttackSubRestricted);

      attachment.getPropertyOrThrow("isSub").setValue(true);

      // change the properties after isSub is set
      submersibleSubs.setValue(false);
      ignoreSubInMovement.setValue(false);
      airAttackSubRestricted.setValue(false);

      assertThat(attachment.getCanMoveThroughEnemies()).isFalse();
      assertThat(attachment.getCanBeMovedThroughByEnemies()).isFalse();
      assertThat(attachment.getCanNotBeTargetedBy()).isEmpty();

      // called in getCanNotBeTargetedBy when AIR_ATTACK_SUB_RESTRICTED is true
      verify(unitTypeList, never()).getAllUnitTypes();
    }
  }

  @Nested
  class UnitPlacementOnlyAllowedIn {

    private Territory territoryA;
    private Territory territoryB;
    private Territory territoryC;
    private GameMap map;

    private MutableProperty<String[]> unitPlacementOnlyAllowedIn;
    private MutableProperty<String[]> unitPlacementRestrictions;

    @BeforeEach
    void setUp() {
      territoryA = mock(Territory.class);
      territoryB = mock(Territory.class);
      territoryC = mock(Territory.class);

      when(territoryA.getName()).thenReturn("A");
      when(territoryB.getName()).thenReturn("B");
      when(territoryC.getName()).thenReturn("C");

      map = mock(GameMap.class);
      when(gameData.getMap()).thenReturn(map);
      when(map.getTerritories()).thenReturn(List.of(territoryA, territoryB, territoryC));

      unitPlacementOnlyAllowedIn =
          (MutableProperty<String[]>) attachment.getPropertyOrThrow("unitPlacementOnlyAllowedIn");
      unitPlacementRestrictions =
          (MutableProperty<String[]>) attachment.getPropertyOrThrow("unitPlacementRestrictions");
    }

    @Test
    void setUnitPlacementOnlyAllowedInUpdatesRestrictions()
        throws MutableProperty.InvalidValueException {
      when(map.getTerritoryOrNull("A")).thenReturn(territoryA);

      unitPlacementOnlyAllowedIn.setValue(new String[] {"A"});

      assertEquals(Set.of("A"), Set.of(unitPlacementOnlyAllowedIn.getValue()));
      assertEquals(Set.of("B", "C"), Set.of(unitPlacementRestrictions.getValue()));
    }

    @Test
    void setUnitPlacementRestrictionsUpdatesOnlyAllowedIn()
        throws MutableProperty.InvalidValueException {
      unitPlacementRestrictions.setValue(new String[] {"B", "C"});

      assertEquals(Set.of("A"), Set.of(unitPlacementOnlyAllowedIn.getValue()));
    }

    @Test
    void settingBothPlacementPropertiesUsesLastValue()
        throws MutableProperty.InvalidValueException {
      when(map.getTerritoryOrNull("A")).thenReturn(territoryA);

      unitPlacementOnlyAllowedIn.setValue(new String[] {"A"});
      unitPlacementRestrictions.setValue(new String[] {"B"});

      assertEquals(Set.of("A", "C"), Set.of(unitPlacementOnlyAllowedIn.getValue()));
      assertEquals(Set.of("B"), Set.of(unitPlacementRestrictions.getValue()));
    }

    @Test
    void resettingUnitPlacementOnlyAllowedInClearsRestrictions()
        throws MutableProperty.InvalidValueException {
      when(map.getTerritoryOrNull("A")).thenReturn(territoryA);

      unitPlacementOnlyAllowedIn.setValue(new String[] {"A"});
      unitPlacementOnlyAllowedIn.resetValue();

      assertEquals(Set.of("A", "B", "C"), Set.of(unitPlacementOnlyAllowedIn.getValue()));
      assertNull(unitPlacementRestrictions.getValue());
    }

    @Test
    void resettingUnitPlacementRestrictionsClearsOnlyAllowedIn()
        throws MutableProperty.InvalidValueException {

      unitPlacementRestrictions.setValue(new String[] {"A"});
      unitPlacementRestrictions.resetValue();

      assertEquals(Set.of("A", "B", "C"), Set.of(unitPlacementOnlyAllowedIn.getValue()));
      assertNull(unitPlacementRestrictions.getValue());
    }

    @Test
    void setUnitPlacementOnlyAllowedInWithColonDelimitedStringUpdatesRestrictions()
        throws MutableProperty.InvalidValueException {
      when(map.getTerritoryOrNull("A")).thenReturn(territoryA);

      unitPlacementOnlyAllowedIn.setValue("A");

      assertEquals(Set.of("A"), Set.of(unitPlacementOnlyAllowedIn.getValue()));
      assertEquals(Set.of("B", "C"), Set.of(unitPlacementRestrictions.getValue()));
    }

    @Test
    void setUnitPlacementRestrictionsWithColonDelimitedStringUpdatesOnlyAllowedIn()
        throws MutableProperty.InvalidValueException {
      when(map.getTerritoryOrNull("B")).thenReturn(territoryB);
      when(map.getTerritoryOrNull("C")).thenReturn(territoryC);

      unitPlacementRestrictions.setValue("B:C");

      assertEquals(Set.of("A"), Set.of(unitPlacementOnlyAllowedIn.getValue()));
    }
  }

  @Nested
  class StackingLimits {

    private final UnitAttachment unitAttachment =
        new UnitAttachment("Test attachment", mock(UnitType.class), gameData);

    @Test
    void settingMovementLimitLeavesPlacementLimitUnset()
        throws MutableProperty.InvalidValueException {
      unitAttachment.getPropertyOrThrow("movementLimit").setValue("3:allied");

      assertThat(unitAttachment.getMovementLimit()).hasValue(Tuple.of(3, "allied"));
      assertThat(unitAttachment.getPlacementLimit()).isEmpty();
    }

    @Test
    void placementLimitPropertyReadsPlacementLimit() throws MutableProperty.InvalidValueException {
      unitAttachment.getPropertyOrThrow("movementLimit").setValue("3:allied");
      unitAttachment.getPropertyOrThrow("placementLimit").setValue("5:owned");

      assertEquals(
          Tuple.of(5, "owned"), unitAttachment.getPropertyOrThrow("placementLimit").getValue());
    }
  }

  @Test
  void unitHelpListsAllUnitTypesThatGetBonusMovement() {
    final GameData global1940 = TestMapGameData.GLOBAL1940.getGameData();
    final UnitAttachment harbour =
        global1940.getUnitTypeList().getUnitTypeOrThrow("harbour").getUnitAttachment();

    final String unitHelp =
        harbour.toStringShortAndOnlyImportantDifferences(
            global1940.getPlayerList().getPlayerId("Germans"));

    assertThat(unitHelp.replace("<br />&nbsp;", "").replace("&nbsp;", ""))
        .contains(
            "Can Modify Unit Movement: <b>"
                + "transport=1 submarine=1 destroyer=1 cruiser=1 carrier=1 battleship=1</b>");
  }
}
