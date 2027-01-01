package games.strategy.engine.random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.PlayerManager;
import games.strategy.engine.framework.IGame;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.wire.IntArrayResponse;
import games.strategy.engine.message.wire.VoidAck;
import games.strategy.engine.vault.Vault;
import games.strategy.engine.vault.VaultId;
import games.strategy.net.INode;
import games.strategy.net.Messengers;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CryptoRandomSourceTest {

  @Test
  void testIntsToBytes() {
    final byte[] bytes = CryptoRandomSource.intsToBytes(new int[] {0xD1C2B3A4, 0x1A2B3C4D});
    assertEquals(8, bytes.length);
    assertEquals((byte) 0xA4, bytes[0]);
    assertEquals((byte) 0xB3, bytes[1]);
    assertEquals((byte) 0xC2, bytes[2]);
    assertEquals((byte) 0xD1, bytes[3]);
    assertEquals((byte) 0x4D, bytes[4]);
    assertEquals((byte) 0x3C, bytes[5]);
    assertEquals((byte) 0x2B, bytes[6]);
    assertEquals((byte) 0x1A, bytes[7]);
  }

  @Test
  void testBytesToInts() {
    final int[] ints =
        CryptoRandomSource.bytesToInts(
            new byte[] {
              (byte) 0xA4, (byte) 0xB3, (byte) 0xC2, (byte) 0xD1,
              (byte) 0x4D, (byte) 0x3C, (byte) 0x2B, (byte) 0x1A
            });
    assertEquals(2, ints.length);
    assertEquals(0xD1C2B3A4, ints[0]);
    assertEquals(0x1A2B3C4D, ints[1]);
  }

  @Test
  void testMix() {
    final int[] val1 = {0, 0, 0, 1, 1, 1, 2, 2, 2};
    final int[] val2 = {0, 1, 2, 0, 1, 2, 0, 1, 2};
    final int max = 3;

    final int[] mixedValues = CryptoRandomSource.mix(val1, val2, max);

    assertThat(mixedValues).isEqualTo(new int[] {0, 1, 2, 1, 2, 0, 2, 0, 1});
  }

  @ParameterizedTest
  @ValueSource(ints = {-1, 6})
  void mixRejectsNumbersThatAreNotOnTheDie(final int number) {
    assertThatThrownBy(() -> CryptoRandomSource.mix(new int[] {0}, new int[] {number}, 6))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> CryptoRandomSource.mix(new int[] {number}, new int[] {0}, 6))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void testThereAndBackAgain() {
    final int[] ints =
        new int[] {
          0,
          1,
          12,
          123,
          0xFF,
          0x100,
          -1,
          124_152,
          532_153,
          123_121,
          0xABCDEF12,
          0xFF00DD00,
          Integer.MAX_VALUE,
          Integer.MIN_VALUE
        };
    final int[] thereAndBack = CryptoRandomSource.bytesToInts(CryptoRandomSource.intsToBytes(ints));
    for (int i = 0; i < ints.length; i++) {
      assertEquals(ints[i], thereAndBack[i], "at " + i);
    }
  }

  @Nested
  class Roll {
    private final IRemoteRandom remotePlayer = mock(IRemoteRandom.class);
    private final Vault vault = mock(Vault.class);
    private final CryptoRandomSource randomSource =
        new CryptoRandomSource(mock(GamePlayer.class), newGame());

    private IGame newGame() {
      when(remotePlayer.generate(anyInt(), anyInt(), any(), any())).thenReturn(new int[] {0});
      final Messengers messengers = mock(Messengers.class);
      when(messengers.invokeRemoteMessage(any(), any(), any(), any()))
          .thenAnswer(invocation -> answer(invocation.getArgument(2)));
      final IGame game = mock(IGame.class);
      when(game.getMessengers()).thenReturn(messengers);
      when(game.getPlayerManager()).thenReturn(mock(PlayerManager.class));
      when(game.getVault()).thenReturn(vault);
      when(vault.lock(any())).thenReturn(VaultId.of(mock(INode.class), 1));
      return game;
    }

    private GameMessage answer(final GameMessage request) {
      if (request instanceof IRemoteRandom.GenerateRequest) {
        return new IntArrayResponse(remotePlayer.generate(6, 1, "roll", null));
      }
      assertThat(request).isInstanceOf(IRemoteRandom.VerifyNumbersRequest.class);
      remotePlayer.verifyNumbers();
      return new VoidAck();
    }

    @Test
    @Timeout(10)
    void returnsBeforeVerificationButTheNextRollWaitsForIt() {
      final CountDownLatch allowVerification = new CountDownLatch(1);
      doAnswer(invocation -> allowVerification.await(10, TimeUnit.SECONDS))
          .when(remotePlayer)
          .verifyNumbers();

      randomSource.getRandom(6, 1, "first roll");
      final CompletableFuture<int[]> secondRoll =
          CompletableFuture.supplyAsync(() -> randomSource.getRandom(6, 1, "second roll"));

      verify(remotePlayer, after(200).never())
          .generate(anyInt(), anyInt(), eq("second roll"), any());
      allowVerification.countDown();
      assertThat(secondRoll.join()).hasSize(1);
    }

    @Test
    void releasesItsNumbersOnceTheRemotePlayerHasVerifiedThem() {
      final CountDownLatch allowVerification = new CountDownLatch(1);
      doAnswer(invocation -> allowVerification.await(10, TimeUnit.SECONDS))
          .when(remotePlayer)
          .verifyNumbers();

      randomSource.getRandom(6, 1, "roll");

      verify(vault, after(200).never()).release(any());
      allowVerification.countDown();
      verify(vault, timeout(10_000)).release(any());
    }

    @Test
    void failedVerificationFailsTheNextRoll() {
      final RuntimeException failure = new IllegalStateException("cheating is suspected");
      doThrow(failure).when(remotePlayer).verifyNumbers();

      randomSource.getRandom(6, 1, "first roll");

      assertThatThrownBy(() -> randomSource.getRandom(6, 1, "second roll")).isSameAs(failure);
    }
  }
}
