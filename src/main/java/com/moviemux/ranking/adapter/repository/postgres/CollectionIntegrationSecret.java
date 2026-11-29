package com.moviemux.ranking.adapter.repository.postgres;

import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;
import java.util.regex.Pattern;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Encrypts provider credentials and binds ciphertext to its collection and revision. */
public final class CollectionIntegrationSecret {
  private static final String PROVIDER = "DISCORD";
  private static final int NONCE_BYTES = 12;
  private static final Pattern WEBHOOK_PATH = Pattern.compile("/api/webhooks/[0-9]{17,20}/[A-Za-z0-9_-]{20,200}");
  private final SecretKeySpec key;
  private final SecureRandom random = new SecureRandom();

  public CollectionIntegrationSecret(String encodedKey) {
    try {
      byte[] bytes = Base64.getDecoder().decode(encodedKey == null ? "" : encodedKey);
      if (bytes.length != 32) throw new IllegalArgumentException();
      key = new SecretKeySpec(bytes, "AES");
      java.util.Arrays.fill(bytes, (byte) 0);
    } catch (IllegalArgumentException invalid) {
      throw new IllegalStateException("integration.key_unavailable");
    }
  }

  /** Only the canonical Discord origin and webhook resource are eligible. */
  public static URI discordWebhook(String value) {
    if (value == null || value.length() > 300) throw invalid();
    try {
      URI uri = URI.create(value);
      if (!"https".equals(uri.getScheme()) || !"discord.com".equals(uri.getRawAuthority())
          || !WEBHOOK_PATH.matcher(uri.getRawPath()).matches()
          || uri.getRawQuery() != null || uri.getRawFragment() != null)
        throw invalid();
      return uri;
    } catch (IllegalArgumentException failure) {
      throw invalid();
    }
  }

  public byte[] encryptDiscord(UUID collection, UUID revision, String value) {
    return encrypt(collection, revision, discordWebhook(value).toASCIIString());
  }

  public URI decryptDiscord(UUID collection, UUID revision, byte[] encrypted) {
    if (encrypted == null || encrypted.length < NONCE_BYTES + 16 || encrypted.length > 512)
      throw new IllegalStateException("integration.secret_unavailable");
    try {
      var input = ByteBuffer.wrap(encrypted);
      byte[] nonce = new byte[NONCE_BYTES];
      input.get(nonce);
      byte[] ciphertext = new byte[input.remaining()];
      input.get(ciphertext);
      var cipher = cipher(Cipher.DECRYPT_MODE, collection, revision, nonce);
      return discordWebhook(new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8));
    } catch (GeneralSecurityException | IllegalArgumentException failure) {
      throw new IllegalStateException("integration.secret_unavailable");
    }
  }

  private byte[] encrypt(UUID collection, UUID revision, String value) {
    try {
      byte[] nonce = new byte[NONCE_BYTES];
      random.nextBytes(nonce);
      byte[] ciphertext = cipher(Cipher.ENCRYPT_MODE, collection, revision, nonce)
          .doFinal(value.getBytes(StandardCharsets.UTF_8));
      return ByteBuffer.allocate(nonce.length + ciphertext.length).put(nonce).put(ciphertext).array();
    } catch (GeneralSecurityException failure) {
      throw new IllegalStateException("integration.secret_unavailable");
    }
  }

  private Cipher cipher(int mode, UUID collection, UUID revision, byte[] nonce) throws GeneralSecurityException {
    var cipher = Cipher.getInstance("AES/GCM/NoPadding");
    cipher.init(mode, key, new GCMParameterSpec(128, nonce));
    cipher.updateAAD((PROVIDER + ":" + collection + ":" + revision).getBytes(StandardCharsets.US_ASCII));
    return cipher;
  }
  private static IllegalArgumentException invalid() {
    return new IllegalArgumentException("integration.invalid_discord_webhook");
  }
}
