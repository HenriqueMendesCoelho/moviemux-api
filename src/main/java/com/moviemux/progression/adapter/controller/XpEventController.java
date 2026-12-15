package com.moviemux.progression.adapter.controller;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moviemux.progression.adapter.repository.postgres.XpEventPostgres;
import com.moviemux.progression.adapter.repository.postgres.XpEventPostgres.Event;
import com.moviemux.progression.domain.exception.ProgressionDeniedException;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/progression/events")
public class XpEventController {
  private static final int MAX_BODY = 1024;
  private static final com.fasterxml.jackson.databind.ObjectReader BODY = new ObjectMapper().readerFor(JsonNode.class)
      .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY, DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record EventResponse(UUID id,String title,String startsAt,String endsAt,String canceledAt) {
    static EventResponse from(Event e) {
      return e==null ? null : new EventResponse(e.id(),e.title(),e.startsAt().toInstant().toString(),
          e.endsAt().toInstant().toString(),e.canceledAt()==null?null:e.canceledAt().toInstant().toString());
    }
  }
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record Active(EventResponse event) {}

  private final XpEventPostgres events;
  public XpEventController(XpEventPostgres events) { this.events=events; }

  @GetMapping("/active")
  public ResponseEntity<Active> active(@AuthenticationPrincipal(expression="userid") UUID actor,
      @AuthenticationPrincipal UserDetails principal) {
    require(actor,principal,false);
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(new Active(EventResponse.from(events.active(actor))));
  }

  @GetMapping
  public ResponseEntity<List<EventResponse>> list(@AuthenticationPrincipal(expression="userid") UUID actor,
      @AuthenticationPrincipal UserDetails principal) {
    require(actor,principal,true);
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(events.list(actor).stream().map(EventResponse::from).toList());
  }

  @PostMapping
  public ResponseEntity<EventResponse> schedule(HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID actor,@AuthenticationPrincipal UserDetails principal) {
    require(actor,principal,true);
    try {
      byte[] raw = request.getInputStream().readNBytes(MAX_BODY+1);
      if (raw.length==0 || raw.length>MAX_BODY) throw new XpEventPostgres.InvalidEvent();
      JsonNode value = BODY.readValue(raw);
      if (value == null || !value.isObject() || value.size()!=3 || !value.path("title").isTextual()
          || !value.path("starts_at").isTextual() || !value.path("ends_at").isTextual()) {
        throw new XpEventPostgres.InvalidEvent();
      }
      var event=events.create(actor,value.path("title").textValue(),
          OffsetDateTime.parse(value.path("starts_at").textValue()),OffsetDateTime.parse(value.path("ends_at").textValue()));
      return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(EventResponse.from(event));
    } catch(IOException | DateTimeParseException malformed) {
      throw new XpEventPostgres.InvalidEvent();
    }
  }

  @DeleteMapping("/{id}")
  public ResponseEntity<Void> cancel(@PathVariable UUID id,
      @AuthenticationPrincipal(expression="userid") UUID actor,@AuthenticationPrincipal UserDetails principal) {
    require(actor,principal,true);
    events.cancel(actor,id);
    return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
  }

  private static void require(UUID actor, UserDetails principal, boolean admin) {
    if (actor==null || principal==null || !principal.isEnabled() || !principal.isAccountNonLocked()
        || !principal.isAccountNonExpired() || !principal.isCredentialsNonExpired()
        || (admin && principal.getAuthorities().stream().noneMatch(role -> "ROLE_ADM".equals(role.getAuthority())))) {
      throw new ProgressionDeniedException();
    }
  }

  @ExceptionHandler(ProgressionDeniedException.class)
  public ResponseEntity<Map<String,String>> denied() { return error(404,"progression.not_found"); }

  @ExceptionHandler(XpEventPostgres.InvalidEvent.class)
  public ResponseEntity<Map<String,String>> invalid() { return error(400,"progression.invalid_event"); }

  @ExceptionHandler(XpEventPostgres.EventConflict.class)
  public ResponseEntity<Map<String,String>> conflict() { return error(409,"progression.event_conflict"); }

  private static ResponseEntity<Map<String,String>> error(int status, String code) {
    return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("code",code));
  }
}
