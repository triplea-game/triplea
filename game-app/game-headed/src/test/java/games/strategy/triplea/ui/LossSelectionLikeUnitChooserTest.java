package games.strategy.triplea.ui;

import static games.strategy.triplea.delegate.GameDataTestUtil.battleship;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.destroyer;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.ResourceLoader;
import games.strategy.triplea.delegate.data.CasualtyList;
import games.strategy.triplea.ui.panels.map.LossSelection;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Random;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The battle card and the battle window must report the same losses to the game. */
class LossSelectionLikeUnitChooserTest {
  private final GameData gameData = TestMapGameData.REVISED.getGameData();
  private final GamePlayer british = british(gameData);

  @ParameterizedTest
  @ValueSource(ints = {1, 2, 3, 4, 5, 6, 7, 8})
  void suggestedLossesAreReportedAlike(final int seed) {
    final Random random = new Random(seed);
    final List<Unit> battleships = battleship(gameData).create(3, british);
    battleships.get(0).setHits(random.nextInt(2));
    final List<Unit> units = new ArrayList<>(battleships);
    units.addAll(destroyer(gameData).create(2, british));
    units.addAll(fighter(gameData).create(2, british));
    final List<Unit> killed = new ArrayList<>();
    final List<Unit> damaged = new ArrayList<>();
    for (final Unit unit : units) {
      final int hitsLeft = unit.getUnitAttachment().getHitPoints() - unit.getHits();
      final int hits = random.nextInt(hitsLeft + 1);
      if (hits == hitsLeft) {
        killed.add(unit);
      }
      if (hitsLeft == 2 && hits > 0) {
        damaged.add(unit);
      }
    }
    final int hits = killed.size() + damaged.size();
    final CasualtyList suggested = new CasualtyList(killed, damaged);

    final LossSelection losses = new LossSelection(units, Map.of(), hits, british, suggested, true);
    final UnitChooser chooser =
        new UnitChooser(units, suggested, Map.of(), false, false, true, givenUiContext());
    chooser.setMax(hits);

    assertThat(losses.getCasualties().getKilled())
        .containsExactlyInAnyOrderElementsOf(chooser.getSelected(false));
    assertThat(losses.getCasualties().getDamaged())
        .containsExactlyInAnyOrderElementsOf(chooser.getSelectedDamagedMultipleHitPointUnits());
  }

  private static UiContext givenUiContext() {
    final UiContext uiContext = mock(UiContext.class);
    final ResourceLoader resourceLoader = mock(ResourceLoader.class);
    when(resourceLoader.loadPropertyFile(any())).thenReturn(new Properties());
    when(uiContext.getResourceLoader()).thenReturn(resourceLoader);
    final TooltipProperties tooltipProperties = new TooltipProperties(uiContext);
    when(uiContext.getTooltipProperties()).thenReturn(tooltipProperties);
    return uiContext;
  }
}
