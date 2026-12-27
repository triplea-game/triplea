package games.strategy.triplea.ui.history;

import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.GameDataUtils;
import games.strategy.engine.history.EventChild;
import games.strategy.engine.history.HistoryNode;
import games.strategy.engine.history.HistoryWriter;
import games.strategy.triplea.image.UnitImageFactory;
import games.strategy.triplea.ui.TooltipProperties;
import games.strategy.triplea.ui.UiContext;
import games.strategy.triplea.ui.panels.map.MapPanel;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import javax.swing.ImageIcon;
import javax.swing.tree.TreeNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.triplea.java.collections.IntegerMap;

/** Regression test for https://github.com/triplea-game/triplea/issues/4717 */
final class HistoryDetailsPanelTest {
  private static final String ATTACK = "Germans attack with 1 battleship";
  private static final String HIT = "Germans battleship is damaged";

  private final GameData data = TestMapGameData.REVISED.getGameData();
  private Unit battleship;

  @BeforeEach
  void recordBattle() {
    final Territory germany = territory("Germany", data);
    battleship =
        data.getUnitTypeList().getUnitTypeOrThrow("battleship").create(1, germans(data)).get(0);

    // Changes reach the game data only while the history is seeking, as it is in the UI
    data.getHistory().enableSeeking(null);
    final HistoryWriter writer = data.getHistory().getHistoryWriter();
    writer.startNextStep("germansCombat", "battle", germans(data), "Combat");
    writer.startEvent("setup");
    writer.addChange(ChangeFactory.addUnits(germany, List.of(battleship)));
    writer.startEvent("battle");
    writer.addChildToEvent(new EventChild(ATTACK, List.of(battleship)));
    writer.addChange(
        ChangeFactory.unitsHit(
            new IntegerMap<>(Map.of(battleship, 1)), Collections.singleton(germany)));
    writer.addChildToEvent(new EventChild(HIT, List.of(battleship)));
  }

  @Test
  void attackersAreShownAsTheyWereWhenTheyAttacked() {
    assertThat(shownAsDamaged(data, ATTACK)).isFalse();
    assertThat(battleship.getHits())
        .as("the map still shows the state after the battle")
        .isEqualTo(1);
  }

  @Test
  void entriesAfterTheHitShowTheDamage() {
    assertThat(shownAsDamaged(data, HIT)).isTrue();
  }

  @Test
  void attackersAreShownUndamagedInACopyOfTheGame() {
    final GameData copy =
        GameDataUtils.cloneGameData(
                data,
                GameDataManager.Options.builder()
                    .withHistoryCopyMode(GameDataManager.Options.HistoryCopyMode.DEEP)
                    .withDelegates(true)
                    .build())
            .orElseThrow();
    copy.getHistory().enableSeeking(null);

    assertThat(shownAsDamaged(copy, ATTACK)).isFalse();
    assertThat(shownAsDamaged(copy, HIT)).isTrue();
  }

  /** Selects the entry as the history tree does, and returns how its unit icon was drawn. */
  private static boolean shownAsDamaged(final GameData gameData, final String title) {
    final UiContext uiContext = mock(UiContext.class, RETURNS_DEEP_STUBS);
    when(uiContext.getMapData().shouldDrawUnit(anyString())).thenReturn(true);
    when(uiContext.getResourceLoader().loadPropertyFile(anyString())).thenReturn(new Properties());
    final TooltipProperties tooltips = new TooltipProperties(uiContext);
    when(uiContext.getTooltipProperties()).thenReturn(tooltips);
    final UnitImageFactory images = mock(UnitImageFactory.class);
    when(images.getIcon(any())).thenReturn(new ImageIcon());
    when(uiContext.getUnitImageFactory()).thenReturn(images);
    final MapPanel mapPanel = mock(MapPanel.class);
    when(mapPanel.getUiContext()).thenReturn(uiContext);

    final HistoryNode node = findNode(gameData, title);
    gameData.getHistory().gotoStartOfNode(node);
    new HistoryDetailsPanel(gameData, mapPanel).render(node);

    final ArgumentCaptor<UnitImageFactory.ImageKey> key =
        ArgumentCaptor.forClass(UnitImageFactory.ImageKey.class);
    verify(images, atLeastOnce()).getIcon(key.capture());
    return key.getValue().isDamaged();
  }

  private static HistoryNode findNode(final GameData gameData, final String title) {
    final HistoryNode root = (HistoryNode) gameData.getHistory().getRoot();
    return Collections.list(root.preorderEnumeration()).stream()
        .map((TreeNode node) -> (HistoryNode) node)
        .filter(node -> node.getTitle().equals(title))
        .findFirst()
        .orElseThrow();
  }
}
