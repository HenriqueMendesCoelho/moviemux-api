package com.moviemux.ranking.adapter.controller;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moviemux.ranking.domain.exception.CollectionIntegrationException;
import com.moviemux.ranking.domain.exception.RankingAccessDeniedException;
import com.moviemux.ranking.domain.exception.RankingArchivedReadOnlyException;
import com.moviemux.ranking.domain.model.CollectionDiscordPresentation;
import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.ranking.domain.usecase.CollectionIntegrationsUseCase;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({"/movies/collections/{rankingId}/integrations/discord/presentation",
    "/rankings/{rankingId}/integrations/discord/presentation"})
public class CollectionDiscordPresentationController {
  private final CollectionIntegrationsUseCase useCase;
  private final ObjectMapper strict = new ObjectMapper()
      .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
      .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
  public CollectionDiscordPresentationController(CollectionIntegrationsUseCase useCase) { this.useCase=useCase; }

  @GetMapping
  public ResponseEntity<PresentationResponse> get(@PathVariable UUID rankingId,
      @AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal) {
    return ok(useCase.presentation(actor(id,principal),rankingId));
  }

  @PatchMapping(consumes="application/json")
  public ResponseEntity<PresentationResponse> patch(@PathVariable UUID rankingId,@RequestBody String body,
      @AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal) {
    RankingActor actor=actor(id,principal);
    return ok(useCase.configurePresentation(actor,rankingId,parse(body)));
  }

  // Enforce exact field names, presence and types (no scalar coercion or duplicate keys).
  private CollectionDiscordPresentation parse(String body) {
    if (body==null || body.length()>4096) throw invalid();
    final JsonNode node;
    try { node=strict.readTree(body); }
    catch (com.fasterxml.jackson.core.JsonProcessingException malformed) { throw invalid(); }
    if (node==null || !node.isObject() || node.size()!=2 || !node.has("role_id") || !node.has("bot_name"))
      throw invalid();
    return new CollectionDiscordPresentation(nullableString(node.get("role_id")),nullableString(node.get("bot_name")));
  }
  private static String nullableString(JsonNode node) {
    if(node.isNull())return null;
    if(!node.isTextual())throw invalid();
    return node.textValue();
  }
  private static CollectionIntegrationException invalid() {
    return new CollectionIntegrationException(CollectionIntegrationException.Reason.INVALID_PRESENTATION);
  }

  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record PresentationResponse(@JsonProperty("role_id") String roleId,
                                     @JsonProperty("bot_name") String botName) {}
  private static ResponseEntity<PresentationResponse> ok(CollectionDiscordPresentation value) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(new PresentationResponse(value.roleId(),value.botName()));
  }
  private static RankingActor actor(UUID id,UserDetails principal) {
    if(id==null || principal==null)throw new RankingAccessDeniedException();
    return new RankingActor(id,principal.isEnabled()&&principal.isAccountNonExpired()
        &&principal.isAccountNonLocked()&&principal.isCredentialsNonExpired());
  }
  @ExceptionHandler(RankingAccessDeniedException.class)
  public ResponseEntity<Map<String,String>> denied() { return error(HttpStatus.NOT_FOUND,"ranking.not_found"); }
  @ExceptionHandler(RankingArchivedReadOnlyException.class)
  public ResponseEntity<Map<String,String>> archived() { return error(HttpStatus.CONFLICT,"ranking.archived_read_only"); }
  @ExceptionHandler(HttpMessageNotReadableException.class)
  public ResponseEntity<Map<String,String>> malformed() { return error(HttpStatus.BAD_REQUEST,"integration.invalid_discord_presentation"); }
  @ExceptionHandler(CollectionIntegrationException.class)
  public ResponseEntity<Map<String,String>> failed(CollectionIntegrationException failure) {
    return failure.reason()==CollectionIntegrationException.Reason.NOT_CONFIGURED
        ?error(HttpStatus.CONFLICT,"integration.not_configured"):malformed();
  }
  private static ResponseEntity<Map<String,String>> error(HttpStatus status,String code) {
    return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("code",code));
  }
}
