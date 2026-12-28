package games.strategy.triplea.ai.pro.util;

import static games.strategy.triplea.delegate.GameDataTestUtil.armour;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.UnitType;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.xml.TestMapGameData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class ProThreatUtilsTest {
  private final GameData gameData = TestMapGameData.LHTR.getGameData();
  private final Territory ukraine = territory("Ukraine S.S.R.", gameData);
  private final ProData proData = new ProData(true);

  @BeforeEach
  void initialize() {
    proData.initializeSimulation(
        Mockito.mock(games.strategy.triplea.ai.pro.AbstractProAi.class),
        gameData,
        russians(gameData));
  }

  private double reliefFromKilling(final UnitType type, final Territory where) {
    return ProThreatUtils.findThreatRelief(
        proData, russians(gameData), where, type.create(1, germans(gameData)));
  }

  @Test
  void killingATankRelievesFarMoreThanKillingInfantry() {
    assertThat(reliefFromKilling(armour(gameData), ukraine))
        .isGreaterThan(3 * reliefFromKilling(infantry(gameData), ukraine));
  }

  @Test
  void killingAFighterRelievesMoreThanKillingATank() {
    assertThat(reliefFromKilling(fighter(gameData), ukraine))
        .isGreaterThan(reliefFromKilling(armour(gameData), ukraine));
  }

  @Test
  void aUnitThatCannotAttackIsNoThreat() {
    assertThat(
            reliefFromKilling(
                games.strategy.triplea.delegate.GameDataTestUtil.aaGun(gameData), ukraine))
        .isZero();
  }
}
