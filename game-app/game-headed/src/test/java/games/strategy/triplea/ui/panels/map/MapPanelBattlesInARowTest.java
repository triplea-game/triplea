package games.strategy.triplea.ui.panels.map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.image.MapImage;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.ui.UiContext;
import games.strategy.triplea.ui.mapdata.MapData;
import games.strategy.ui.ImageScrollModel;
import games.strategy.ui.ImageScrollerSmallView;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.triplea.swing.SwingAction;
import org.triplea.test.common.swing.DisabledInHeadlessGraphicsEnvironment;

// the map asks for the position of the mouse
@ExtendWith(DisabledInHeadlessGraphicsEnvironment.class)
class MapPanelBattlesInARowTest extends AbstractClientSettingTestCase {
  private final Territory first = mock(Territory.class);
  private final Territory second = mock(Territory.class);
  private final List<Territory> fought = new CopyOnWriteArrayList<>();
  private MapPanel mapPanel;

  @BeforeEach
  void setUp() {
    ClientSetting.showBattlesOnMap.setValue(true);
    ClientSetting.playBattlesInARow.setValue(true);
    final MapData mapData = mock(MapData.class);
    when(mapData.getMapDimensions()).thenReturn(new Dimension(4000, 2000));
    when(mapData.getCenter(first)).thenReturn(new Point(1000, 1000));
    when(mapData.getCenter(second)).thenReturn(new Point(2500, 900));
    when(mapData.getBoundingRect(any(Territory.class))).thenReturn(new Rectangle(0, 0, 400, 200));
    final MapImage mapImage = mock(MapImage.class);
    when(mapImage.getSmallMapImage())
        .thenReturn(new BufferedImage(10, 10, BufferedImage.TYPE_INT_ARGB));
    final UiContext uiContext = mock(UiContext.class);
    when(uiContext.getMapData()).thenReturn(mapData);
    when(uiContext.getMapImage()).thenReturn(mapImage);
    when(uiContext.getScale()).thenReturn(0.5);
    final ImageScrollModel model = new ImageScrollModel();
    model.setMaxBounds(4000, 2000);
    mapPanel =
        new MapPanel(new GameData(), mock(ImageScrollerSmallView.class), uiContext, model, () -> 1);
    mapPanel.setSize(1000, 800);
    mapPanel.setScale(0.5);
  }

  @Test
  void theMapZoomsInOnTheNextBattleAndBackAfterTheLast() throws Exception {
    SwingAction.invokeAndWait(
        () -> {
          mapPanel.chooseBattle(List.of(battle(first), battle(second)), this::fight);
          mapPanel.waitingBattleStarted(first, BattleType.NORMAL);
          mapPanel.chooseBattle(List.of(battle(second)), this::fight);
        });

    await().until(() -> !fought.isEmpty());
    assertThat(fought).containsExactly(second);
    assertThat(mapPanel.getScale()).isEqualTo(1);
    assertThat(mapPanel.getXOffset() + 500).isEqualTo(2500);
    assertThat(mapPanel.getYOffset() + 400).isEqualTo(900);

    SwingAction.invokeAndWait(mapPanel::clearWaitingBattles);
    assertThat(mapPanel.getScale()).isEqualTo(0.5);
    assertThat(mapPanel.getXOffset() + 1000).isCloseTo(2500, within(1));
  }

  @Test
  void theResultOfABattleIsInViewBeforeTheMapMovesOn() throws Exception {
    final BattleCard card =
        new BattleCard(
            first,
            "Germans",
            "Russians",
            List.of(),
            List.of(),
            Map.of(),
            false,
            (side, units) -> 0);
    card.keep();
    SwingAction.invokeAndWait(
        () -> {
          mapPanel.waitingBattleStarted(first, BattleType.NORMAL);
          mapPanel.setBattleCards(List.of(card));
          mapPanel.chooseBattle(List.of(battle(second)), this::fight);
          card.end("Germans win", 0);
          card.advance(BattleCard.SHRINK_AFTER_MS);
          mapPanel.setBattleCards(List.of(card));
        });

    assertThat(card.isBadge()).isTrue();
    Thread.sleep(WaitingBattles.RESULT_SHOWN_MS / 2);
    assertThat(mapPanel.getXOffset() + 500).as("still at the first battle").isLessThan(1500);

    await().until(() -> !fought.isEmpty());
    assertThat(mapPanel.getXOffset() + 500).isEqualTo(2500);
    assertThat(card.isBadge()).isTrue();
  }

  @Test
  void theNextBattleWaitsWhileTheCardsAreHidden() throws Exception {
    SwingAction.invokeAndWait(
        () -> {
          mapPanel.chooseBattle(List.of(battle(first), battle(second)), this::fight);
          mapPanel.waitingBattleStarted(first, BattleType.NORMAL);
          mapPanel.setBattleOddsCardsVisible(false);
          mapPanel.chooseBattle(List.of(battle(second)), this::fight);
        });

    Thread.sleep(WaitingBattles.STARTS_BY_ITSELF_MS + 300);
    assertThat(fought).isEmpty();
    assertThat(mapPanel.getXOffset() + 500).isLessThan(1500);

    SwingAction.invokeAndWait(() -> mapPanel.setBattleOddsCardsVisible(true));
    await().until(() -> !fought.isEmpty());
  }

  @Test
  void theMapStaysWhereItIsForABattleWellInView() throws Exception {
    SwingAction.invokeAndWait(
        () -> {
          mapPanel.setTopLeft(300, 300);
          mapPanel.centerUnlessWellInView(first);
          assertThat(mapPanel.getXOffset()).isEqualTo(300);

          mapPanel.setTopLeft(900, 300);
          assertThat(mapPanel.isShowing(first)).as("at the edge").isTrue();
          mapPanel.centerUnlessWellInView(first);
          assertThat(mapPanel.getXOffset() + 1000).isEqualTo(1000);
        });
  }

  @Test
  void theMapKeepsItsZoomForBattlesInTheWindow() throws Exception {
    ClientSetting.showBattlesOnMap.setValue(false);

    SwingAction.invokeAndWait(() -> mapPanel.waitingBattleStarted(first, BattleType.NORMAL));

    Thread.sleep(500);
    assertThat(mapPanel.getScale()).isEqualTo(0.5);
  }

  private void fight(final WaitingBattle battle) {
    fought.add(battle.territory());
    mapPanel.waitingBattleStarted(battle.territory(), battle.type());
  }

  private static WaitingBattle battle(final Territory territory) {
    return new WaitingBattle(territory, BattleType.NORMAL, null, List.of(), List.of());
  }
}
