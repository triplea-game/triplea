package org.triplea.http.client.lobby.game.relay;

import java.security.GeneralSecurityException;
import java.security.InvalidKeyException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.SignatureException;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import lombok.experimental.UtilityClass;

/**
 * Signatures and keys of the lobby and of players. As text, a key is the Base64 of its DER
 * encoding, which is what {@code openssl pkey -outform DER | base64 -w0} prints.
 */
@UtilityClass
public class Ed25519 {
  private static final String ALGORITHM = "Ed25519";

  public static KeyPair generateKeyPair() {
    try {
      return KeyPairGenerator.getInstance(ALGORITHM).generateKeyPair();
    } catch (final GeneralSecurityException e) {
      throw unsupported(e);
    }
  }

  public static String toText(final PublicKey key) {
    return Base64.getEncoder().encodeToString(key.getEncoded());
  }

  /**
   * @throws IllegalArgumentException If the text is not an Ed25519 public key.
   */
  public static PublicKey parsePublicKey(final String text) {
    try {
      return KeyFactory.getInstance(ALGORITHM)
          .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(text.trim())));
    } catch (final InvalidKeySpecException | ArrayIndexOutOfBoundsException e) {
      // The second one is what the JDK throws for a key without any bytes.
      throw new IllegalArgumentException("Not an Ed25519 public key", e);
    } catch (final GeneralSecurityException e) {
      throw unsupported(e);
    }
  }

  /**
   * @throws IllegalArgumentException If the text is not an Ed25519 private key.
   */
  public static PrivateKey parsePrivateKey(final String text) {
    try {
      return KeyFactory.getInstance(ALGORITHM)
          .generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(text.trim())));
    } catch (final InvalidKeySpecException e) {
      throw new IllegalArgumentException("Not an Ed25519 private key", e);
    } catch (final GeneralSecurityException e) {
      throw unsupported(e);
    }
  }

  public static byte[] sign(final PrivateKey key, final byte[] message) {
    try {
      final Signature signature = Signature.getInstance(ALGORITHM);
      signature.initSign(key);
      signature.update(message);
      return signature.sign();
    } catch (final GeneralSecurityException e) {
      throw unsupported(e);
    }
  }

  public static boolean verify(
      final PublicKey key, final byte[] message, final byte[] signatureBytes) {
    try {
      final Signature signature = Signature.getInstance(ALGORITHM);
      signature.initVerify(key);
      signature.update(message);
      return signature.verify(signatureBytes);
    } catch (final SignatureException | InvalidKeyException e) {
      // Bytes that cannot be a signature or a key, eg: of the wrong length.
      return false;
    } catch (final GeneralSecurityException e) {
      throw unsupported(e);
    }
  }

  private static IllegalStateException unsupported(final GeneralSecurityException cause) {
    return new IllegalStateException("Java failed to use " + ALGORITHM, cause);
  }
}
