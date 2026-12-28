package games.strategy.triplea.delegate;

import static games.strategy.triplea.Constants.PUS;
import static games.strategy.triplea.Constants.TRIGGER_ATTACHMENT_PREFIX;
import static games.strategy.triplea.Constants.USERACTION_ATTACHMENT_PREFIX;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.DynamicallyModifiable;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.MutableProperty;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.player.Player;
import games.strategy.triplea.attachments.TriggerAttachment;
import games.strategy.triplea.attachments.UserActionAttachment;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.triplea.io.IoUtils;

/** A German action that costs 3 PUs and activates a trigger worth 10 PUs. */
class UserActionDelegateTest extends AbstractClientSettingTestCase {
  private final GameData gameData = TestMapGameData.REVISED.getGameData();
  private final GamePlayer germans = germans(gameData);
  private final IDelegateBridge bridge = newDelegateBridge(germans);
  private final UserActionDelegate delegate = new UserActionDelegate();
  private UserActionAttachment action;
  private int pusBefore;

  @BeforeEach
  void setUpAction() throws Exception {
    final String triggerName = TRIGGER_ATTACHMENT_PREFIX + "Test";
    final TriggerAttachment trigger = new TriggerAttachment(triggerName, germans, gameData);
    germans.addAttachment(triggerName, trigger);
    set(trigger, "resource", PUS);
    set(trigger, "resourceCount", "10");

    final String actionName = USERACTION_ATTACHMENT_PREFIX + "Test";
    action = new UserActionAttachment(actionName, germans, gameData);
    germans.addAttachment(actionName, action);
    set(action, "costResources", "3:PUs");
    set(action, "activateTrigger", triggerName + ":1:false:false:false:false");

    delegate.initialize("userAction", "User Actions");
    delegate.setDelegateBridgeAndPlayer(bridge);
    delegate.start();
    pusBefore = germanPus();
  }

  private static void set(
      final DynamicallyModifiable attachment, final String property, final String value)
      throws MutableProperty.InvalidValueException {
    attachment.getPropertyOrThrow(property).setValue(value);
  }

  private int germanPus() {
    return germans.getResources().getQuantity(PUS);
  }

  @Test
  void successfulActionCostsPusAndActivatesItsTrigger() {
    delegate.attemptAction(action);

    assertThat(germanPus()).isEqualTo(pusBefore - 3 + 10);
    assertThat(action.hasAttemptsLeft()).isFalse();
  }

  @Test
  void actionThePlayerCannotPayForIsNotAttempted() throws Exception {
    set(action, "costResources", (pusBefore + 1) + ":PUs");

    delegate.attemptAction(action);

    assertThat(germanPus()).isEqualTo(pusBefore);
    assertThat(action.hasAttemptsLeft()).isTrue();
  }

  @Test
  void actionOfAnotherPlayerIsNotAttempted() throws Exception {
    final String name = USERACTION_ATTACHMENT_PREFIX + "Test";
    final UserActionAttachment britishAction =
        new UserActionAttachment(name, british(gameData), gameData);
    british(gameData).addAttachment(name, britishAction);
    set(britishAction, "costResources", "3:PUs");

    delegate.attemptAction(britishAction);

    assertThat(germanPus()).isEqualTo(pusBefore);
    assertThat(britishAction.hasAttemptsLeft()).isTrue();
  }

  @Test
  void usedUpActionIsNotAttemptedAgain() {
    delegate.attemptAction(action);
    delegate.attemptAction(action);

    assertThat(germanPus()).isEqualTo(pusBefore - 3 + 10);
  }

  @Test
  void outdatedCopyOfAnActionCostsWhatTheActionCostsNow() throws Exception {
    final UserActionAttachment outdatedCopy =
        new UserActionAttachment(action.getName(), germans, gameData);
    set(outdatedCopy, "costResources", "1:PUs");

    delegate.attemptAction(outdatedCopy);

    assertThat(germanPus()).isEqualTo(pusBefore - 3 + 10);
  }

  @Test
  void failedRollCostsPusButDoesNotActivateTheTrigger() throws Exception {
    set(action, "chance", "2:6");
    // zero based, so this is a roll of 3
    when(bridge.getRandom(eq(6), eq(germans), any(), anyString())).thenReturn(2);

    delegate.attemptAction(action);

    assertThat(germanPus()).isEqualTo(pusBefore - 3);
    assertThat(action.hasAttemptsLeft()).isFalse();
  }

  @Test
  void triggerIsActivatedOnlyWhenTheOtherPlayerAccepts() throws Exception {
    set(action, "actionAccept", british(gameData).getName());
    set(action, "attemptsPerTurn", "2");
    final Player britishPlayer = mock(Player.class);
    when(bridge.getRemotePlayer(british(gameData))).thenReturn(britishPlayer);

    when(britishPlayer.acceptAction(eq(germans), any(), anyBoolean())).thenReturn(false);
    delegate.attemptAction(action);
    assertThat(germanPus()).isEqualTo(pusBefore - 3);

    when(britishPlayer.acceptAction(eq(germans), any(), anyBoolean())).thenReturn(true);
    delegate.attemptAction(action);
    assertThat(germanPus()).isEqualTo(pusBefore - 3 - 3 + 10);
  }

  @Test
  void actionIsPaidOnceWhenGameSavedDuringTheAcceptanceQuestionIsLoaded() throws Exception {
    set(action, "actionAccept", british(gameData).getName());
    final AtomicReference<byte[]> save = new AtomicReference<>();
    when(bridge.getRemotePlayer().acceptAction(any(), any(), anyBoolean()))
        .thenAnswer(
            invocation -> {
              save.set(IoUtils.writeToMemory(os -> GameDataManager.saveGame(os, gameData)));
              return true;
            });
    delegate.attemptAction(action);

    final GameData loaded =
        IoUtils.readFromMemory(save.get(), GameDataManager::loadGame).orElseThrow();
    final IDelegateBridge loadedBridge = newDelegateBridge(germans(loaded));
    when(loadedBridge.getRemotePlayer().acceptAction(any(), any(), anyBoolean())).thenReturn(true);
    final UserActionDelegate loadedDelegate = new UserActionDelegate();
    loadedDelegate.initialize("userAction", "User Actions");
    loadedDelegate.setDelegateBridgeAndPlayer(loadedBridge);
    loadedDelegate.start();
    final UserActionAttachment loadedAction =
        (UserActionAttachment) germans(loaded).getAttachment(action.getName());
    assertThat(loadedDelegate.getValidActions()).containsExactly(loadedAction);
    loadedDelegate.attemptAction(loadedAction);

    assertThat(germans(loaded).getResources().getQuantity(PUS)).isEqualTo(pusBefore - 3 + 10);
    assertThat(loadedAction.hasAttemptsLeft()).isFalse();
  }

  @Test
  void usedUpActionIsAvailableAgainAfterTheStepEnds() {
    assertThat(delegate.getValidActions()).containsExactly(action);

    delegate.attemptAction(action);
    assertThat(delegate.getValidActions()).isEmpty();

    delegate.end();
    assertThat(delegate.getValidActions()).containsExactly(action);
  }
}
