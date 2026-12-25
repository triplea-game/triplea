package games.strategy.triplea.delegate;

import static games.strategy.triplea.Constants.PUS;
import static games.strategy.triplea.delegate.GameDataTestUtil.italians;
import static games.strategy.triplea.delegate.GameDataTestUtil.moveDelegate;
import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.DynamicallyModifiable;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.MutableProperty;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.display.IDisplay;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.player.Player;
import games.strategy.triplea.ResourceLoader;
import games.strategy.triplea.attachments.RulesAttachment;
import games.strategy.triplea.attachments.TriggerAttachment;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.stubbing.Answer;
import org.triplea.io.IoUtils;

/** Two triggers give the Italians 7 PUs each at their combat move. */
class BaseTripleADelegateTest extends AbstractClientSettingTestCase {
  private final GameData gameData = TestMapGameData.GLOBAL1940.getGameData();
  private final IDelegateBridge bridge = newBridge(gameData);
  private final int pusBefore = pus(gameData);
  private final AtomicReference<byte[]> save = new AtomicReference<>();

  /** Saves the game the first time it is called, like a player who saves at that moment. */
  private final Answer<Void> saveGame =
      invocation -> {
        if (save.get() == null) {
          save.set(IoUtils.writeToMemory(os -> GameDataManager.saveGame(os, gameData)));
        }
        return null;
      };

  /** Every trigger succeeds that has to roll. */
  private static IDelegateBridge newBridge(final GameData gameData) {
    final IDelegateBridge bridge = newDelegateBridge(italians(gameData));
    when(bridge.getRandom(anyInt(), any(), any(), anyString())).thenReturn(0);
    return bridge;
  }

  private static int pus(final GameData gameData) {
    return italians(gameData).getResources().getQuantity(PUS);
  }

  private static void set(
      final DynamicallyModifiable attachment, final String property, final String value)
      throws MutableProperty.InvalidValueException {
    attachment.getPropertyOrThrow(property).setValue(value);
  }

  @BeforeEach
  void addCondition() throws Exception {
    final RulesAttachment always =
        new RulesAttachment("conditionAttachmentAlways", italians(gameData), gameData);
    italians(gameData).addAttachment("conditionAttachmentAlways", always);
    set(always, "switch", "true");
  }

  private void addTriggers(final String when, final String property, final String value)
      throws Exception {
    for (final String name : new String[] {"triggerAttachmentOne", "triggerAttachmentTwo"}) {
      final TriggerAttachment trigger = new TriggerAttachment(name, italians(gameData), gameData);
      italians(gameData).addAttachment(name, trigger);
      set(trigger, "conditions", "conditionAttachmentAlways");
      set(trigger, "players", "Italians");
      set(trigger, "resource", PUS);
      set(trigger, "resourceCount", "7");
      set(trigger, "when", when);
      set(trigger, property, value);
    }
  }

  private static MoveDelegate startCombatMove(
      final GameData gameData, final IDelegateBridge bridge) {
    advanceToStep(bridge, "italiansCombatMove");
    final MoveDelegate delegate = moveDelegate(gameData);
    delegate.setDelegateBridgeAndPlayer(bridge);
    delegate.start();
    return delegate;
  }

  private GameData loadSave() throws Exception {
    return IoUtils.readFromMemory(save.get(), GameDataManager::loadGame).orElseThrow();
  }

  @Test
  void triggersBeforeTheStepFireOnceWhenGameSavedAtAChanceRollIsLoaded() throws Exception {
    addTriggers("before:italiansCombatMove", "chance", "1:2");
    final Player player = bridge.getRemotePlayer();
    doAnswer(saveGame).when(player).reportMessage(anyString(), anyString());

    startCombatMove(gameData, bridge);
    final GameData loaded = loadSave();
    startCombatMove(loaded, newBridge(loaded));

    assertThat(pus(gameData)).isEqualTo(pusBefore + 14);
    assertThat(pus(loaded)).isEqualTo(pusBefore + 14);
  }

  @Test
  void triggersAfterTheStepFireOnceWhenGameSavedAtAChanceRollIsLoaded() throws Exception {
    addTriggers("after:italiansCombatMove", "chance", "1:2");
    final Player player = bridge.getRemotePlayer();
    doAnswer(saveGame).when(player).reportMessage(anyString(), anyString());

    startCombatMove(gameData, bridge).end();
    final GameData loaded = loadSave();
    startCombatMove(loaded, newBridge(loaded)).end();

    assertThat(pus(gameData)).isEqualTo(pusBefore + 14);
    assertThat(pus(loaded)).isEqualTo(pusBefore + 14);
  }

  @Test
  void triggersFireOnceWhenGameSavedAtTheirNotificationIsLoaded() throws Exception {
    addTriggers("before:italiansCombatMove", "notification", "NEW_ALLY");
    final Properties notifications = new Properties();
    notifications.setProperty("NEW_ALLY", "The Italians have a new ally.");
    final ResourceLoader resourceLoader = mock(ResourceLoader.class);
    when(resourceLoader.loadPropertyFile("notifications.properties")).thenReturn(notifications);
    when(bridge.getResourceLoader()).thenReturn(Optional.of(resourceLoader));
    final IDisplay display = bridge.getDisplayChannelBroadcaster();
    doAnswer(saveGame).when(display).reportMessageToPlayers(any(), any(), anyString(), anyString());

    startCombatMove(gameData, bridge);
    final GameData loaded = loadSave();
    startCombatMove(loaded, newBridge(loaded));

    assertThat(pus(gameData)).isEqualTo(pusBefore + 14);
    assertThat(pus(loaded)).isEqualTo(pusBefore + 14);
  }
}
