package games.strategy.triplea.delegate.battle;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.factory;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static games.strategy.triplea.delegate.GameDataTestUtil.submarine;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.TerritoryEffect;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.data.gameparser.GameParseException;
import games.strategy.engine.data.properties.IEditableProperty;
import games.strategy.triplea.Constants;
import games.strategy.triplea.attachments.TerritoryAttachment;
import games.strategy.triplea.attachments.TerritoryEffectAttachment;
import games.strategy.triplea.attachments.UnitAttachment;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.Collection;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Germans defend and scramble, Russians attack. */
class ScrambleLogicTest extends AbstractClientSettingTestCase {

  private final GameData gameData = TestMapGameData.PACT_OF_STEEL_2.getGameData();
  private final GamePlayer germans = germans(gameData);
  private final GamePlayer russians = russians(gameData);

  // Adjacent pair
  private final Territory germany = territory("Germany", gameData);
  private final Territory easternEurope = territory("Eastern Europe", gameData);
  // Two steps apart, with Germany as the only shared neighbor
  private final Territory westernEurope = territory("Western Europe", gameData);
  private final Territory eastBalkans = territory("East Balkans", gameData);

  @BeforeEach
  void setUp() {
    setProperty(Constants.SCRAMBLE_RULES_IN_EFFECT, true);
    setProperty(Constants.SCRAMBLE_FROM_ISLAND_ONLY, false);
    setProperty(Constants.SCRAMBLE_TO_SEA_ONLY, false);
    gameData.getProperties().set(Constants.NEUTRAL_FLYOVER_ALLOWED, false);
  }

  @Test
  void unitTypeBannedFromDestinationCannotScrambleThere() throws Exception {
    final Unit scrambler = givenScrambler(germany, 1);
    assertThat(unitsThatCanScrambleTo(easternEurope)).contains(scrambler);

    final TerritoryEffect effect = new TerritoryEffect("noFighters", gameData);
    final TerritoryEffectAttachment effectAttachment =
        new TerritoryEffectAttachment(Constants.TERRITORYEFFECT_ATTACHMENT_NAME, effect, gameData);
    effect.addAttachment(Constants.TERRITORYEFFECT_ATTACHMENT_NAME, effectAttachment);
    effectAttachment.getPropertyOrThrow("unitsNotAllowed").setValue(List.of(fighter(gameData)));
    TerritoryAttachment.get(easternEurope)
        .orElseThrow()
        .getPropertyOrThrow("territoryEffect")
        .setValue(List.of(effect));

    assertThat(unitsThatCanScrambleTo(easternEurope)).doesNotContain(scrambler);
  }

  @Test
  void unitTypeBannedFromTerritoryMidRouteCannotScrambleThere() throws Exception {
    final Unit scrambler = givenScrambler(westernEurope, 2);
    assertThat(unitsThatCanScrambleTo(eastBalkans)).contains(scrambler);

    final TerritoryEffect effect = new TerritoryEffect("noFighters", gameData);
    final TerritoryEffectAttachment effectAttachment =
        new TerritoryEffectAttachment(Constants.TERRITORYEFFECT_ATTACHMENT_NAME, effect, gameData);
    effect.addAttachment(Constants.TERRITORYEFFECT_ATTACHMENT_NAME, effectAttachment);
    effectAttachment.getPropertyOrThrow("unitsNotAllowed").setValue(List.of(fighter(gameData)));
    TerritoryAttachment.get(germany)
        .orElseThrow()
        .getPropertyOrThrow("territoryEffect")
        .setValue(List.of(effect));

    assertThat(unitsThatCanScrambleTo(eastBalkans)).doesNotContain(scrambler);
  }

  @Test
  void rangeTwoScrambleIsStoppedByBlockedMiddleTerritory() throws Exception {
    final Unit scrambler = givenScrambler(westernEurope, 2);
    assertThat(unitsThatCanScrambleTo(eastBalkans)).contains(scrambler);

    // A neutral in the middle, with neutral flyover off
    germany.setOwner(gameData.getPlayerList().getNullPlayer());

    assertThat(unitsThatCanScrambleTo(eastBalkans)).doesNotContain(scrambler);
  }

  @Test
  void landUnitWithCanScrambleIsRejected() throws Exception {
    assertRejected(infantry(gameData), "canScramble", true);
  }

  @Test
  void landUnitWithMaxScrambleDistanceIsRejected() throws Exception {
    assertRejected(infantry(gameData), "maxScrambleDistance", 1);
  }

  @Test
  void seaUnitWithCanScrambleIsRejected() throws Exception {
    assertRejected(submarine(gameData), "canScramble", true);
  }

  @Test
  void seaUnitWithMaxScrambleDistanceIsRejected() throws Exception {
    assertRejected(submarine(gameData), "maxScrambleDistance", 1);
  }

  // An editable property from the map XML overrides GameProperties.set, so change it directly
  @SuppressWarnings("unchecked")
  private void setProperty(final String key, final boolean value) {
    final IEditableProperty<?> editable =
        gameData.getProperties().getEditablePropertiesByName().get(key);
    if (editable == null) {
      gameData.getProperties().set(key, value);
    } else {
      ((IEditableProperty<Boolean>) editable).setValue(value);
    }
  }

  private Unit givenScrambler(final Territory from, final int distance) throws Exception {
    final UnitAttachment fighterAttachment = fighter(gameData).getUnitAttachment();
    fighterAttachment.getPropertyOrThrow("canScramble").setValue(true);
    fighterAttachment.getPropertyOrThrow("maxScrambleDistance").setValue(distance);
    factory(gameData).getUnitAttachment().getPropertyOrThrow("isAirBase").setValue(true);

    from.getUnitCollection().clear();
    final Unit scrambler = fighter(gameData).create(1, germans).get(0);
    addTo(from, List.of(scrambler));
    addTo(from, factory(gameData).create(1, germans));
    return scrambler;
  }

  private Collection<Unit> unitsThatCanScrambleTo(final Territory to) {
    return new ScrambleLogic(gameData, russians, to).getUnitsThatCanScramble();
  }

  private void assertRejected(final UnitType type, final String property, final Object value)
      throws Exception {
    final UnitAttachment attachment = type.getUnitAttachment();
    attachment.validate(gameData); // valid before the change

    attachment.getPropertyOrThrow(property).setValue(value);

    assertThatThrownBy(() -> attachment.validate(gameData))
        .isInstanceOf(GameParseException.class)
        .hasMessageContaining("cannot have certain properties");
  }
}
