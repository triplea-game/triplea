package games.strategy.engine.random;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.framework.IGame;
import games.strategy.engine.framework.ServerGame;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.wire.IntArrayResponse;
import games.strategy.engine.message.wire.VoidAck;
import games.strategy.engine.vault.Vault;
import games.strategy.engine.vault.VaultId;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * A random source that generates numbers using a secure algorithm shared between two players. Code
 * originally contributed by Ben Giddings.
 */
public class CryptoRandomSource implements IRandomSource {
  private final IRandomSource plainRandom = new PlainRandomSource();
  // the remote players who involved in rolling the dice
  // dice are rolled securely between us and her
  private final GamePlayer remotePlayer;
  private final IGame game;
  // the remote player's check of the last roll
  private volatile CompletableFuture<Void> verification = CompletableFuture.completedFuture(null);

  public CryptoRandomSource(final GamePlayer remotePlayer, final IGame game) {
    this.remotePlayer = remotePlayer;
    this.game = game;
  }

  /**
   * Converts an {@code int} array to a {@code byte} array. Each {@code int} will be encoded in
   * little endian order in the {@code byte} array.
   */
  @VisibleForTesting
  static byte[] intsToBytes(final int[] ints) {
    final ByteBuffer byteBuffer =
        ByteBuffer.allocate(ints.length * 4).order(ByteOrder.LITTLE_ENDIAN);
    byteBuffer.asIntBuffer().put(ints);
    final byte[] bytes = new byte[byteBuffer.remaining()];
    byteBuffer.get(bytes);
    return bytes;
  }

  /**
   * Converts a {@code byte} array to an {@code int} array. The {@code byte} array is assumed to
   * contain {@code int}s encoded in little endian order.
   */
  static int[] bytesToInts(final byte[] bytes) {
    final ByteBuffer byteBuffer = ByteBuffer.allocate(bytes.length).order(ByteOrder.LITTLE_ENDIAN);
    byteBuffer.put(bytes);
    byteBuffer.rewind();
    final IntBuffer intBuffer = byteBuffer.asIntBuffer();
    final int[] ints = new int[intBuffer.remaining()];
    intBuffer.get(ints);
    return ints;
  }

  /**
   * Mixes the values from the specified sources ensuring that all of the mixed values are in the
   * range [0, max).
   *
   * @param val1 The first source of values.
   * @param val2 The second source of values.
   * @param max The maximum mixed value, exclusive.
   * @return The mixed values.
   * @throws IllegalArgumentException If {@code val1} and {@code val2} have different lengths, or
   *     contain a value outside the range [0, max).
   */
  static int[] mix(final int[] val1, final int[] val2, final int max) {
    if (val1.length != val2.length) {
      throw new IllegalArgumentException("Arrays not of same length");
    }

    final int[] mixedValues = new int[val1.length];
    for (int i = 0; i < val1.length; i++) {
      mixedValues[i] = (checkInRange(val1[i], max) + checkInRange(val2[i], max)) % max;
    }
    return mixedValues;
  }

  private static int checkInRange(final int value, final int max) {
    if (value < 0 || value >= max) {
      throw new IllegalArgumentException(
          "Random number " + value + " is not in the range [0, " + max + ")");
    }
    return value;
  }

  /**
   * All delegates should use random data that comes from both players so that neither player
   * cheats.
   */
  @Override
  public int getRandom(final int max, final String annotation) {
    return getRandom(max, 1, annotation)[0];
  }

  /** Delegates should not use random data that comes from any other source. */
  @Override
  public int[] getRandom(final int max, final int count, final String annotation) {
    if (count <= 0) {
      throw new IllegalArgumentException("Invalid count: " + count);
    }
    // the remote player can't start a roll while still checking the last one
    awaitVerification();
    final Vault vault = game.getVault();
    // generate numbers locally, and put them in the vault
    final int[] localRandom = plainRandom.getRandom(max, count, annotation);
    // lock it so the client knows that its there, but cant read it
    final VaultId localId = vault.lock(intsToBytes(localRandom));
    // ask the remote to generate numbers
    final int[] remoteNumbers =
        askRemotePlayer(
                new IRemoteRandom.GenerateRequest(max, count, annotation, localId.getNumber()),
                IntArrayResponse.TYPE)
            .getValues();

    // unlock ours, tell the client he can verify. Both sides' numbers are already fixed, so the
    // roll doesn't have to wait for the answer.
    vault.unlock(localId);
    verification =
        CompletableFuture.runAsync(
            () -> {
              askRemotePlayer(new IRemoteRandom.VerifyNumbersRequest(), VoidAck.TYPE);
              vault.release(localId);
            });
    // finally, we join the two together to get the real value
    return mix(localRandom, remoteNumbers, max);
  }

  private <R extends GameMessage> R askRemotePlayer(
      final GameMessage request, final GameMessageType<R> replyType) {
    return game.getMessengers()
        .invokeRemoteMessage(
            game.getPlayerManager().getNode(remotePlayer.getName()),
            ServerGame.getRemoteRandomName(remotePlayer),
            request,
            replyType);
  }

  private void awaitVerification() {
    try {
      verification.join();
    } catch (final CompletionException e) {
      if (e.getCause() instanceof RuntimeException cause) {
        throw cause;
      }
      throw e;
    }
  }
}
