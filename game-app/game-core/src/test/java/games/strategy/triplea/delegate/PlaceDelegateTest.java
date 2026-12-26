package games.strategy.triplea.delegate;

import static games.strategy.triplea.Constants.DAMAGE_FROM_BOMBING_DONE_TO_UNITS_INSTEAD_OF_TERRITORIES;
import static games.strategy.triplea.Constants.MOVE_EXISTING_FIGHTERS_TO_NEW_CARRIERS;
import static games.strategy.triplea.Constants.UNIT_PLACEMENT_RESTRICTIONS;
import static games.strategy.triplea.delegate.GameDataTestUtil.unitType;
import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static games.strategy.triplea.delegate.remote.IAbstractPlaceDelegate.BidMode.NOT_BID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.endsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.serializer.GameDataOracle;
import games.strategy.engine.data.serializer.ObjectGraphDiff;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.history.IDelegateHistoryWriter;
import games.strategy.triplea.delegate.data.PlaceableUnits;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.triplea.io.IoUtils;

// Note: This inherits from PlaceDelegateTestCommon and the tests defined there are included.
class PlaceDelegateTest extends PlaceDelegateTestCommon {
  @Override
  protected void setupDelegate(GamePlayer player) {
    final IDelegateBridge bridge = newDelegateBridge(player);
    delegate = new PlaceDelegate();
    delegate.initialize("place");
    delegate.setDelegateBridgeAndPlayer(bridge);
    delegate.start();
    // Replace the XML-loaded place delegate so undoMove resolves the same instance the test
    // mutates via delegate.placeUnits.
    gameData.addDelegate(delegate);
  }

  @Test
  void testCannotPlaceWithoutFactory() {
    final Optional<String> response =
        delegate.placeUnits(create(british, infantry, 2), egypt, NOT_BID);
    assertError(response);
  }

  @Test
  void testCannotPlaceSeaWithoutFactory() {
    final Optional<String> response =
        delegate.placeUnits(create(british, transport, 2), redSea, NOT_BID);
    assertError(response);
  }

  @Test
  void testCannotProduceThatManyUnits() {
    final PlaceableUnits response =
        delegate.getPlaceableUnits(create(british, infantry, 3), westCanada);
    assertEquals(2, response.getMaxUnits());
  }

  @Test
  void testCannotProduceThatManyUnitsDueToRequiresUnits() {
    gameData.getProperties().set(UNIT_PLACEMENT_RESTRICTIONS, true);
    // Needed for canProduceXUnits to work. (!)
    gameData.getProperties().set(DAMAGE_FROM_BOMBING_DONE_TO_UNITS_INSTEAD_OF_TERRITORIES, true);

    final var threeInfantry2 = create(british, infantry2, 3);
    final var fourInfantry2 = create(british, infantry2, 4);

    uk.getUnitCollection().clear();
    assertError(delegate.canUnitsBePlaced(uk, threeInfantry2, british));
    uk.getUnitCollection().addAll(create(british, factory2, 1));
    assertValid(delegate.canUnitsBePlaced(uk, threeInfantry2, british));
    assertError(delegate.canUnitsBePlaced(uk, fourInfantry2, british));
    final PlaceableUnits response = delegate.getPlaceableUnits(fourInfantry2, uk);
    assertThat(response.getUnits()).hasSize(3);
  }

  @Test
  void testRequiresUnitsSea() {
    gameData.getProperties().set(UNIT_PLACEMENT_RESTRICTIONS, true);
    // Needed for canProduceXUnits to work. (!)
    gameData.getProperties().set(DAMAGE_FROM_BOMBING_DONE_TO_UNITS_INSTEAD_OF_TERRITORIES, true);
    final var sub2 = unitType("submarine2", gameData);

    final var threeSub2 = create(british, sub2, 3);
    final var fourSub2 = create(british, sub2, 4);

    uk.getUnitCollection().clear();
    northSea.getUnitCollection().clear();
    assertError(delegate.canUnitsBePlaced(northSea, threeSub2, british));
    uk.getUnitCollection().addAll(create(british, factory2, 1));
    assertValid(delegate.canUnitsBePlaced(northSea, threeSub2, british));
    assertError(delegate.canUnitsBePlaced(northSea, fourSub2, british));
    final PlaceableUnits response = delegate.getPlaceableUnits(fourSub2, northSea);
    assertThat(response.getUnits()).hasSize(3);
    // We also can't place the subs in UK since they're sea units. :)
    assertError(delegate.canUnitsBePlaced(uk, threeSub2, british));
  }

  @Test
  void testRequiredTerritoryValueLimitsUnitsAndConstructions() throws Exception {
    gameData.getProperties().set(UNIT_PLACEMENT_RESTRICTIONS, true);
    // Anglo Sudan Egypt has a production of 2
    for (final var type : List.of(infantry, factory)) {
      type.getUnitAttachment()
          .getPropertyOrThrow("canOnlyBePlacedInTerritoryValuedAtX")
          .setValue(3);
    }
    egypt.getUnitCollection().addAll(create(british, factory, 1));
    assertThat(delegate.getPlaceableUnits(create(british, infantry, 1), egypt).getUnits())
        .isEmpty();
    egypt.getUnitCollection().clear();
    assertError(delegate.canUnitsBePlaced(egypt, create(british, factory, 1), british));

    factory
        .getUnitAttachment()
        .getPropertyOrThrow("canOnlyBePlacedInTerritoryValuedAtX")
        .setValue(2);
    assertValid(delegate.canUnitsBePlaced(egypt, create(british, factory, 1), british));
  }

  @Test
  void testOriginalFactoryIsUnlimitedOnlyForItsOriginalOwner() {
    final var units = create(british, infantry, 11);
    final var factories = uk.getMatches(Matches.unitCanProduceUnits());

    delegate
        .getBridge()
        .addChange(OriginalOwnerTracker.addOriginalOwnerChange(factories, japanese));
    assertEquals(10, delegate.getPlaceableUnits(units, uk).getMaxUnits());

    delegate.getBridge().addChange(OriginalOwnerTracker.addOriginalOwnerChange(factories, british));
    assertEquals(-1, delegate.getPlaceableUnits(units, uk).getMaxUnits());
  }

  @Test
  void testAlreadyProducedUnits() {
    delegate.setProduced(Map.of(westCanada, create(british, infantry, 2)));
    final PlaceableUnits response =
        delegate.getPlaceableUnits(create(british, infantry, 1), westCanada);
    assertEquals(0, response.getMaxUnits());
  }

  @Test
  void noMoreFightersMoveToANewCarrierThanFitOnIt() {
    advanceToStep(delegate.getBridge(), "britishPlace");
    gameData.getProperties().set(MOVE_EXISTING_FIGHTERS_TO_NEW_CARRIERS, true);
    uk.getUnitCollection().addAll(create(british, fighter, 3));
    when(delegate.getBridge().getRemotePlayer().getNumberOfFightersToMoveToNewCarrier(any(), any()))
        .thenAnswer(invocation -> invocation.<Collection<Unit>>getArgument(0));

    assertValid(delegate.placeUnits(create(british, carrier, 1), northSea, NOT_BID));

    assertThat(northSea.getMatches(Matches.unitIsOfType(fighter))).hasSize(2);
    assertThat(uk.getMatches(Matches.unitIsOfType(fighter))).hasSize(1);
  }

  // Regression test for https://github.com/triplea-game/triplea/issues/8434.
  // When "Move existing fighters to new carriers" is enabled, placing a carrier may move a
  // previously-placed fighter onto it. Undoing the fighter placement first would otherwise
  // duplicate the unit (it would be removed from the producer territory it no longer occupies
  // while also being added back to the player's hand). The carrier placement now becomes a
  // dependent of the fighter placement, so the fighter can't be undone until the carrier is.
  @Test
  void testCannotUndoFighterPlacementWhileItIsOnANewlyPlacedCarrier() {
    // Advance to the place step so undoSpecific can resolve the current placement delegate.
    advanceToStep(delegate.getBridge(), "britishPlace");
    gameData.getProperties().set(MOVE_EXISTING_FIGHTERS_TO_NEW_CARRIERS, true);
    final var fighters = create(british, fighter, 1);
    final var carriers = create(british, carrier, 1);
    when(delegate.getBridge().getRemotePlayer().getNumberOfFightersToMoveToNewCarrier(any(), any()))
        .thenAnswer(invocation -> invocation.<Collection<Unit>>getArgument(0));

    assertValid(delegate.placeUnits(fighters, uk, NOT_BID));
    assertValid(delegate.placeUnits(carriers, northSea, NOT_BID));

    // Sanity check: the fighter has been moved from UK to the North Sea Zone (onto the carrier).
    assertThat(uk.getMatches(Matches.unitIsOfType(fighter))).isEmpty();
    assertThat(northSea.getMatches(Matches.unitIsOfType(fighter)))
        .containsExactlyElementsOf(fighters);

    final List<UndoablePlacement> placements = delegate.getMovesMade();
    assertThat(placements).hasSize(2);
    final UndoablePlacement fighterPlacement = placements.get(0);
    final UndoablePlacement carrierPlacement = placements.get(1);
    assertThat(fighterPlacement.getCanUndo()).isFalse();
    assertThat(carrierPlacement.getCanUndo()).isTrue();

    // Attempting to undo the fighter placement first must fail with an informative reason rather
    // than corrupt the unit collection.
    final String reason = delegate.undoMove(fighterPlacement.getIndex());
    assertThat(reason).isNotNull();
    assertThat(reason).contains("must be undone first");
    assertThat(delegate.getMovesMade()).hasSize(2);

    // Undoing the carrier first puts the fighter back in UK and clears the dependency.
    assertThat(delegate.undoMove(carrierPlacement.getIndex())).isNull();
    assertThat(uk.getMatches(Matches.unitIsOfType(fighter))).containsExactlyElementsOf(fighters);
    assertThat(northSea.getMatches(Matches.unitIsOfType(carrier))).isEmpty();
    assertThat(delegate.getMovesMade()).hasSize(1);
    assertThat(delegate.getMovesMade().get(0).getCanUndo()).isTrue();

    // Now the fighter placement undoes cleanly.
    assertThat(delegate.undoMove(fighterPlacement.getIndex())).isNull();
    assertThat(uk.getMatches(Matches.unitIsOfType(fighter))).isEmpty();
    assertThat(delegate.getMovesMade()).isEmpty();
  }

  @Test
  void placementsAreUndoneAfterTextSaveAsWithoutIt() throws Exception {
    advanceToStep(delegate.getBridge(), "britishPlace");
    gameData.getProperties().set(MOVE_EXISTING_FIGHTERS_TO_NEW_CARRIERS, true);
    when(delegate.getBridge().getRemotePlayer().getNumberOfFightersToMoveToNewCarrier(any(), any()))
        .thenAnswer(invocation -> invocation.<Collection<Unit>>getArgument(0));
    // the carrier takes the fighter along, so the fighter can only be undone after it
    assertValid(delegate.placeUnits(create(british, fighter, 1), uk, NOT_BID));
    assertValid(delegate.placeUnits(create(british, carrier, 1), northSea, NOT_BID));

    final byte[] save = IoUtils.writeToMemory(os -> GameDataManager.saveGame(os, gameData));
    final GameData reloaded = IoUtils.readFromMemory(save, GameDataManager::loadGame).orElseThrow();
    GameDataOracle.readDelegatesFromText(reloaded);
    final PlaceDelegate reloadedDelegate = GameDataTestUtil.placeDelegate(reloaded);
    reloadedDelegate.setDelegateBridgeAndPlayer(
        newDelegateBridge(GameDataTestUtil.british(reloaded)));
    reloadedDelegate.start();

    // the fighter, which is refused, then the carrier, then the fighter
    for (final int index : List.of(0, 1, 0)) {
      assertThat(reloadedDelegate.undoMove(index)).isEqualTo(delegate.undoMove(index));
      assertThat(
              ObjectGraphDiff.between(
                  List.of(gameData, delegate.saveState()),
                  List.of(reloaded, reloadedDelegate.saveState()),
                  // the mocked bridge writes no history
                  "GameData.gameHistory",
                  // saves leave out the values from the map
                  "GameData.attachmentOrderAndValues",
                  // another type of map after loading, with the same content
                  "AllianceTracker.alliances"))
          .isEmpty();
    }
    assertThat(reloadedDelegate.getMovesMade()).isEmpty();
  }

  // Regression test for https://github.com/triplea-game/triplea/issues/9165.
  // Exercises freePlacementCapacity's split-placements pass: a prior sea-zone placement that
  // exceeds a sibling producer's capacity must be split across producers, freeing up production
  // for a new placement at the original producer.
  @Test
  void testFreePlacementCapacitySplitsPriorPlacementAcrossNeighborProducers() {
    advanceToStep(delegate.getBridge(), "britishPlace");
    final Territory eastCanadaSeaZone =
        gameData.getMap().getTerritoryOrNull("East Canada Sea Zone");
    assertThat(eastCanadaSeaZone).isNotNull();

    eastCanada.getUnitCollection().addAll(create(british, factory, 1));
    // Seed East Canada at 1 of 2 capacity so a 2-transport placement won't fit whole and falls
    // into the split pass. Use a mutable map: subsequent placements update it via put().
    delegate.setProduced(new HashMap<>(Map.of(eastCanada, create(british, infantry, 1))));

    assertValid(delegate.placeUnits(create(british, transport, 2), eastCanadaSeaZone, NOT_BID));
    final List<UndoablePlacement> afterTransports = delegate.getMovesMade();
    assertThat(afterTransports).hasSize(1);
    assertThat(afterTransports.get(0).getProducerTerritory()).isEqualTo(westCanada);
    assertThat(afterTransports.get(0).getUnits()).hasSize(2);

    final PlaceableUnits placeable =
        delegate.getPlaceableUnits(create(british, infantry, 1), westCanada);
    assertEquals(1, placeable.getMaxUnits());

    assertValid(delegate.placeUnits(create(british, infantry, 1), westCanada, NOT_BID));

    assertThat(westCanada.getMatches(Matches.unitIsOfType(infantry))).hasSize(1);

    final List<UndoablePlacement> seaPlacementsAfter =
        delegate.getMovesMade().stream()
            .filter(p -> p.getPlaceTerritory().equals(eastCanadaSeaZone))
            .collect(Collectors.toList());
    assertThat(seaPlacementsAfter).hasSize(2);
    final Set<Territory> producers =
        seaPlacementsAfter.stream()
            .map(UndoablePlacement::getProducerTerritory)
            .collect(Collectors.toSet());
    assertThat(producers).containsExactlyInAnyOrder(westCanada, eastCanada);
  }

  @Test
  void historyKeepsTheUnitsThatWereNotPlaced() {
    final IDelegateHistoryWriter history = mock(IDelegateHistoryWriter.class);
    when(delegate.getBridge().getHistoryWriter()).thenReturn(history);
    final List<Unit> unitsToPlace = List.copyOf(british.getUnits());

    delegate.end();

    final ArgumentCaptor<Object> shown = ArgumentCaptor.forClass(Object.class);
    verify(history).startEvent(endsWith("were produced but were not placed"), shown.capture());
    assertThat(british.getUnits()).isEmpty();
    assertThat(shown.getValue()).isEqualTo(unitsToPlace);
  }
}
