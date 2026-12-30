package games.strategy.triplea.ui;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.battleship;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.odds.calculator.PendingBattleSetup;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.ui.panels.map.BattleOddsCard;
import games.strategy.triplea.ui.panels.map.OpeningOdds;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OpeningOddsCalculatorTest extends AbstractClientSettingTestCase {
  private final GameData gameData = TestMapGameData.REVISED.getGameData();
  private final Territory seaZone = gameData.getMap().getTerritoryOrThrow("5 Sea Zone");
  private final List<Unit> attackers = battleship(gameData).create(1, germans(gameData));
  private final List<Unit> defenders = battleship(gameData).create(1, russians(gameData));
  private final Semaphore results = new Semaphore(0);
  private final OpeningOddsCalculator calculator =
      new OpeningOddsCalculator(gameData, results::release);

  @BeforeEach
  void setUp() {
    ClientSetting.popupBattleCalcSimulationCount.setValue(2000);
    addTo(seaZone, attackers);
    addTo(seaZone, defenders);
  }

  @AfterEach
  void tearDown() {
    calculator.shutDown();
  }

  @Test
  void theUnitsFightAsTheyWereWhenTheBattleBegan() throws Exception {
    final OpeningOdds odds = calculator.oddsOf(battle()).orElseThrow();
    attackers.getFirst().setHits(1);

    final double chance = calculate(odds).attackerWinChance();

    assertThat(chance).as("both without damage, and often both sink").isBetween(0.28, 0.42);
    assertThat(calculate(calculator.oddsOf(battle()).orElseThrow()).attackerWinChance())
        .as("the attacker has a hit now")
        .isLessThan(chance - 0.1);
    assertThat(attackers.getFirst().getHits()).isEqualTo(1);
  }

  @Test
  void aBattleThatDidNotChangeKeepsItsOdds() {
    final OpeningOdds odds = calculator.oddsOf(battle()).orElseThrow();

    assertThat(calculator.oddsOf(battle())).containsSame(odds);
  }

  @Test
  void noOddsForAPlayerWhoTurnedThemOff() {
    ClientSetting.popupBattleCalcSimulationCount.setValue(0);

    assertThat(calculator.oddsOf(battle())).isEmpty();
  }

  private BattleOddsCard calculate(final OpeningOdds odds) throws Exception {
    SwingUtilities.invokeAndWait(odds::askFor);
    assertThat(results.tryAcquire(30, TimeUnit.SECONDS)).isTrue();
    return odds.getResult().orElseThrow();
  }

  private PendingBattleSetup battle() {
    return new PendingBattleSetup(
        seaZone,
        germans(gameData),
        russians(gameData),
        attackers,
        defenders,
        List.of(),
        List.of(),
        false);
  }
}
