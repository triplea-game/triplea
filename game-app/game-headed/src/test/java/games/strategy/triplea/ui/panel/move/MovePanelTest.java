package games.strategy.triplea.ui.panel.move;

import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.GameDataTestUtil.transport;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.player.PlayerBridge;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import games.strategy.triplea.image.UnitImageFactory;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.ui.MouseDetails;
import games.strategy.triplea.ui.TripleAFrame;
import games.strategy.triplea.ui.UiContext;
import games.strategy.triplea.ui.panels.map.MapPanel;
import games.strategy.triplea.ui.panels.map.MapSelectionListener;
import games.strategy.triplea.ui.panels.map.UnitSelectionListener;
import games.strategy.triplea.xml.TestMapGameData;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JRootPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockMakers;

final class MovePanelTest extends AbstractClientSettingTestCase {
  private final GameData gameData = TestMapGameData.WW2V3_1941.getGameData();
  private final GamePlayer germans = gameData.getPlayerList().getPlayerId("Germans");
  private final Territory germany = territory("Germany", gameData);
  private final MapPanel mapPanel = mock(MapPanel.class);

  /** The units shown at the cursor, which are all selected units while it is in Germany. */
  private final List<Unit> unitsAtCursor = new ArrayList<>();

  private final JRootPane rootPane = new JRootPane();
  private Collection<Collection<Unit>> highlightedUnits = List.of();

  private MovePanel movePanel;
  private Thread moveStep;
  private UnitSelectionListener map;
  private MapSelectionListener mouse;
  private final CompletableFuture<List<MoveDescription>> moves = new CompletableFuture<>();

  @BeforeEach
  void startMoveStep() throws Exception {
    final UiContext uiContext = mock(UiContext.class);
    when(uiContext.getUnitImageFactory()).thenReturn(mock(UnitImageFactory.class));
    when(mapPanel.getUiContext()).thenReturn(uiContext);
    when(mapPanel.getData()).thenReturn(gameData);
    doAnswer(
            invocation -> {
              final Collection<Unit> units = invocation.getArgument(0);
              unitsAtCursor.clear();
              if (units != null) {
                unitsAtCursor.addAll(units);
              }
              return null;
            })
        .when(mapPanel)
        .setMouseShadowUnits(any());
    doAnswer(
            invocation -> {
              highlightedUnits = invocation.getArgument(0);
              return null;
            })
        .when(mapPanel)
        .setUnitHighlight(any());
    final TripleAFrame frame =
        mock(TripleAFrame.class, withSettings().mockMaker(MockMakers.INLINE));
    when(frame.getMapPanel()).thenReturn(mapPanel);
    when(frame.getRootPane()).thenReturn(rootPane);
    final PlayerBridge bridge = mock(PlayerBridge.class);
    when(bridge.getRemoteDelegate()).thenReturn(mock(IMoveDelegate.class));

    movePanel = new MovePanel(frame);
    movePanel.display(germans);
    moveStep = new Thread(() -> moves.complete(movePanel.waitForMove(bridge)));
    moveStep.start();
    final ArgumentCaptor<UnitSelectionListener> listener =
        ArgumentCaptor.forClass(UnitSelectionListener.class);
    verify(mapPanel, timeout(5000)).addUnitSelectionListener(listener.capture());
    map = listener.getValue();
    final ArgumentCaptor<MapSelectionListener> mouseListener =
        ArgumentCaptor.forClass(MapSelectionListener.class);
    // The unit scroller adds one too, before the panel does.
    verify(mapPanel, times(2)).addMapSelectionListener(mouseListener.capture());
    mouse = mouseListener.getValue();
  }

  @AfterEach
  void endMoveStep() {
    moveStep.interrupt();
  }

  @Test
  void altRightClickNextToTheUnitsDeselectsTheLastTen() throws Exception {
    final List<Unit> infantry = infantry(gameData).create(12, germans);
    germany.getUnitCollection().addAll(infantry);
    click(infantry, MouseEvent.BUTTON1, InputEvent.CTRL_DOWN_MASK);
    assertThat(unitsAtCursor).isEqualTo(infantry);

    click(List.of(), MouseEvent.BUTTON3, InputEvent.ALT_DOWN_MASK);

    assertThat(unitsAtCursor).isEqualTo(infantry.subList(0, 2));
  }

  @Test
  void altRightClickDeselectsAllWhenFewerThanTenAreSelected() throws Exception {
    final List<Unit> infantry = infantry(gameData).create(3, germans);
    germany.getUnitCollection().addAll(infantry);
    click(infantry, MouseEvent.BUTTON1, InputEvent.CTRL_DOWN_MASK);
    assertThat(unitsAtCursor).isEqualTo(infantry);

    click(List.of(), MouseEvent.BUTTON3, InputEvent.ALT_DOWN_MASK);

    assertThat(unitsAtCursor).isEmpty();
  }

  @Test
  void rightClickNextToTheUnitsDeselectsTheLastOne() throws Exception {
    final List<Unit> infantry = infantry(gameData).create(3, germans);
    germany.getUnitCollection().addAll(infantry);
    click(infantry, MouseEvent.BUTTON1, InputEvent.CTRL_DOWN_MASK);

    click(List.of(), MouseEvent.BUTTON3, 0);

    assertThat(unitsAtCursor).isEqualTo(infantry.subList(0, 2));
  }

  @Test
  void undoingMoveClearsHighlightAndNextPressOfHighlightKeyShowsItAgain() throws Exception {
    startGermanCombatMove();
    pressHighlightKey();
    assertThat(highlightedUnits).isNotEmpty();

    SwingUtilities.invokeAndWait(movePanel::undoMoveSpecific);
    assertThat(highlightedUnits).isEmpty();

    pressHighlightKey();
    assertThat(highlightedUnits).isNotEmpty();
  }

  @Test
  void clickBeyondTheSeaLoadsSailsAndUnloads() throws Exception {
    ClientSetting.crossSeaInOneMove.setValue(true);
    startGermanCombatMove();
    final Territory sz5 = territory("5 Sea Zone", gameData);
    final Territory sz6 = territory("6 Sea Zone", gameData);
    final Territory unitedKingdom = territory("United Kingdom", gameData);
    removeAllUnits(sz5);
    removeAllUnits(sz6);
    final List<Unit> infantry = infantry(gameData).create(2, germans);
    germany.getUnitCollection().addAll(infantry);
    final Unit transport = transport(gameData).create(germans);
    sz5.getUnitCollection().add(transport);

    click(infantry, MouseEvent.BUTTON1, InputEvent.CTRL_DOWN_MASK);
    moveMouseTo(unitedKingdom);
    assertThat(unitsAtCursor).containsExactlyInAnyOrderElementsOf(infantry);
    click(List.of(), unitedKingdom, MouseEvent.BUTTON1, 0);

    assertThat(moves.get(5, TimeUnit.SECONDS))
        .extracting(MoveDescription::getRoute)
        .containsExactly(
            new Route(germany, sz5), new Route(sz5, sz6), new Route(sz6, unitedKingdom));
  }

  @Test
  void withTheSettingOffTransportsAreNeitherPickedNorLoaded() throws Exception {
    startGermanCombatMove();
    final Territory sz5 = territory("5 Sea Zone", gameData);
    final Territory sz6 = territory("6 Sea Zone", gameData);
    removeAllUnits(sz5);
    removeAllUnits(sz6);
    final List<Unit> infantry = infantry(gameData).create(1, germans);
    germany.getUnitCollection().addAll(infantry);
    final Unit transport = transport(gameData).create(germans);
    sz5.getUnitCollection().add(transport);

    click(infantry, MouseEvent.BUTTON1, InputEvent.CTRL_DOWN_MASK);
    click(List.of(transport), sz5, MouseEvent.BUTTON1, InputEvent.CTRL_DOWN_MASK);
    assertThat(highlightedUnits).isEmpty();
    moveMouseTo(sz6);
    assertThat(unitsAtCursor).isEmpty();
    click(List.of(), sz6, MouseEvent.BUTTON1, 0);

    assertThat(moves).isNotDone();
  }

  @Test
  void ctrlClickedTransportIsHighlightedAndLoaded() throws Exception {
    ClientSetting.crossSeaInOneMove.setValue(true);
    startGermanCombatMove();
    final Territory sz5 = territory("5 Sea Zone", gameData);
    removeAllUnits(sz5);
    final List<Unit> infantry = infantry(gameData).create(1, germans);
    germany.getUnitCollection().addAll(infantry);
    final List<Unit> transports = transport(gameData).create(2, germans);
    sz5.getUnitCollection().addAll(transports);
    final Unit picked = transports.getLast();

    click(infantry, MouseEvent.BUTTON1, InputEvent.CTRL_DOWN_MASK);
    moveMouseTo(sz5);
    click(List.of(picked), sz5, MouseEvent.BUTTON1, InputEvent.CTRL_DOWN_MASK);
    assertThat(highlightedUnits).containsExactly(List.of(picked));
    click(List.of(), sz5, MouseEvent.BUTTON1, 0);

    assertThat(moves.get(5, TimeUnit.SECONDS))
        .extracting(MoveDescription::getUnitsToSeaTransports)
        .containsExactly(Map.of(infantry.getFirst(), picked));
    assertThat(highlightedUnits).isEmpty();
  }

  @Test
  void clickOnEarlierWaypointCancels() throws Exception {
    ClientSetting.crossSeaInOneMove.setValue(true);
    startGermanCombatMove();
    final Territory sz5 = territory("5 Sea Zone", gameData);
    final Territory sz6 = territory("6 Sea Zone", gameData);
    removeAllUnits(sz5);
    removeAllUnits(sz6);
    final List<Unit> infantry = infantry(gameData).create(1, germans);
    germany.getUnitCollection().addAll(infantry);
    final Unit transport = transport(gameData).create(germans);
    sz5.getUnitCollection().add(transport);

    click(infantry, MouseEvent.BUTTON1, InputEvent.CTRL_DOWN_MASK);
    click(List.of(transport), sz5, MouseEvent.BUTTON1, InputEvent.CTRL_DOWN_MASK);
    click(List.of(), sz6, MouseEvent.BUTTON1, InputEvent.CTRL_DOWN_MASK);
    moveMouseTo(sz5);
    click(List.of(), sz5, MouseEvent.BUTTON1, 0);

    assertThat(movePanel.getFirstSelectedTerritory()).isEmpty();
    assertThat(moves).isNotDone();
  }

  @Test
  void cancellingForgetsTheCtrlClickedTransport() throws Exception {
    ClientSetting.crossSeaInOneMove.setValue(true);
    startGermanCombatMove();
    final Territory sz5 = territory("5 Sea Zone", gameData);
    final List<Unit> infantry = infantry(gameData).create(1, germans);
    germany.getUnitCollection().addAll(infantry);
    final Unit transport = transport(gameData).create(germans);
    sz5.getUnitCollection().add(transport);
    click(infantry, MouseEvent.BUTTON1, InputEvent.CTRL_DOWN_MASK);
    click(List.of(transport), sz5, MouseEvent.BUTTON1, InputEvent.CTRL_DOWN_MASK);

    SwingUtilities.invokeAndWait(movePanel::cancelMoveAction);

    assertThat(highlightedUnits).isEmpty();
  }

  private void startGermanCombatMove() {
    while (!gameData.getSequence().getStep().getName().equals("germanCombatMove")) {
      gameData.getSequence().next();
    }
  }

  private static void removeAllUnits(final Territory territory) {
    territory.getUnitCollection().removeAll(List.copyOf(territory.getUnits()));
  }

  private void moveMouseTo(final Territory territory) throws Exception {
    final MouseEvent event =
        new MouseEvent(new JPanel(), MouseEvent.MOUSE_MOVED, 0, 0, 0, 0, 0, false);
    SwingUtilities.invokeAndWait(() -> mouse.mouseMoved(territory, new MouseDetails(event, 0, 0)));
  }

  private void pressHighlightKey() throws Exception {
    final Object binding =
        rootPane
            .getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
            .get(KeyStroke.getKeyStroke(KeyEvent.VK_F, 0));
    SwingUtilities.invokeAndWait(
        () ->
            rootPane
                .getActionMap()
                .get(binding)
                .actionPerformed(new ActionEvent(rootPane, ActionEvent.ACTION_PERFORMED, "f")));
  }

  /** Clicks in Germany, on the units given or next to them. */
  private void click(final List<Unit> units, final int button, final int modifiers)
      throws Exception {
    click(units, germany, button, modifiers);
  }

  private void click(
      final List<Unit> units, final Territory territory, final int button, final int modifiers)
      throws Exception {
    final MouseEvent event =
        new MouseEvent(
            new JPanel(), MouseEvent.MOUSE_RELEASED, 0, modifiers, 0, 0, 1, false, button);
    SwingUtilities.invokeAndWait(
        () -> map.unitsSelected(units, territory, new MouseDetails(event, 0, 0)));
  }
}
