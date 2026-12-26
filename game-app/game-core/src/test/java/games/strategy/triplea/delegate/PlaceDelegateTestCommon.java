package games.strategy.triplea.delegate;

import static games.strategy.triplea.delegate.GameDataTestUtil.unitType;
import static games.strategy.triplea.delegate.Matches.unitIsOfType;
import static games.strategy.triplea.delegate.remote.IAbstractPlaceDelegate.BidMode.NOT_BID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertFalse;

import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.triplea.delegate.data.PlaceableUnits;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.triplea.java.collections.CollectionUtils;

// Base class for PlaceDelegateTest and BidPlaceDelegateTest. Tests defined here are applied to both
// classes with the same expectations.
public abstract class PlaceDelegateTestCommon extends AbstractDelegateTestCase {
  protected final UnitType infantry2 = unitType("infantry2", gameData);
  protected final UnitType factory2 = unitType("factory2", gameData);

  protected AbstractPlaceDelegate delegate;

  protected abstract void setupDelegate(GamePlayer player);

  @BeforeEach
  void setupPlaceDelegate() {
    setupDelegate(british);
  }

  @Test
  void testValid() {
    final Optional<String> response =
        delegate.placeUnits(create(british, infantry, 2), uk, NOT_BID);
    assertValid(response);
  }

  @Test
  void testNotCorrectUnitsValid() {
    final var unitsNotHeldByPlayer = infantry.create(3, british);
    final Optional<String> response = delegate.placeUnits(unitsNotHeldByPlayer, uk, NOT_BID);
    assertError(response);
  }

  @Test
  void refusesToPlaceUnitTwice() {
    final Unit unit = create(british, infantry, 2).get(0);
    final int unitsInHand = british.getUnitCollection().size();
    final int unitsInUk = uk.getUnitCollection().size();

    assertError(delegate.placeUnits(List.of(unit, unit), uk, NOT_BID));

    assertThat(british.getUnitCollection()).hasSize(unitsInHand);
    assertThat(uk.getUnitCollection()).hasSize(unitsInUk);
  }

  @Test
  void testOnlySeaInSeaZone() {
    final Optional<String> response =
        delegate.canUnitsBePlaced(northSea, create(british, infantry, 2), british);
    assertError(response);
  }

  @Test
  void testSeaCanGoInSeaZone() {
    final Optional<String> response =
        delegate.canUnitsBePlaced(northSea, create(british, transport, 2), british);
    assertValid(response);
  }

  @Test
  void testSeaCantGoInSeaInLandZone() {
    final Optional<String> response =
        delegate.canUnitsBePlaced(uk, create(british, transport, 2), british);
    assertError(response);
  }

  @Test
  void testNoGoIfOpposingTroopsSea() {
    final Optional<String> response =
        delegate.canUnitsBePlaced(northSea, create(japanese, transport, 2), japanese);
    assertError(response);
  }

  @Test
  void testNoGoIfOpposingTroopsLand() {
    final Optional<String> response =
        delegate.canUnitsBePlaced(japan, create(british, infantry, 2), british);
    assertError(response);
  }

  @Test
  void testOnlyOneFactoryPlaced() {
    final Optional<String> response =
        delegate.canUnitsBePlaced(uk, create(british, factory, 1), british);
    assertError(response);
  }

  @Test
  void testCantPlaceAaWhenOneAlreadyThere() {
    final Optional<String> response =
        delegate.canUnitsBePlaced(uk, create(british, aaGun, 1), british);
    assertError(response);
  }

  @Test
  void testCantPlaceTwoAa() {
    final Optional<String> response =
        delegate.canUnitsBePlaced(westCanada, create(british, aaGun, 2), british);
    assertError(response);
  }

  @Test
  void testProduceFactory() {
    final Optional<String> response =
        delegate.canUnitsBePlaced(egypt, create(british, factory, 1), british);
    assertValid(response);
  }

  @Test
  void testMustOwnToPlace() {
    final Optional<String> response =
        delegate.canUnitsBePlaced(germany, create(british, infantry, 2), british);
    assertError(response);
  }

  @Test
  void testCanProduce() {
    final PlaceableUnits response =
        delegate.getPlaceableUnits(create(british, infantry, 2), westCanada);
    assertFalse(response.isError());
  }

  @Test
  void testCanProduceInSea() {
    final PlaceableUnits response =
        delegate.getPlaceableUnits(create(british, transport, 2), northSea);
    assertFalse(response.isError());
  }

  @Test
  void testMultipleFactories() {
    Optional<String> response =
        delegate.canUnitsBePlaced(egypt, create(british, factory, 1), british);
    // we can place 1 factory
    assertValid(response);
    // we can't place 2
    response = delegate.canUnitsBePlaced(egypt, create(british, factory, 2), british);
    assertError(response);
  }

  @Test
  void testTerritoryEffectForbiddenUnits() {
    List<Unit> units = armour.create(1, british);
    final PlaceableUnits response = delegate.getPlaceableUnits(units, westCanada);
    assertThat(response.getUnits()).isEmpty();
    assertError(delegate.canUnitsBePlaced(westCanada, units, british));
  }

  @Test
  void testUnitAttachmentStackingLimit() {
    // we can place 4
    Collection<Unit> fourTanks = create(british, armour, 4);
    assertValid(delegate.canUnitsBePlaced(uk, fourTanks, british));

    // we can't place 5 per the unit attachment's placementLimit
    Collection<Unit> fiveTanks = create(british, armour, 5);
    assertError(delegate.canUnitsBePlaced(uk, fiveTanks, british));

    // we can't place 3, if 2 were already placed this turn
    assertValid(delegate.placeUnits(create(british, armour, 2), uk, NOT_BID));
    assertError(delegate.canUnitsBePlaced(uk, create(british, armour, 3), british));
    // but we can place 2
    Collection<Unit> twoTanks = create(british, armour, 2);
    assertValid(delegate.canUnitsBePlaced(uk, twoTanks, british));

    // we can't place 2, if there is also a tank that wasn't placed this turn
    uk.getUnitCollection().addAll(armour.create(1, british));
    assertError(delegate.canUnitsBePlaced(uk, twoTanks, british));
    // but we can place 1
    assertValid(delegate.canUnitsBePlaced(uk, create(british, armour, 1), british));
  }

  @Test
  void testStackingLimitCanBeReachedByPlacingUnitsOneAtATime() {
    // tanks have a placementLimit of 4
    for (int i = 0; i < 4; i++) {
      assertValid(delegate.placeUnits(create(british, armour, 1), uk, NOT_BID));
    }

    final List<Unit> fifthTank = create(british, armour, 1);
    assertError(delegate.placeUnits(fifthTank, uk, NOT_BID));
    // and it isn't offered in the dialog either
    assertThat(delegate.getPlaceableUnits(fifthTank, uk).getUnits()).isEmpty();
  }

  @Test
  void testPlayerAttachmentStackingLimitLand() {
    setupDelegate(japanese);
    japan.getUnitCollection().addAll(create(japanese, factory2, 1));
    // we can place 3 infantry
    Collection<Unit> units = create(japanese, infantry, 3);
    assertValid(delegate.canUnitsBePlaced(japan, units, japanese));
    // but not 4
    units = create(japanese, infantry, 4);
    assertError(delegate.canUnitsBePlaced(japan, units, japanese));

    // we can also place 2 infantry and an infantry2
    units = create(japanese, infantry, 2);
    units.addAll(create(japanese, infantry2, 1));
    assertValid(delegate.canUnitsBePlaced(japan, units, japanese));
    // but not 2 infantry and 2 infantry2
    units.addAll(create(japanese, infantry2, 1));
    assertError(delegate.canUnitsBePlaced(japan, units, japanese));
    // However, getPlaceableUnits() should return 2 of each, since that's what's for filtering the
    // options given to the user.
    assertThat(delegate.getPlaceableUnits(units, japan).getUnits())
        .containsExactlyInAnyOrderElementsOf(units);
    units.addAll(create(japanese, infantry, 7));
    units.addAll(create(japanese, infantry2, 5));
    var result = delegate.getPlaceableUnits(units, japan).getUnits();
    assertThat(CollectionUtils.getMatches(result, Matches.unitIsOfType(infantry))).hasSize(3);
    assertThat(CollectionUtils.getMatches(result, Matches.unitIsOfType(infantry2))).hasSize(3);
    assertThat(result).hasSize(6);
  }

  @Test
  void testPlayerAttachmentStackingLimitSea() {
    // we can place 3 battleships
    Collection<Unit> units = create(british, battleship, 3);
    assertValid(delegate.canUnitsBePlaced(northSea, units, british));
    // but not 4
    units = create(british, battleship, 4);
    assertError(delegate.canUnitsBePlaced(northSea, units, british));

    // we can also place 2 battleships and a carrier
    units = create(british, battleship, 2);
    units.addAll(create(british, carrier, 1));
    assertValid(delegate.canUnitsBePlaced(northSea, units, british));
    // but not 2 battleships and 2 carriers
    units.addAll(create(british, carrier, 1));
    assertError(delegate.canUnitsBePlaced(northSea, units, british));
    // However, getPlaceableUnits() should return 2 of each, since that's what's for filtering the
    // options given to the user.
    assertThat(delegate.getPlaceableUnits(units, northSea).getUnits())
        .containsExactlyInAnyOrderElementsOf(units);
    units.addAll(create(british, carrier, 5));
    units.addAll(create(british, battleship, 7));
    var result = delegate.getPlaceableUnits(units, northSea).getUnits();
    assertThat(result).hasSize(6);
    assertThat(CollectionUtils.getMatches(result, Matches.unitIsOfType(battleship))).hasSize(3);
    assertThat(CollectionUtils.getMatches(result, Matches.unitIsOfType(carrier))).hasSize(3);
  }

  @Test
  void testStackingLimitFilteringHappensAfterPlacementRestrictions() {
    // Note: battleship is marked as not placeable in "West Canada Sea Zone" on the test map.

    // Add a carrier to the sea zone.
    westCanadaSeaZone.getUnitCollection().addAll(create(british, carrier, 1));

    // If we filter list of 2 battleships and 2 carriers, the 2 carriers should be selected.
    List<Unit> units = create(british, battleship, 2);
    units.addAll(create(british, carrier, 2));
    // First, we can't place all of them (expected).
    assertError(delegate.canUnitsBePlaced(westCanadaSeaZone, units, british));

    PlaceableUnits response = delegate.getPlaceableUnits(units, westCanadaSeaZone);
    assertThat(response.getUnits()).hasSize(2);
    assertThat(response.getUnits())
        .isEqualTo(CollectionUtils.getMatches(units, unitIsOfType(carrier)));

    // Check that it's the case even if we shuffle the list a few times.
    for (int i = 0; i < 5; i++) {
      Collections.shuffle(units);
      response = delegate.getPlaceableUnits(units, westCanadaSeaZone);
      assertThat(response.getUnits()).hasSize(2);
      assertThat(response.getUnits())
          .isEqualTo(CollectionUtils.getMatches(units, unitIsOfType(carrier)));
    }
  }

  @Test
  void testCannotPlaceAirUnitOnFriendlyCarrier() {
    northSea.getUnitCollection().addAll(create(russians, carrier, 1));

    assertError(delegate.canUnitsBePlaced(northSea, create(british, fighter, 1), british));
  }

  @Test
  void testCanPlaceAirUnitOnOwnCarrier() {
    northSea.getUnitCollection().addAll(create(british, carrier, 1));

    assertValid(delegate.canUnitsBePlaced(northSea, create(british, fighter, 1), british));
  }

  @Test
  void testCannotPlaceAirUnitOnOwnAndFriendlyCarrier() {
    northSea.getUnitCollection().addAll(create(british, carrier, 1));
    northSea.getUnitCollection().addAll(create(russians, carrier, 1));
    northSea.getUnitCollection().addAll(create(british, fighter, 2));

    assertError(delegate.canUnitsBePlaced(northSea, create(british, fighter, 1), british));
  }
}
