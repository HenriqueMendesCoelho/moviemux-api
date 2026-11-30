package com.moviemux.progression.adapter.controller;

import com.fasterxml.jackson.databind.*;
import com.moviemux.progression.domain.exception.ProgressionDeniedException;
import com.moviemux.progression.domain.repository.LegacyBadge;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/progression/admin/accounts/{accountId}/legacy-badge")
public class LegacyBadgeAdminController {
  private static final int MAX_BODY=128;
  private static final ObjectReader BODY=new ObjectMapper().readerFor(JsonNode.class)
      .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY,DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
  private final LegacyBadge badges;
  public LegacyBadgeAdminController(LegacyBadge badges) { this.badges=badges; }

  @GetMapping
  public ResponseEntity<BadgeResponse> get(HttpServletRequest request,@PathVariable UUID accountId,
      @AuthenticationPrincipal(expression="userid") UUID actor,@AuthenticationPrincipal UserDetails principal) {
    requireAdmin(actor,principal);
    if(request.getQueryString()!=null) throw new IllegalArgumentException("Unexpected query");
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new BadgeResponse(badges.adminGet(actor,accountId)));
  }
  @PutMapping
  public ResponseEntity<Void> set(HttpServletRequest request,@PathVariable UUID accountId,
      @AuthenticationPrincipal(expression="userid") UUID actor,@AuthenticationPrincipal UserDetails principal) {
    requireAdmin(actor,principal);
    badges.adminSet(actor,accountId,parse(request));
    return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
  }
  private static void requireAdmin(UUID actor,UserDetails p) {
    if(actor==null || p==null || !p.isEnabled() || !p.isAccountNonLocked() || !p.isAccountNonExpired()
        || !p.isCredentialsNonExpired() || p.getAuthorities().stream().noneMatch(a->"ROLE_ADM".equals(a.getAuthority())))
      throw new ProgressionDeniedException();
  }
  private static boolean parse(HttpServletRequest request) {
    if(request.getQueryString()!=null || request.getContentLengthLong()>MAX_BODY) throw new IllegalArgumentException("Invalid medal");
    try {
      byte[] bytes=request.getInputStream().readNBytes(MAX_BODY+1);
      if(bytes.length==0 || bytes.length>MAX_BODY) throw new IllegalArgumentException("Invalid medal");
      JsonNode body=BODY.readValue(bytes);
      if(body==null || !body.isObject() || body.size()!=1 || !body.path("granted").isBoolean())
        throw new IllegalArgumentException("Invalid medal");
      return body.get("granted").booleanValue();
    } catch(IOException malformed) { throw new IllegalArgumentException("Invalid medal"); }
  }
  public record BadgeResponse(boolean granted) {}
  @ExceptionHandler(ProgressionDeniedException.class)
  public ResponseEntity<Map<String,String>> denied() { return error(HttpStatus.NOT_FOUND,"progression.not_found"); }
  @ExceptionHandler(IllegalArgumentException.class)
  public ResponseEntity<Map<String,String>> invalid() { return error(HttpStatus.BAD_REQUEST,"progression.invalid_badge"); }
  @ExceptionHandler({DataAccessException.class,TransactionException.class})
  public ResponseEntity<Map<String,String>> failed() { return error(HttpStatus.INTERNAL_SERVER_ERROR,"progression.operation_failed"); }
  private static ResponseEntity<Map<String,String>> error(HttpStatus status,String code) {
    return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("code",code));
  }
}
