package games.strategy.triplea.ui.panel.move;

import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.player.PlayerBridge;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import games.strategy.triplea.image.UnitImageFactory;
import games.strategy.triplea.planner.TurnPlanner;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.ui.MouseDetails;
import games.strategy.triplea.ui.TripleAFrame;
import games.strategy.triplea.ui.UiContext;
import games.strategy.triplea.ui.panels.map.MapPanel;
import games.strategy.triplea.ui.panels.map.UnitSelectionListener;
import games.strategy.triplea.xml.TestMapGameData;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import javax.swing.JButton;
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

  @BeforeEach
  void startMoveStep() throws Exception {
    final UiContext uiContext = mock(UiContext.class);
    when(uiContext.getUnitImageFactory()).thenReturn(mock(UnitImageFactory.class));
    when(mapPanel.getUiContext()).thenReturn(uiContext);
    when(mapPanel.getData()).thenReturn(gameData);
    doAnswer(
            invocation -> {
              final List<Unit> units = invocation.getArgument(0);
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
    final TurnPlanner turnPlanner = mock(TurnPlanner.class);
    when(turnPlanner.getMakeAllButton()).thenReturn(new JButton());
    when(frame.getTurnPlanner()).thenReturn(turnPlanner);
    final PlayerBridge bridge = mock(PlayerBridge.class);
    when(bridge.getRemoteDelegate()).thenReturn(mock(IMoveDelegate.class));

    movePanel = new MovePanel(frame);
    movePanel.display(germans);
    moveStep = new Thread(() -> movePanel.waitForMove(bridge));
    moveStep.start();
    final ArgumentCaptor<UnitSelectionListener> listener =
        ArgumentCaptor.forClass(UnitSelectionListener.class);
    verify(mapPanel, timeout(5000)).addUnitSelectionListener(listener.capture());
    map = listener.getValue();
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
    while (!gameData.getSequence().getStep().getName().equals("germanCombatMove")) {
      gameData.getSequence().next();
    }
    pressHighlightKey();
    assertThat(highlightedUnits).isNotEmpty();

    SwingUtilities.invokeAndWait(movePanel::undoMoveSpecific);
    assertThat(highlightedUnits).isEmpty();

    pressHighlightKey();
    assertThat(highlightedUnits).isNotEmpty();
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
    final MouseEvent event =
        new MouseEvent(
            new JPanel(), MouseEvent.MOUSE_RELEASED, 0, modifiers, 0, 0, 1, false, button);
    SwingUtilities.invokeAndWait(
        () -> map.unitsSelected(units, germany, new MouseDetails(event, 0, 0)));
  }
}
