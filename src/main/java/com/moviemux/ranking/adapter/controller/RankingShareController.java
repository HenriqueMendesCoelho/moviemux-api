package com.moviemux.ranking.adapter.controller;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.moviemux.ranking.domain.exception.RankingAccessDeniedException;
import com.moviemux.ranking.domain.exception.RankingShareUnavailableException;
import com.moviemux.ranking.domain.model.RankingShareToken;
import com.moviemux.ranking.domain.port.RankingShareSettings;
import com.moviemux.ranking.domain.port.SharedRankingAdmission;
import com.moviemux.ranking.domain.port.RankingAdmissionRequests;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController
@RequestMapping({"/movies/collections","/rankings"})
public class RankingShareController {
  private static final ObjectReader BODY=new ObjectMapper().readerFor(JsonNode.class)
      .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY,DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
  private final RankingShareSettings settings;
  private final SharedRankingAdmission admission;
  public RankingShareController(RankingShareSettings settings,SharedRankingAdmission admission) {
    this.settings=settings;this.admission=admission;
  }
  @GetMapping("/{rankingId}/settings/share")
  public ResponseEntity<TokenResponse> get(@PathVariable UUID rankingId,HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal) {
    empty(request);return ok(new TokenResponse(settings.current(rankingId,actor(id,principal))));
  }
  @PostMapping("/{rankingId}/settings/share/rotate")
  public ResponseEntity<TokenResponse> rotate(@PathVariable UUID rankingId,HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal) {
    if(request.getQueryString()!=null||request.getContentLengthLong()>1024) throw new InvalidShare();
    try {
      byte[] bytes=request.getInputStream().readNBytes(1025);
      if(bytes.length==0||bytes.length>1024) throw new InvalidShare();
      JsonNode body=BODY.readValue(bytes);
      if(body==null||!body.isObject()||body.size()!=1||!body.path("confirm").isBoolean()||!body.get("confirm").booleanValue())
        throw new InvalidShare();
    } catch(IOException invalid) { throw new InvalidShare(); }
    return ok(new TokenResponse(settings.rotate(rankingId,actor(id,principal))));
  }
  @GetMapping("/shared/admission")
  public ResponseEntity<RankingAdmissionRequests.Discovery> discover(HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal) {
    empty(request);return ok(admission.discover(token(request),actor(id,principal)));
  }
  @PostMapping("/shared/waitlist")
  public ResponseEntity<Void> waitlist(HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal) {
    empty(request);if(!admission.request(token(request),actor(id,principal))) throw new QueueFull();
    return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).build();
  }
  @PostMapping("/shared/join")
  public ResponseEntity<Void> join(HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal) {
    empty(request);admission.join(token(request),actor(id,principal));
    return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
  }
  private static String token(HttpServletRequest request) {
    var values=Collections.list(request.getHeaders("X-MovieMux-Share"));
    if(values.size()!=1||!RankingShareToken.valid(values.getFirst())) throw new RankingAccessDeniedException();
    return values.getFirst();
  }
  private static UUID actor(UUID id,UserDetails p) {
    if(id==null||p==null||!p.isEnabled()||!p.isAccountNonLocked()||!p.isAccountNonExpired()||!p.isCredentialsNonExpired())
      throw new RankingAccessDeniedException();
    return id;
  }
  private static void empty(HttpServletRequest request) {
    if(request.getQueryString()!=null||request.getContentLengthLong()>0) throw new InvalidShare();
    try { if(request.getInputStream().read()!=-1) throw new InvalidShare(); }
    catch(IOException invalid) { throw new InvalidShare(); }
  }
  public record TokenResponse(String token) {}
  private static final class InvalidShare extends RuntimeException {}
  private static final class QueueFull extends RuntimeException {}
  private static <T> ResponseEntity<T> ok(T result) { return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result); }
  private static ResponseEntity<Map<String,String>> error(HttpStatus status,String code) {
    return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("code",code));
  }
  @ExceptionHandler({RankingAccessDeniedException.class,MethodArgumentTypeMismatchException.class})
  public ResponseEntity<Map<String,String>> denied(){return error(HttpStatus.NOT_FOUND,"ranking.not_found");}
  @ExceptionHandler(InvalidShare.class)
  public ResponseEntity<Map<String,String>> invalid(){return error(HttpStatus.BAD_REQUEST,"ranking.invalid_admission");}
  @ExceptionHandler(QueueFull.class)
  public ResponseEntity<Map<String,String>> full(){return error(HttpStatus.CONFLICT,"ranking.waitlist_full");}
  @ExceptionHandler(RankingShareUnavailableException.class)
  public ResponseEntity<Map<String,String>> unavailable(){return error(HttpStatus.SERVICE_UNAVAILABLE,"ranking.share_unavailable");}
}
