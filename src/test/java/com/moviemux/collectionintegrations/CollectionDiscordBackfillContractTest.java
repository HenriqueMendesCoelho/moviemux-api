package com.moviemux.collectionintegrations;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.moviemux.ranking.adapter.controller.CollectionDiscordBackfillController;
import com.moviemux.ranking.domain.exception.CollectionIntegrationException;
import com.moviemux.ranking.domain.exception.RankingAccessDeniedException;
import com.moviemux.ranking.domain.model.CollectionDiscordBackfill.*;
import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.ranking.domain.port.CollectionIntegrationCommands;
import com.moviemux.ranking.domain.usecase.impl.CollectionIntegrationsUseCaseImpl;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.userdetails.UserDetails;

class CollectionDiscordBackfillContractTest {
  private final CollectionIntegrationCommands commands = mock(CollectionIntegrationCommands.class);
  private final CollectionIntegrationsUseCaseImpl api = new CollectionIntegrationsUseCaseImpl(commands);
  private final UUID actorId = UUID.randomUUID(), ranking = UUID.randomUUID(), revision = UUID.randomUUID();
  private final RankingActor actor = new RankingActor(actorId, true);

  @Test void rejectsOutOfBoundsAndMalformedSelectionBeforePersistence() {
    UUID round = UUID.randomUUID();
    var tooMany = new ArrayList<UUID>();
    for (int i=0; i<51; i++) tooMany.add(UUID.randomUUID());
    for (List<UUID> invalid : Arrays.<List<UUID>>asList(
        null, List.of(), List.of(round, round), Arrays.asList(round, null), tooMany)) {
      assertThatThrownBy(() -> api.queueDiscordBackfill(actor, ranking, revision, invalid, Mode.SEND_MISSING))
          .isInstanceOfSatisfying(CollectionIntegrationException.class,
              e -> assertThat(e.reason()).isEqualTo(CollectionIntegrationException.Reason.INVALID_BACKFILL));
    }
    assertThatThrownBy(() -> api.queueDiscordBackfill(actor, ranking, null, List.of(round), Mode.SEND_MISSING))
        .isInstanceOf(CollectionIntegrationException.class);
    assertThatThrownBy(() -> api.queueDiscordBackfill(actor, ranking, revision, List.of(round), null))
        .isInstanceOf(CollectionIntegrationException.class);
    assertThatThrownBy(() -> api.previewDiscordBackfill(actor, ranking, 0, null, null))
        .isInstanceOf(CollectionIntegrationException.class);
    assertThatThrownBy(() -> api.previewDiscordBackfill(actor, ranking, 51, null, null))
        .isInstanceOf(CollectionIntegrationException.class);
    assertThatThrownBy(() -> api.previewDiscordBackfill(new RankingActor(actorId, false), ranking, 50, null, null))
        .isInstanceOf(RankingAccessDeniedException.class);
    verifyNoInteractions(commands);
  }

  @Test void endpointUsesExplicitCamelCaseIncludingNullCursorAndAcceptedNotDelivery() throws Exception {
    ObjectMapper mapper = new ObjectMapper()
        .setSerializationInclusion(JsonInclude.Include.NON_NULL)
        .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
    UUID round = UUID.randomUUID(), entry = UUID.randomUUID();
    var principal = mock(UserDetails.class);
    when(principal.isEnabled()).thenReturn(true);
    when(principal.isAccountNonExpired()).thenReturn(true);
    when(principal.isAccountNonLocked()).thenReturn(true);
    when(principal.isCredentialsNonExpired()).thenReturn(true);
    var controller = new CollectionDiscordBackfillController(api);
    when(commands.previewDiscordBackfill(ranking, actorId, 50, null, null))
        .thenReturn(new Page(revision, true, List.of(new Item(round, entry, "Synthetic", 1, Status.CONCEALED)), null));
    var preview = controller.preview(ranking, 50, null, null, actorId, principal);
    assertThat(preview.getStatusCode().value()).isEqualTo(200);
    assertThat(preview.getHeaders().getCacheControl()).isEqualTo("no-store");
    var body = mapper.readTree(mapper.writeValueAsBytes(preview.getBody()));
    assertThat(fields(body)).containsExactlyInAnyOrder("revision", "dispatchEnabled", "items", "nextAfter");
    assertThat(body.get("nextAfter").isNull()).isTrue();
    assertThat(fields(body.get("items").get(0)))
        .containsExactlyInAnyOrder("roundId", "entryId", "title", "roundNumber", "status");
    assertThat(body.get("items").get(0).get("status").asText()).isEqualTo("CONCEALED");
    String input = "{\"revision\":\""+revision+"\",\"roundIds\":[\""+round+"\"],\"mode\":\"SEND_MISSING\"}";
    var request = mapper.readValue(input, CollectionDiscordBackfillController.Request.class);
    assertThat(request.roundIds()).containsExactly(round);
    when(commands.queueDiscordBackfill(ranking, actorId, revision, List.of(round), Mode.SEND_MISSING))
        .thenReturn(new Result(revision, List.of(new Outcome(round, ResultStatus.CONCEALED_ACCEPTED))));
    var result = controller.queue(ranking, request, actorId, principal);
    assertThat(result.getStatusCode().value()).isEqualTo(202);
    assertThat(result.getHeaders().getCacheControl()).isEqualTo("no-store");
    var queued = mapper.readTree(mapper.writeValueAsBytes(result.getBody()));
    assertThat(fields(queued.get("items").get(0))).containsExactlyInAnyOrder("roundId", "status");
    assertThat(queued.get("items").get(0).get("status").asText()).isEqualTo("CONCEALED_ACCEPTED");
  }
  private static Set<String> fields(JsonNode node) {
    Set<String> names = new HashSet<>();
    node.fieldNames().forEachRemaining(names::add);
    return names;
  }
}
