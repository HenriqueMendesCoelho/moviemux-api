package com.moviemux.progression.adapter.controller;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.moviemux.progression.domain.exception.ProgressionDeniedException;
import com.moviemux.progression.domain.exception.InvalidBadgeAcknowledgementException;
import com.moviemux.progression.domain.model.LevelProgress;
import com.moviemux.progression.domain.model.LevelBadge;
import com.moviemux.progression.domain.model.SemanticNavigation;
import com.moviemux.progression.domain.repository.AccountProgression;
import com.moviemux.progression.domain.repository.LegacyBadge;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/progression/me")
public class AccountProgressionController {
  private static final int MAX_BODY=512;
  private static final ObjectReader BODY=new ObjectMapper().readerFor(JsonNode.class)
      .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY,DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
  private static final Pattern UUID_PATTERN=Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
  private final AccountProgression progression;
  private final LegacyBadge badges;

  public AccountProgressionController(AccountProgression progression,LegacyBadge badges) { this.progression=progression;this.badges=badges; }

  @GetMapping
  public ResponseEntity<ProgressResponse> get(HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal) {
    requirePrincipal(id,principal);
    if(request.getQueryString()!=null) throw new IllegalArgumentException("Unexpected query");
    return response(id,progression.get(id));
  }

  @PostMapping("/navigation")
  public ResponseEntity<ProgressResponse> navigate(HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal) {
    requirePrincipal(id,principal);
    return response(id,progression.navigate(id,parse(request)));
  }

  @PostMapping("/badges/acknowledge")
  public ResponseEntity<ProgressResponse> acknowledge(HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal) {
    requirePrincipal(id,principal);
    try {
      if(request.getQueryString()!=null || request.getContentLengthLong()>MAX_BODY)
        throw new InvalidBadgeAcknowledgementException();
      byte[] bytes=request.getInputStream().readNBytes(MAX_BODY+1);
      if(bytes.length==0 || bytes.length>MAX_BODY) throw new InvalidBadgeAcknowledgementException();
      JsonNode body=BODY.readValue(bytes);
      if(body==null || !body.isObject() || body.size()!=2 || !body.has("highest_level_badge") ||
          !body.path("legacy_badge").isBoolean()) throw new InvalidBadgeAcknowledgementException();
      JsonNode level=body.get("highest_level_badge");
      if(!level.isNull() && (!level.isIntegralNumber() || !level.canConvertToInt()))
        throw new InvalidBadgeAcknowledgementException();
      return response(id,progression.acknowledge(id,level.isNull()?null:level.intValue(),
          body.get("legacy_badge").booleanValue()));
    } catch(IOException | IllegalArgumentException invalid) { throw new InvalidBadgeAcknowledgementException(); }
  }

  private static void requirePrincipal(UUID id,UserDetails principal) {
    if(id==null || principal==null || !principal.isEnabled() || !principal.isAccountNonLocked()
        || !principal.isAccountNonExpired() || !principal.isCredentialsNonExpired()) throw new ProgressionDeniedException();
  }
  private static SemanticNavigation parse(HttpServletRequest request) {
    if(request.getQueryString()!=null || request.getContentLengthLong()>MAX_BODY)
      throw new IllegalArgumentException("Invalid navigation");
    try {
      byte[] bytes=request.getInputStream().readNBytes(MAX_BODY+1);
      if(bytes.length==0 || bytes.length>MAX_BODY) throw new IllegalArgumentException("Invalid navigation");
      JsonNode body=BODY.readValue(bytes);
      if(body==null || !body.isObject() || !body.path("action").isTextual()) throw new IllegalArgumentException("Invalid navigation");
      var action=SemanticNavigation.Action.valueOf(body.get("action").textValue());
      int expected=switch(action) { case OPEN_COLLECTION->2; case OPEN_MOVIE_ENTRY->3; default->1; };
      if(body.size()!=expected) throw new IllegalArgumentException("Invalid navigation");
      UUID collection=body.has("collection_id")?uuid(body.get("collection_id")):null;
      UUID entry=body.has("entry_id")?uuid(body.get("entry_id")):null;
      return new SemanticNavigation(action,collection,entry);
    } catch(IOException malformed) { throw new IllegalArgumentException("Invalid navigation"); }
  }
  private static UUID uuid(JsonNode node) {
    if(!node.isTextual() || !UUID_PATTERN.matcher(node.textValue()).matches()) throw new IllegalArgumentException("Invalid target");
    return UUID.fromString(node.textValue());
  }
  private ResponseEntity<ProgressResponse> response(UUID accountId,LevelProgress value) {
    var acknowledged=progression.acknowledged(accountId);
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new ProgressResponse(value.policyVersion(),value.level(),
        decimal(value.totalXp()),decimal(value.xpIntoLevel()),decimal(value.xpToNextLevel()),badges.own(accountId),LevelBadge.highest(value.level()),
        acknowledged.acknowledgedLevelBadge(),acknowledged.acknowledgedLegacyBadge()));
  }
  private static String decimal(BigInteger units) { return new BigDecimal(units,1).toPlainString(); }
  public record ProgressResponse(String policyVersion,long level,String totalXp,String xpIntoLevel,String xpToNextLevel,boolean legacyBadge,@JsonInclude(JsonInclude.Include.ALWAYS) Integer highestLevelBadge,
      @JsonInclude(JsonInclude.Include.ALWAYS) Integer acknowledgedLevelBadge,boolean acknowledgedLegacyBadge) {}
  @ExceptionHandler(ProgressionDeniedException.class)
  public ResponseEntity<Map<String,String>> denied() { return error(HttpStatus.NOT_FOUND,"progression.not_found"); }
  @ExceptionHandler(InvalidBadgeAcknowledgementException.class)
  public ResponseEntity<Map<String,String>> invalidBadge() { return error(HttpStatus.BAD_REQUEST,"progression.invalid_acknowledgement"); }
  @ExceptionHandler(IllegalArgumentException.class)
  public ResponseEntity<Map<String,String>> invalid() { return error(HttpStatus.BAD_REQUEST,"progression.invalid_navigation"); }
  @ExceptionHandler({DataAccessException.class,TransactionException.class})
  public ResponseEntity<Map<String,String>> failed() { return error(HttpStatus.INTERNAL_SERVER_ERROR,"progression.operation_failed"); }
  private static ResponseEntity<Map<String,String>> error(HttpStatus status,String code) {
    return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("code",code));
  }
}
