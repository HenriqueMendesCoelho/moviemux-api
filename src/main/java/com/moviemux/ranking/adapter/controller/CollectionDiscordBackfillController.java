package com.moviemux.ranking.adapter.controller;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.moviemux.ranking.domain.exception.CollectionIntegrationException;
import com.moviemux.ranking.domain.exception.RankingAccessDeniedException;
import com.moviemux.ranking.domain.exception.RankingArchivedReadOnlyException;
import com.moviemux.ranking.domain.model.CollectionDiscordBackfill;
import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.ranking.domain.usecase.CollectionIntegrationsUseCase;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController
@RequestMapping({
    "/movies/collections/{rankingId}/integrations/discord/backfill",
    "/rankings/{rankingId}/integrations/discord/backfill"
})
public class CollectionDiscordBackfillController {
  private final CollectionIntegrationsUseCase useCase;

  public CollectionDiscordBackfillController(CollectionIntegrationsUseCase useCase) {
    this.useCase = useCase;
  }

  @GetMapping
  public ResponseEntity<PageResponse> preview(
      @PathVariable UUID rankingId, @RequestParam(defaultValue="50") int limit,
      @RequestParam(required=false) UUID after, @RequestParam(required=false) UUID entryId,
      @AuthenticationPrincipal(expression="userid") UUID id,
      @AuthenticationPrincipal UserDetails principal) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(PageResponse.from(useCase.previewDiscordBackfill(actor(id, principal), rankingId, limit, after, entryId)));
  }

  @PostMapping
  public ResponseEntity<ResultResponse> queue(
      @PathVariable UUID rankingId, @RequestBody Request request,
      @AuthenticationPrincipal(expression="userid") UUID id,
      @AuthenticationPrincipal UserDetails principal) {
    if (request == null) throw invalid();
    var result = useCase.queueDiscordBackfill(actor(id, principal), rankingId,
        request.revision(), request.roundIds(), request.mode());
    return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).body(ResultResponse.from(result));
  }

  // This new endpoint deliberately uses the agreed camelCase wire contract. The global mapper
  // defaults to snake_case / NON_NULL, so keep these explicit DTOs outside the domain.
  @JsonNaming(PropertyNamingStrategies.LowerCamelCaseStrategy.class)
  public record Request(UUID revision, List<UUID> roundIds, CollectionDiscordBackfill.Mode mode) {}

  @JsonNaming(PropertyNamingStrategies.LowerCamelCaseStrategy.class)
  public record ItemResponse(UUID roundId, UUID entryId, String title, long roundNumber,
      CollectionDiscordBackfill.Status status) {
    static ItemResponse from(CollectionDiscordBackfill.Item item) {
      return new ItemResponse(item.roundId(), item.entryId(), item.title(), item.roundNumber(), item.status());
    }
  }

  @JsonInclude(JsonInclude.Include.ALWAYS)
  @JsonNaming(PropertyNamingStrategies.LowerCamelCaseStrategy.class)
  public record PageResponse(UUID revision, boolean dispatchEnabled, List<ItemResponse> items, UUID nextAfter) {
    static PageResponse from(CollectionDiscordBackfill.Page page) {
      return new PageResponse(page.revision(), page.dispatchEnabled(),
          page.items().stream().map(ItemResponse::from).toList(), page.nextAfter());
    }
  }

  @JsonNaming(PropertyNamingStrategies.LowerCamelCaseStrategy.class)
  public record OutcomeResponse(UUID roundId, CollectionDiscordBackfill.ResultStatus status) {
    static OutcomeResponse from(CollectionDiscordBackfill.Outcome outcome) {
      return new OutcomeResponse(outcome.roundId(), outcome.status());
    }
  }

  @JsonNaming(PropertyNamingStrategies.LowerCamelCaseStrategy.class)
  public record ResultResponse(UUID revision, List<OutcomeResponse> items) {
    static ResultResponse from(CollectionDiscordBackfill.Result result) {
      return new ResultResponse(result.revision(), result.items().stream().map(OutcomeResponse::from).toList());
    }
  }

  private static RankingActor actor(UUID id, UserDetails principal) {
    if (id == null || principal == null) throw new RankingAccessDeniedException();
    return new RankingActor(id, principal.isEnabled() && principal.isAccountNonExpired()
        && principal.isAccountNonLocked() && principal.isCredentialsNonExpired());
  }
  private static CollectionIntegrationException invalid() {
    return new CollectionIntegrationException(CollectionIntegrationException.Reason.INVALID_BACKFILL);
  }

  @ExceptionHandler(RankingAccessDeniedException.class)
  public ResponseEntity<Map<String,String>> denied() {
    return error(HttpStatus.NOT_FOUND, "ranking.not_found");
  }
  @ExceptionHandler(RankingArchivedReadOnlyException.class)
  public ResponseEntity<Map<String,String>> archived() {
    return error(HttpStatus.CONFLICT, "ranking.archived_read_only");
  }
  @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
  public ResponseEntity<Map<String,String>> malformed() {
    return error(HttpStatus.BAD_REQUEST, "integration.invalid_backfill");
  }
  @ExceptionHandler(CollectionIntegrationException.class)
  public ResponseEntity<Map<String,String>> failed(CollectionIntegrationException failure) {
    return switch (failure.reason()) {
      case INVALID_BACKFILL -> error(HttpStatus.BAD_REQUEST, "integration.invalid_backfill");
      case NOT_CONFIGURED -> error(HttpStatus.CONFLICT, "integration.not_configured");
      case STALE_REVISION -> error(HttpStatus.CONFLICT, "integration.stale_revision");
      case DISPATCH_DISABLED -> error(HttpStatus.CONFLICT, "integration.dispatch_disabled");
      case KEY_UNAVAILABLE -> error(HttpStatus.SERVICE_UNAVAILABLE, "integration.key_unavailable");
      case INVALID_PRESENTATION -> error(HttpStatus.BAD_REQUEST, "integration.invalid_discord_presentation");
      case INVALID_WEBHOOK -> error(HttpStatus.BAD_REQUEST, "integration.invalid_discord_webhook");
    };
  }
  private static ResponseEntity<Map<String,String>> error(HttpStatus status,String code) {
    return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("code", code));
  }
}
