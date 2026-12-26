package games.strategy.engine.random;

import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.IRemote;
import games.strategy.engine.message.MessageContext;
import games.strategy.engine.message.RemoteActionCode;
import games.strategy.engine.message.SenderRule;
import games.strategy.engine.message.wire.IntArrayResponse;
import games.strategy.engine.vault.VaultId;
import games.strategy.net.Messengers;
import lombok.AllArgsConstructor;

/**
 * A service that generates random numbers. All generated numbers are stored in a cryptographic
 * vault to prevent tampering.
 */
public interface IRemoteRandom extends IRemote {
  static void registerHandlers(final Messengers messengers) {
    messengers.registerMessageHandler(
        GenerateRequest.TYPE,
        (final GenerateRequest request, final IRemoteRandom random) ->
            new IntArrayResponse(
                random.generate(
                    request.max,
                    request.count,
                    request.annotation,
                    VaultId.of(MessageContext.getSender(), request.serverVaultNumber))));
    messengers.registerAction(
        VerifyNumbersRequest.TYPE,
        (final VerifyNumbersRequest request, final IRemoteRandom random) -> random.verifyNumbers());
  }

  /**
   * Generate a random number, and lock it in the vault.
   *
   * @param serverVaultId - the vaultID where the server has stored his numbers
   * @return the vault id for which we have locked the data
   */
  @RemoteActionCode(0)
  int[] generate(int max, int count, String annotation, VaultId serverVaultId);

  /** unlock the random number last generated. */
  @RemoteActionCode(1)
  void verifyNumbers();

  /** Typed request to generate random numbers, once the server has locked its own. */
  @AllArgsConstructor
  class GenerateRequest implements GameMessage {
    public static final GameMessageType<GenerateRequest> TYPE =
        GameMessageType.of(
            "remoteRandom.generateRequest", SenderRule.ENGINE, GenerateRequest.class);

    private final int max;
    private final int count;
    private final String annotation;

    /** Of the value that the sender has locked. */
    private final long serverVaultNumber;
  }

  /** Typed request to unlock and verify the last generated numbers. */
  class VerifyNumbersRequest implements GameMessage {
    public static final GameMessageType<VerifyNumbersRequest> TYPE =
        GameMessageType.of(
            "remoteRandom.verifyNumbersRequest", SenderRule.ENGINE, VerifyNumbersRequest.class);
  }
}
