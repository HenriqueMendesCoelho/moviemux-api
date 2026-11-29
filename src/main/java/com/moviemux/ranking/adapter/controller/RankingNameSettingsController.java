package com.moviemux.ranking.adapter.controller;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.moviemux.ranking.domain.exception.InvalidRankingNameException;
import com.moviemux.ranking.domain.exception.RankingAccessDeniedException;
import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.ranking.domain.model.RankingName;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.moviemux.ranking.domain.usecase.ManageRankingNameUseCase;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({"/movies/collections/{rankingId}/settings/name", "/rankings/{rankingId}/settings/name"})
public class RankingNameSettingsController {
  private static final int MAX_BODY_BYTES = 4096;
  private static final ObjectReader BODY = new ObjectMapper().readerFor(JsonNode.class)
      .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY, DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
  private static final Pattern UUID_PATTERN =
      Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
  private final ManageRankingNameUseCase settings;

  public RankingNameSettingsController(ManageRankingNameUseCase settings) { this.settings = settings; }

  @GetMapping
  public ResponseEntity<NameResponse> current(@PathVariable String rankingId, HttpServletRequest request,
      @AuthenticationPrincipal(expression = "userid") UUID actorId, @AuthenticationPrincipal UserDetails principal) {
    var actor = actor(actorId, principal);
    var rank = scope(rankingId);
    if (request.getQueryString() != null || request.getContentLengthLong() > 0)
      throw new InvalidRankingNameException();
    try {
      if (request.getInputStream().read() != -1) throw new InvalidRankingNameException();
    } catch (IOException invalid) {
      throw new InvalidRankingNameException();
    }
    return response(settings.current(actor, rank));
  }

  @PutMapping
  public ResponseEntity<NameResponse> set(@PathVariable String rankingId, HttpServletRequest request,
      @AuthenticationPrincipal(expression = "userid") UUID actorId, @AuthenticationPrincipal UserDetails principal) {
    var actor = actor(actorId, principal);
    var rank = scope(rankingId);
    return response(settings.set(actor, rank, parse(request)));
  }

  private String parse(HttpServletRequest request) {
    if (request.getQueryString() != null || request.getContentLengthLong() > MAX_BODY_BYTES)
      throw new InvalidRankingNameException();
    try {
      byte[] bytes = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
      if (bytes.length == 0 || bytes.length > MAX_BODY_BYTES) throw new InvalidRankingNameException();
      JsonNode body = BODY.readValue(bytes);
      if (body == null || !body.isObject() || body.size() != 1 || !body.path("name").isTextual())
        throw new InvalidRankingNameException();
      return body.get("name").textValue();
    } catch (IOException invalid) {
      throw new InvalidRankingNameException();
    }
  }

  private RankingActor actor(UUID actorId, UserDetails principal) {
    if (actorId == null || principal == null) throw new RankingAccessDeniedException();
    return new RankingActor(actorId, principal.isEnabled() && principal.isAccountNonLocked()
        && principal.isAccountNonExpired() && principal.isCredentialsNonExpired());
  }

  private UUID scope(String value) {
    if (value == null || !UUID_PATTERN.matcher(value).matches()) throw new RankingAccessDeniedException();
    return UUID.fromString(value);
  }

  private ResponseEntity<NameResponse> response(RankingName value) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new NameResponse(value.name()));
  }

  public record NameResponse(@JsonInclude(JsonInclude.Include.ALWAYS) String name) {}

  @ExceptionHandler(InvalidRankingNameException.class)
  public ResponseEntity<Map<String, String>> invalid() {
    return error(HttpStatus.BAD_REQUEST, "ranking.invalid_name");
  }

  @ExceptionHandler(RankingAccessDeniedException.class)
  public ResponseEntity<Map<String, String>> notFound() { return error(HttpStatus.NOT_FOUND, "ranking.not_found"); }

  private static ResponseEntity<Map<String, String>> error(HttpStatus status, String code) {
    return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("code", code));
  }
}
