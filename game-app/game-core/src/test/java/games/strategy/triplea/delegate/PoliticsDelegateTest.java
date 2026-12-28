package games.strategy.triplea.delegate;

import static games.strategy.triplea.Constants.ALLIANCES_CAN_CHAIN_TOGETHER;
import static games.strategy.triplea.Constants.POLITICALACTION_ATTACHMENT_PREFIX;
import static games.strategy.triplea.Constants.PUS;
import static games.strategy.triplea.Constants.USE_POLITICS;
import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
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
import games.strategy.engine.data.RelationshipTracker;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.player.Player;
import games.strategy.triplea.attachments.PoliticalActionAttachment;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.triplea.io.IoUtils;

/** Political actions of the Russians, who start Global 1940 neutral towards every major power. */
class PoliticsDelegateTest extends AbstractClientSettingTestCase {
  private final GameData gameData = TestMapGameData.GLOBAL1940.getGameData();
  private final RelationshipTracker relationships = gameData.getRelationshipTracker();
  private final GamePlayer russians = gameData.getPlayerList().getPlayerId("Russians");
  private final GamePlayer japanese = gameData.getPlayerList().getPlayerId("Japanese");
  private final GamePlayer british = gameData.getPlayerList().getPlayerId("British");
  private final GamePlayer germans = gameData.getPlayerList().getPlayerId("Germans");
  private final IDelegateBridge bridge = newDelegateBridge(russians);
  private final PoliticsDelegate delegate = (PoliticsDelegate) gameData.getDelegate("politics");

  @BeforeEach
  void startRussianPolitics() {
    advanceToStep(bridge, "russiansPolitics");
    delegate.setDelegateBridgeAndPlayer(bridge);
    delegate.start();
  }

  private PoliticalActionAttachment action(final String relationshipChange) throws Exception {
    final String name = POLITICALACTION_ATTACHMENT_PREFIX + "Test";
    final PoliticalActionAttachment action =
        new PoliticalActionAttachment(name, russians, gameData);
    russians.addAttachment(name, action);
    set(action, "relationshipChange", relationshipChange);
    return action;
  }

  private static void set(
      final DynamicallyModifiable attachment, final String property, final String value)
      throws MutableProperty.InvalidValueException {
    attachment.getPropertyOrThrow(property).setValue(value);
  }

  private int russianPus() {
    return russians.getResources().getQuantity(PUS);
  }

  private String relationship(final GamePlayer player1, final GamePlayer player2) {
    return relationships.getRelationshipType(player1, player2).getName();
  }

  @Test
  void successfulActionChangesTheRelationshipAndCostsPus() throws Exception {
    final PoliticalActionAttachment declareWar = action("Russians:Japanese:War");
    set(declareWar, "costResources", "5:PUs");
    final int pusBefore = russianPus();

    delegate.attemptAction(declareWar);

    assertThat(relationship(russians, japanese)).isEqualTo("War");
    assertThat(russianPus()).isEqualTo(pusBefore - 5);
    assertThat(declareWar.hasAttemptsLeft()).isFalse();
  }

  @Test
  void actionThePlayerCannotPayForIsNotAttempted() throws Exception {
    final PoliticalActionAttachment declareWar = action("Russians:Japanese:War");
    final int pusBefore = russianPus();
    set(declareWar, "costResources", (pusBefore + 1) + ":PUs");

    delegate.attemptAction(declareWar);

    assertThat(relationship(russians, japanese)).isEqualTo("Neutrality");
    assertThat(russianPus()).isEqualTo(pusBefore);
    assertThat(declareWar.hasAttemptsLeft()).isTrue();
  }

  @Test
  void actionOfAnotherPlayerIsNotAttempted() throws Exception {
    final String name = POLITICALACTION_ATTACHMENT_PREFIX + "Test";
    final PoliticalActionAttachment britishAction =
        new PoliticalActionAttachment(name, british, gameData);
    british.addAttachment(name, britishAction);
    set(britishAction, "relationshipChange", "British:Japanese:War");

    delegate.attemptAction(britishAction);

    assertThat(relationship(british, japanese)).isEqualTo("Neutrality");
    assertThat(britishAction.hasAttemptsLeft()).isTrue();
  }

  @Test
  void usedUpActionIsNotAttemptedAgain() throws Exception {
    final PoliticalActionAttachment declareWar = action("Russians:Japanese:War");
    set(declareWar, "costResources", "5:PUs");
    final int pusBefore = russianPus();

    delegate.attemptAction(declareWar);
    delegate.attemptAction(declareWar);

    assertThat(russianPus()).isEqualTo(pusBefore - 5);
  }

  @Test
  void outdatedCopyOfAnActionCostsWhatTheActionCostsNow() throws Exception {
    final PoliticalActionAttachment declareWar = action("Russians:Japanese:War");
    set(declareWar, "costResources", "5:PUs");
    final PoliticalActionAttachment outdatedCopy =
        new PoliticalActionAttachment(declareWar.getName(), russians, gameData);
    set(outdatedCopy, "relationshipChange", "Russians:Japanese:War");
    set(outdatedCopy, "costResources", "1:PUs");
    final int pusBefore = russianPus();

    delegate.attemptAction(outdatedCopy);

    assertThat(relationship(russians, japanese)).isEqualTo("War");
    assertThat(russianPus()).isEqualTo(pusBefore - 5);
  }

  @Test
  void actionSucceedsWhenTheRollIsWithinItsChance() throws Exception {
    final PoliticalActionAttachment declareWar = action("Russians:Japanese:War");
    set(declareWar, "chance", "2:6");
    // zero based, so this is a roll of 2
    when(bridge.getRandom(eq(6), eq(russians), any(), anyString())).thenReturn(1);

    delegate.attemptAction(declareWar);

    assertThat(relationship(russians, japanese)).isEqualTo("War");
  }

  @Test
  void failedRollStillCostsPusAndTheAttempt() throws Exception {
    final PoliticalActionAttachment declareWar = action("Russians:Japanese:War");
    set(declareWar, "chance", "2:6");
    set(declareWar, "costResources", "5:PUs");
    final int pusBefore = russianPus();
    // zero based, so this is a roll of 3
    when(bridge.getRandom(eq(6), eq(russians), any(), anyString())).thenReturn(2);

    delegate.attemptAction(declareWar);

    assertThat(relationship(russians, japanese)).isEqualTo("Neutrality");
    assertThat(russianPus()).isEqualTo(pusBefore - 5);
    assertThat(declareWar.hasAttemptsLeft()).isFalse();
  }

  @Test
  void actionNeedsTheAcceptanceOfTheOtherPlayer() throws Exception {
    final PoliticalActionAttachment alliance = action("Russians:British:Allied");
    set(alliance, "actionAccept", "British");
    set(alliance, "attemptsPerTurn", "2");
    final Player britishPlayer = mock(Player.class);
    when(bridge.getRemotePlayer(british)).thenReturn(britishPlayer);

    when(britishPlayer.acceptAction(eq(russians), any(), anyBoolean())).thenReturn(false);
    delegate.attemptAction(alliance);
    assertThat(relationship(russians, british)).isEqualTo("Neutrality");

    when(britishPlayer.acceptAction(eq(russians), any(), anyBoolean())).thenReturn(true);
    delegate.attemptAction(alliance);
    assertThat(relationship(russians, british)).isEqualTo("Allied");
  }

  @Test
  void actionIsPaidOnceWhenGameSavedDuringTheAcceptanceQuestionIsLoaded() throws Exception {
    final PoliticalActionAttachment alliance = action("Russians:British:Allied");
    set(alliance, "actionAccept", "British");
    set(alliance, "costResources", "5:PUs");
    final int pusBefore = russianPus();
    final AtomicReference<byte[]> save = new AtomicReference<>();
    when(bridge.getRemotePlayer().acceptAction(any(), any(), anyBoolean()))
        .thenAnswer(
            invocation -> {
              save.set(IoUtils.writeToMemory(os -> GameDataManager.saveGame(os, gameData)));
              return true;
            });
    delegate.attemptAction(alliance);

    final GameData loaded =
        IoUtils.readFromMemory(save.get(), GameDataManager::loadGame).orElseThrow();
    final GamePlayer loadedRussians = loaded.getPlayerList().getPlayerId("Russians");
    final IDelegateBridge loadedBridge = newDelegateBridge(loadedRussians);
    when(loadedBridge.getRemotePlayer().acceptAction(any(), any(), anyBoolean())).thenReturn(true);
    final PoliticsDelegate loadedDelegate = (PoliticsDelegate) loaded.getDelegate("politics");
    loadedDelegate.setDelegateBridgeAndPlayer(loadedBridge);
    loadedDelegate.start();
    final PoliticalActionAttachment loadedAlliance =
        PoliticalActionAttachment.get(loadedRussians, alliance.getName());
    assertThat(loadedDelegate.getValidActions()).contains(loadedAlliance);
    loadedDelegate.attemptAction(loadedAlliance);

    assertThat(
            loaded
                .getRelationshipTracker()
                .getRelationshipType(loadedRussians, loaded.getPlayerList().getPlayerId("British"))
                .getName())
        .isEqualTo("Allied");
    assertThat(loadedRussians.getResources().getQuantity(PUS)).isEqualTo(pusBefore - 5);
    assertThat(loadedAlliance.hasAttemptsLeft()).isFalse();
  }

  @Test
  void nothingHappensWhenPoliticsIsTurnedOff() throws Exception {
    gameData.getProperties().set(USE_POLITICS, false);
    final PoliticalActionAttachment declareWar = action("Russians:Japanese:War");

    delegate.attemptAction(declareWar);

    assertThat(relationship(russians, japanese)).isEqualTo("Neutrality");
    assertThat(declareWar.hasAttemptsLeft()).isTrue();
  }

  @Test
  void usedUpActionIsAvailableAgainAfterThePoliticsStepEnds() throws Exception {
    final PoliticalActionAttachment declareWar = action("Russians:Japanese:War");
    assertThat(delegate.getValidActions()).contains(declareWar);
    when(bridge.getRandom(eq(6), eq(russians), any(), anyString())).thenReturn(5);
    set(declareWar, "chance", "1:6");

    delegate.attemptAction(declareWar);
    assertThat(delegate.getValidActions()).doesNotContain(declareWar);

    delegate.end();
    assertThat(delegate.getValidActions()).contains(declareWar);
  }

  /** The British start at war with the Germans, so an alliance with them brings that war along. */
  @Test
  void newAllyJoinsTheWarsOfAnAllianceThatChainsTogether() throws Exception {
    gameData.getProperties().set(ALLIANCES_CAN_CHAIN_TOGETHER, true);
    givenAlliedPlayersShareTheirWars();
    when(bridge.getRemotePlayer(any()).acceptAction(any(), any(), anyBoolean())).thenReturn(true);
    assertThat(relationship(british, germans)).isEqualTo("War");
    assertThat(relationship(russians, germans)).isEqualTo("Neutrality");

    delegate.attemptAction(action("Russians:British:Allied"));

    assertThat(relationship(russians, british)).isEqualTo("Allied");
    assertThat(relationship(russians, germans)).isEqualTo("War");
  }

  @Test
  void newAllyStaysOutOfItsWarsWhenAlliancesDoNotChainTogether() throws Exception {
    gameData.getProperties().set(ALLIANCES_CAN_CHAIN_TOGETHER, false);
    givenAlliedPlayersShareTheirWars();

    delegate.attemptAction(action("Russians:British:Allied"));

    assertThat(relationship(russians, british)).isEqualTo("Allied");
    assertThat(relationship(russians, germans)).isEqualTo("Neutrality");
  }

  /** Has an effect only while the game option for chaining alliances is on. */
  private void givenAlliedPlayersShareTheirWars() throws MutableProperty.InvalidValueException {
    set(relationshipType("Allied"), "alliancesCanChainTogether", "true");
    set(relationshipType("War"), "isDefaultWarPosition", "true");
  }

  private DynamicallyModifiable relationshipType(final String name) {
    return gameData
        .getRelationshipTypeList()
        .getRelationshipType(name)
        .getRelationshipTypeAttachment();
  }
}
