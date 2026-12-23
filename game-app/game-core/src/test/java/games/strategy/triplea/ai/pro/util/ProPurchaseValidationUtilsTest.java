package games.strategy.triplea.ai.pro.util;

import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.player.PlayerBridge;
import games.strategy.triplea.ai.pro.ProAi;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import org.junit.jupiter.api.Test;

class ProPurchaseValidationUtilsTest {
  private final GameData gameData = TestMapGameData.GLOBAL1940.getGameData();
  private final GamePlayer british = british(gameData);

  @Test
  void unitsCanBePlacedWhenMapHasPlaceDelegate() {
    assertThat(canInfantryBePlacedInUnitedKingdom()).isTrue();
  }

  /// In Global 1940, the British also have a place step that uses the 'placeNoAirCheck' delegate.
  @Test
  void unitsCanBePlacedWhenOnlyPlaceDelegateOfPlayerHasCustomName() {
    gameData.getDelegates().remove(gameData.getDelegate("place"));

    assertThat(canInfantryBePlacedInUnitedKingdom()).isTrue();
  }

  @Test
  void unitsCanNotBePlacedWhenPlayerHasNoPlaceDelegate() {
    gameData.getDelegates().remove(gameData.getDelegate("place"));
    gameData.getDelegates().remove(gameData.getDelegate("placeNoAirCheck"));

    assertThat(canInfantryBePlacedInUnitedKingdom()).isFalse();
  }

  private boolean canInfantryBePlacedInUnitedKingdom() {
    final PlayerBridge playerBridge = mock(PlayerBridge.class);
    when(playerBridge.getGameData()).thenReturn(gameData);
    final ProAi proAi = new ProAi("Test Name", "Test Player Label");
    proAi.initialize(playerBridge, british);
    proAi.initializeData();
    final Territory unitedKingdom = territory("United Kingdom", gameData);
    final List<Unit> units = infantry(gameData).createTemp(1, british);
    return ProPurchaseValidationUtils.canUnitsBePlaced(
        proAi.getProData(), units, british, unitedKingdom, unitedKingdom, false);
  }
}
