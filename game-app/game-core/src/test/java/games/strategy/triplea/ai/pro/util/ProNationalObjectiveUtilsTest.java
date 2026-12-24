package games.strategy.triplea.ai.pro.util;

import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.GameDataUtils;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.xml.TestMapGameData;
import java.lang.ref.WeakReference;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class ProNationalObjectiveUtilsTest {
  // Germany's 5-PU objective needs 1 of Karelia S.S.R. and Caucasus, both Russian at the start.
  private final GameData gameData = TestMapGameData.WW2V3_1941.getGameData();
  private final Territory karelia = territory("Karelia S.S.R.", gameData);
  private final Territory brazil = territory("Brazil", gameData);

  @Test
  void territoryThatCompletesAnObjectiveIsWorthItsPus() {
    assertThat(valueInHardBeta(germans(gameData), karelia)).isEqualTo(5.0);
  }

  @Test
  void territoryThatDeniesAnEnemyObjectiveIsWorthItsPus() {
    assertThat(valueInHardBeta(russians(gameData), karelia)).isEqualTo(5.0);
  }

  @Test
  void territoryInNoObjectiveIsWorthNothing() {
    assertThat(valueInHardBeta(germans(gameData), brazil)).isZero();
  }

  @Test
  void stockHardIgnoresObjectives() {
    assertThat(ProNationalObjectiveUtils.value(new ProData(false), germans(gameData), karelia))
        .isZero();
  }

  @Test
  void purchaseSeesObjectivesOnTheSimulatedBoard() {
    final GameData simulated = clone(gameData);
    final Territory caucasus = territory("Caucasus", gameData);
    territory("Karelia S.S.R.", simulated).setOwner(germans(simulated));
    final ProData proData = new ProData(true);
    proData.initializeSimulation(null, simulated, germans(gameData));

    assertThat(ProNationalObjectiveUtils.value(proData, germans(gameData), caucasus))
        .as("the simulated capture of Karelia already completes the objective")
        .isZero();
  }

  @Test
  void simulatedBoardIsFreedOnceTheAiMovesOn() {
    final ProData proData = new ProData(true);
    final WeakReference<GameData> simulated = valueObjectivesOnClone(proData);

    proData.initializeSimulation(null, gameData, germans(gameData));

    await()
        .atMost(Duration.ofSeconds(20))
        .untilAsserted(
            () -> {
              System.gc();
              assertThat(simulated.get()).isNull();
            });
  }

  private double valueInHardBeta(final GamePlayer player, final Territory t) {
    final ProData proData = new ProData(true);
    proData.initializeSimulation(null, gameData, player);
    return ProNationalObjectiveUtils.value(proData, player, t);
  }

  private WeakReference<GameData> valueObjectivesOnClone(final ProData proData) {
    final GameData simulated = clone(gameData);
    proData.initializeSimulation(null, simulated, germans(simulated));
    ProNationalObjectiveUtils.value(proData, germans(simulated), karelia);
    return new WeakReference<>(simulated);
  }

  private static GameData clone(final GameData data) {
    return GameDataUtils.cloneGameData(
            data, GameDataManager.Options.builder().withDelegates(true).build())
        .orElseThrow();
  }
}
