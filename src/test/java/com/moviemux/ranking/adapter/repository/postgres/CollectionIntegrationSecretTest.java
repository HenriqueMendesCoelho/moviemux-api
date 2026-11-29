package com.moviemux.ranking.adapter.repository.postgres;

import static org.assertj.core.api.Assertions.*;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CollectionIntegrationSecretTest {
  private static final String URL = "https://discord.com/api/webhooks/123456789012345678/synthetic_token_not_a_real_secret";
  private final UUID collection = UUID.randomUUID(), revision = UUID.randomUUID();
  private final CollectionIntegrationSecret secret =
      new CollectionIntegrationSecret(Base64.getEncoder().encodeToString(new byte[32]));

  @Test void encryptsWithUniqueNonceAndAuthenticatesCollectionAndRevision() {
    byte[] first = secret.encryptDiscord(collection, revision, URL);
    byte[] second = secret.encryptDiscord(collection, revision, URL);
    assertThat(first).isNotEqualTo(second);
    assertThat(new String(first, StandardCharsets.ISO_8859_1)).doesNotContain("synthetic_token");
    assertThat(secret.decryptDiscord(collection, revision, first).toString()).isEqualTo(URL);
    assertThatThrownBy(() -> secret.decryptDiscord(UUID.randomUUID(), revision, first))
        .hasMessage("integration.secret_unavailable");
    assertThatThrownBy(() -> secret.decryptDiscord(collection, UUID.randomUUID(), first))
        .hasMessage("integration.secret_unavailable");
    first[first.length - 1] ^= 1;
    assertThatThrownBy(() -> secret.decryptDiscord(collection, revision, first))
        .hasMessage("integration.secret_unavailable");
  }

  @ParameterizedTest @ValueSource(strings = {"", "http://discord.com", "https://example.invalid/api/webhooks/123456789012345678/synthetic_token_not_a_real_secret",
      "https://discord.com:443/api/webhooks/123456789012345678/synthetic_token_not_a_real_secret",
      "https://discord.com/api/webhooks/123456789012345678/synthetic_token_not_a_real_secret?wait=true",
      "https://discord.com/api/webhooks/123456789012345678/synthetic_token_not_a_real_secret#fragment",
      "https://discord.com/something", "https://discord.com@other.invalid/"})
  void rejectsUnsupportedUrisWithoutEchoingInput(String value) {
    assertThatThrownBy(() -> secret.encryptDiscord(collection, revision, value))
        .isInstanceOf(IllegalArgumentException.class).hasMessage("integration.invalid_discord_webhook");
  }

  @Test void missingOrMalformedKeyFailsClosed() {
    assertThatThrownBy(() -> new CollectionIntegrationSecret(null)).hasMessage("integration.key_unavailable");
    assertThatThrownBy(() -> new CollectionIntegrationSecret("bad")).hasMessage("integration.key_unavailable");
  }
}
