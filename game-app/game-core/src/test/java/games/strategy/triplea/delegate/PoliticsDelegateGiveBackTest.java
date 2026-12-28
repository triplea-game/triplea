package games.strategy.triplea.delegate;

import static games.strategy.triplea.delegate.GameDataTestUtil.aaGun;
import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.americans;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.chinese;
import static games.strategy.triplea.delegate.GameDataTestUtil.factory;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.removeFrom;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** In Pact of Steel 2, allies give back each other's original territories. */
class PoliticsDelegateGiveBackTest {
  private final GameData gameData = TestMapGameData.PACT_OF_STEEL_2.getGameData();
  private final GamePlayer americans = americans(gameData);
  private final GamePlayer british = british(gameData);
  private final Territory india = territory("India", gameData);

  @BeforeEach
  void americansOwnOriginallyBritishIndia() {
    gameData.performChange(OriginalOwnerTracker.addOriginalOwnerChange(india, british));
    removeFrom(india, List.copyOf(india.getUnits()));
    india.setOwner(americans);
  }

  @Test
  void givingBackTerritoryHandsOverItsImmobileInfrastructure() {
    final Unit factory = factory(gameData).create(1, americans).get(0);
    addTo(india, List.of(factory));

    endPoliticsStep();

    assertThat(india.getOwner()).isEqualTo(british);
    assertThat(factory.getOwner()).isEqualTo(british);
  }

  @Test
  void givingBackTerritoryLeavesOtherUnitsWithTheirOwner() {
    final Unit americanInfantry = infantry(gameData).create(1, americans).get(0);
    final Unit americanAaGun = aaGun(gameData).create(1, americans).get(0);
    final Unit chineseFactory = factory(gameData).create(1, chinese(gameData)).get(0);
    addTo(india, List.of(americanInfantry, americanAaGun, chineseFactory));

    endPoliticsStep();

    assertThat(india.getOwner()).isEqualTo(british);
    assertThat(americanInfantry.getOwner()).isEqualTo(americans);
    assertThat(americanAaGun.getOwner()).isEqualTo(americans);
    assertThat(chineseFactory.getOwner()).isEqualTo(chinese(gameData));
  }

  @Test
  void givingBackTerritoryLeavesCargoThatCannotMoveByItselfWithItsOwner() throws Exception {
    final Unit cargo = factory(gameData).create(1, americans).get(0);
    cargo.getUnitAttachment().getPropertyOrThrow("isLandTransportable").setValue(true);
    addTo(india, List.of(cargo));

    endPoliticsStep();

    assertThat(india.getOwner()).isEqualTo(british);
    assertThat(cargo.getOwner()).isEqualTo(americans);
  }

  private void endPoliticsStep() {
    final PoliticsDelegate politicsDelegate = new PoliticsDelegate();
    politicsDelegate.initialize("politics", "Politics");
    politicsDelegate.setDelegateBridgeAndPlayer(newDelegateBridge(americans));
    politicsDelegate.end();
  }
}
