package com.moviemux.ranking.adapter.controller;

import com.moviemux.ranking.domain.exception.*;
import com.moviemux.ranking.domain.model.*;
import com.moviemux.ranking.domain.usecase.CollectionIntegrationsUseCase;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({"/movies/collections", "/rankings"})
public class CollectionIntegrationsController {
  private final CollectionIntegrationsUseCase useCase;
  public CollectionIntegrationsController(CollectionIntegrationsUseCase useCase) { this.useCase = useCase; }

  @GetMapping("/{rankingId}/integrations")
  public ResponseEntity<List<CollectionIntegrationStatus>> list(@PathVariable UUID rankingId,
      @AuthenticationPrincipal(expression="userid") UUID id, @AuthenticationPrincipal UserDetails principal) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(List.of(useCase.status(actor(id,principal),rankingId)));
  }

  @GetMapping("/{rankingId}/integrations/discord/diagnostics")
  public ResponseEntity<CollectionIntegrationDiagnostics> diagnostics(@PathVariable UUID rankingId,
      @AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal){
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(useCase.diagnostics(actor(id,principal),rankingId));
  }
  @PutMapping("/{rankingId}/integrations/discord")
  public ResponseEntity<CollectionIntegrationStatus> configure(@PathVariable UUID rankingId,
      @RequestBody DiscordConfiguration body,
      @AuthenticationPrincipal(expression="userid") UUID id, @AuthenticationPrincipal UserDetails principal) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(useCase.configureDiscord(actor(id,principal),rankingId,body == null ? null : body.webhookUrl()));
  }

  @DeleteMapping("/{rankingId}/integrations/discord")
  public ResponseEntity<CollectionIntegrationStatus> disconnect(@PathVariable UUID rankingId,
      @AuthenticationPrincipal(expression="userid") UUID id, @AuthenticationPrincipal UserDetails principal) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(useCase.disconnectDiscord(actor(id,principal),rankingId));
  }

  public record DiscordConfiguration(
      @com.fasterxml.jackson.annotation.JsonProperty(value="webhookUrl",access=com.fasterxml.jackson.annotation.JsonProperty.Access.WRITE_ONLY)
      String webhookUrl) {
    @Override public String toString() { return "DiscordConfiguration[webhookUrl=REDACTED]"; }
  }
  private static RankingActor actor(UUID id, UserDetails principal) {
    if (id == null || principal == null) throw new RankingAccessDeniedException();
    return new RankingActor(id,principal.isEnabled() && principal.isAccountNonExpired()
        && principal.isAccountNonLocked() && principal.isCredentialsNonExpired());
  }
  @ExceptionHandler(RankingAccessDeniedException.class)
  public ResponseEntity<Map<String,String>> denied() { return error(HttpStatus.NOT_FOUND,"ranking.not_found"); }
  @ExceptionHandler(RankingArchivedReadOnlyException.class)
  public ResponseEntity<Map<String,String>> archived() { return error(HttpStatus.CONFLICT,"ranking.archived_read_only"); }
  @ExceptionHandler(HttpMessageNotReadableException.class)
  public ResponseEntity<Map<String,String>> malformed() { return error(HttpStatus.BAD_REQUEST,"integration.invalid_discord_webhook"); }
  @ExceptionHandler(CollectionIntegrationException.class)
  public ResponseEntity<Map<String,String>> failed(CollectionIntegrationException failure) {
    return switch (failure.reason()) {
      case INVALID_PRESENTATION -> error(HttpStatus.BAD_REQUEST, "integration.invalid_discord_presentation");
      case INVALID_WEBHOOK -> error(HttpStatus.BAD_REQUEST,"integration.invalid_discord_webhook");
      case KEY_UNAVAILABLE -> error(HttpStatus.SERVICE_UNAVAILABLE,"integration.key_unavailable");
      case INVALID_BACKFILL -> error(HttpStatus.BAD_REQUEST,"integration.invalid_backfill");
      case NOT_CONFIGURED -> error(HttpStatus.CONFLICT,"integration.not_configured");
      case STALE_REVISION -> error(HttpStatus.CONFLICT,"integration.stale_revision");
      case DISPATCH_DISABLED -> error(HttpStatus.CONFLICT,"integration.dispatch_disabled");
    };
  }
  private static ResponseEntity<Map<String,String>> error(HttpStatus status,String code) {
    return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("code",code));
  }
}
