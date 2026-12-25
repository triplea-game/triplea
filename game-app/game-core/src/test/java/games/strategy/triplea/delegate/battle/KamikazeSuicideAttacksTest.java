package games.strategy.triplea.delegate.battle;

import static games.strategy.triplea.Constants.KAMIKAZE_SUICIDE_ATTACKS_ONLY_WHERE_BATTLES_ARE;
import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.battleDelegate;
import static games.strategy.triplea.delegate.GameDataTestUtil.battleship;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.destroyer;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static games.strategy.triplea.delegate.MockDelegateBridge.whenGetRandom;
import static games.strategy.triplea.delegate.MockDelegateBridge.withValues;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.display.IDisplay;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.player.Player;
import games.strategy.triplea.attachments.PlayerAttachment;
import games.strategy.triplea.attachments.TerritoryAttachment;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.triplea.io.IoUtils;
import org.triplea.java.collections.IntegerMap;

/**
 * German destroyers are in kamikaze zones of the British and of UK_Pacific, who have 6 attack
 * tokens each. Whenever they are asked, they use one token on every destroyer in their zones.
 */
class KamikazeSuicideAttacksTest extends AbstractClientSettingTestCase {
  private static final String TOKENS = "SuicideAttackTokens";

  private final GameData gameData = TestMapGameData.GLOBAL1940.getGameData();
  private final AtomicReference<byte[]> save = new AtomicReference<>();

  @BeforeEach
  void setUp() throws Exception {
    gameData.getProperties().set(KAMIKAZE_SUICIDE_ATTACKS_ONLY_WHERE_BATTLES_ARE, false);
    advanceToStep(newDelegateBridge(germans(gameData)), "germansBattle");
    for (final GamePlayer player : List.of(british(gameData), ukPacific(gameData))) {
      PlayerAttachment.get(player)
          .getPropertyOrThrow("suicideAttackResources")
          .setValue("2:" + TOKENS);
      gameData.performChange(ChangeFactory.changeResourcesChange(player, tokens(gameData), 6));
    }
  }

  private static GamePlayer ukPacific(final GameData gameData) {
    return gameData.getPlayerList().getPlayerId("UK_Pacific");
  }

  private static Resource tokens(final GameData gameData) {
    return gameData.getResourceList().getResourceOrThrow(TOKENS);
  }

  private static int tokensLeft(final GamePlayer player) {
    return player.getResources().getQuantity(TOKENS);
  }

  private void makeKamikazeZone(final Territory seaZone, final GamePlayer owner) throws Exception {
    final TerritoryAttachment attachment = TerritoryAttachment.get(seaZone).orElseThrow();
    attachment.getPropertyOrThrow("kamikazeZone").setValue(true);
    attachment.getPropertyOrThrow("originalOwner").setValue(owner);
  }

  private void addGermanDestroyer(final Territory seaZone) {
    addTo(seaZone, destroyer(gameData).create(1, germans(gameData)));
  }

  /** Every die misses. */
  private static IDelegateBridge newBridge(final GameData gameData) {
    final IDelegateBridge bridge = newDelegateBridge(germans(gameData));
    whenGetRandom(bridge)
        .thenAnswer(
            invocation -> {
              final int[] rolls = new int[invocation.<Integer>getArgument(1)];
              Arrays.fill(rolls, 5);
              return rolls;
            });
    for (final GamePlayer player : List.of(british(gameData), ukPacific(gameData))) {
      final Player remotePlayer = mock(Player.class);
      when(bridge.getRemotePlayer(player)).thenReturn(remotePlayer);
      when(remotePlayer.selectKamikazeSuicideAttacks(any()))
          .thenAnswer(invocation -> oneTokenOnEveryShip(invocation.getArgument(0)));
    }
    return bridge;
  }

  private static Map<Territory, Map<Unit, IntegerMap<Resource>>> oneTokenOnEveryShip(
      final Map<Territory, Collection<Unit>> ships) {
    final Map<Territory, Map<Unit, IntegerMap<Resource>>> attacks = new HashMap<>();
    ships.forEach(
        (seaZone, units) ->
            attacks.put(
                seaZone,
                units.stream()
                    .collect(
                        Collectors.toMap(
                            unit -> unit,
                            unit -> IntegerMap.of(Map.of(tokens(unit.getData()), 1))))));
    return attacks;
  }

  private static void startBattles(final IDelegateBridge bridge) {
    final BattleDelegate battleDelegate = battleDelegate(bridge.getData());
    battleDelegate.setDelegateBridgeAndPlayer(bridge);
    battleDelegate.start();
  }

  private void saveGame() throws Exception {
    if (save.get() == null) {
      save.set(IoUtils.writeToMemory(os -> GameDataManager.saveGame(os, gameData)));
    }
  }

  private GameData loadSaveAndStartBattles() throws Exception {
    final GameData loaded =
        IoUtils.readFromMemory(save.get(), GameDataManager::loadGame).orElseThrow();
    startBattles(newBridge(loaded));
    return loaded;
  }

  @Test
  void attacksHappenOnceWhenGameSavedAtAnAttacksMessageIsLoaded() throws Exception {
    for (final String seaZone : List.of("22 Sea Zone", "35 Sea Zone")) {
      makeKamikazeZone(territory(seaZone, gameData), british(gameData));
      addGermanDestroyer(territory(seaZone, gameData));
    }
    final IDelegateBridge bridge = newBridge(gameData);
    final IDisplay display = bridge.getDisplayChannelBroadcaster();
    doAnswer(
            invocation -> {
              saveGame();
              return null;
            })
        .when(display)
        .reportMessageToPlayers(any(), any(), any(), any());

    startBattles(bridge);
    final GameData loaded = loadSaveAndStartBattles();

    assertThat(tokensLeft(british(gameData))).isEqualTo(4);
    assertThat(tokensLeft(british(loaded))).isEqualTo(4);
  }

  @Test
  void attacksHappenOnceWhenGameSavedWhileTheNextNationIsAskedIsLoaded() throws Exception {
    makeKamikazeZone(territory("22 Sea Zone", gameData), british(gameData));
    addGermanDestroyer(territory("22 Sea Zone", gameData));
    makeKamikazeZone(territory("35 Sea Zone", gameData), ukPacific(gameData));
    addGermanDestroyer(territory("35 Sea Zone", gameData));
    final IDelegateBridge bridge = newBridge(gameData);
    final AtomicInteger questions = new AtomicInteger();
    for (final GamePlayer player : List.of(british(gameData), ukPacific(gameData))) {
      final Player remotePlayer = bridge.getRemotePlayer(player);
      doAnswer(
              invocation -> {
                if (questions.incrementAndGet() == 2) {
                  saveGame();
                }
                return oneTokenOnEveryShip(invocation.getArgument(0));
              })
          .when(remotePlayer)
          .selectKamikazeSuicideAttacks(any());
    }

    startBattles(bridge);
    final GameData loaded = loadSaveAndStartBattles();

    assertThat(tokensLeft(british(gameData))).isEqualTo(5);
    assertThat(tokensLeft(ukPacific(gameData))).isEqualTo(5);
    assertThat(tokensLeft(british(loaded))).isEqualTo(5);
    assertThat(tokensLeft(ukPacific(loaded))).isEqualTo(5);
  }

  @Test
  void hitsSinkADestroyerAndDamageABattleship() throws Exception {
    final Territory seaZone = territory("22 Sea Zone", gameData);
    makeKamikazeZone(seaZone, british(gameData));
    addGermanDestroyer(seaZone);
    addTo(seaZone, battleship(gameData).create(1, germans(gameData)));
    final IDelegateBridge bridge = newBridge(gameData);
    whenGetRandom(bridge).thenAnswer(withValues(0));

    startBattles(bridge);

    assertThat(seaZone.getMatches(Matches.unitIsOwnedBy(germans(gameData))))
        .singleElement()
        .matches(Matches.unitIsOfType(battleship(gameData)))
        .extracting(Unit::getHits)
        .isEqualTo(1);
    assertThat(tokensLeft(british(gameData))).isEqualTo(4);
    assertThat(battleDelegate(gameData).getBattleTracker().noBombardAllowedFromHere(seaZone))
        .isTrue();
  }
}
