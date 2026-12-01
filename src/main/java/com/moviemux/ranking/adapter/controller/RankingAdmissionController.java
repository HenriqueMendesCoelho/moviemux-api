package com.moviemux.ranking.adapter.controller;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.moviemux.progression.domain.model.DisplayProgressionBadge;
import java.time.OffsetDateTime;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.moviemux.ranking.domain.exception.RankingAccessDeniedException;
import com.moviemux.ranking.domain.model.RankingAdmission;
import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.ranking.domain.port.RankingAdmissionRequests;
import com.moviemux.ranking.domain.usecase.ManageRankingInvitationsUseCase;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Validator;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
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
@RequestMapping({"/movies/collections/{rankingId}", "/rankings/{rankingId}"})
public class RankingAdmissionController {
  private static final ObjectReader BODY=new ObjectMapper().readerFor(JsonNode.class)
      .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY,DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
  private static final Pattern UUID_PATTERN=Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
  private final RankingAdmissionRequests admission;
  private final ManageRankingInvitationsUseCase invitations;
  private final Validator validator;
  public RankingAdmissionController(RankingAdmissionRequests admission,ManageRankingInvitationsUseCase invitations,Validator validator) {
    this.admission=admission;this.invitations=invitations;this.validator=validator;
  }
  @GetMapping("/settings/admission")
  public ResponseEntity<RankingAdmissionRequests.Settings> settings(@PathVariable String rankingId,HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal) {
    empty(request);return ok(admission.settings(uuid(rankingId),actor(id,principal).userId()));
  }
  @PutMapping("/settings/admission")
  public ResponseEntity<RankingAdmissionRequests.Settings> set(@PathVariable String rankingId,HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal) {
    var body=object(request);
    if (body.size()!=2 || !body.path("admission").isTextual() || !body.path("confirm").isBoolean() ||
        !body.get("confirm").booleanValue()) throw new InvalidAdmission();
    RankingAdmission target;
    try { target=RankingAdmission.valueOf(body.get("admission").textValue()); }
    catch (IllegalArgumentException invalid) { throw new InvalidAdmission(); }
    return ok(admission.set(uuid(rankingId),actor(id,principal).userId(),target));
  }
  @GetMapping("/admission")
  public ResponseEntity<RankingAdmissionRequests.Discovery> discover(@PathVariable String rankingId,HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal) {
    empty(request);return ok(admission.discover(uuid(rankingId),actor(id,principal).userId()));
  }
  @PostMapping("/waitlist")
  public ResponseEntity<Void> request(@PathVariable String rankingId,HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal) {
    empty(request);
    if (!admission.request(uuid(rankingId),actor(id,principal).userId())) throw new QueueFull();
    return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).build();
  }
  @GetMapping("/waitlist")
  public ResponseEntity<List<RequestResponse>> list(@PathVariable String rankingId,HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal) {
    empty(request);return ok(admission.list(uuid(rankingId),actor(id,principal).userId()).stream().map(r->new RequestResponse(r.requestId(),r.displayName(),r.requestedAt(),r.progressionBadge(),r.avatarUrl())).toList());
  }
  @PostMapping("/waitlist/{requestId}/{decision:approve|reject}")
  public ResponseEntity<Void> decide(@PathVariable String rankingId,@PathVariable String requestId,@PathVariable String decision,
      HttpServletRequest request,@AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal) {
    empty(request);admission.decide(uuid(rankingId),actor(id,principal).userId(),uuid(requestId),"approve".equals(decision));
    return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
  }
  @PostMapping("/invitations/email")
  public ResponseEntity<Void> inviteEmail(@PathVariable String rankingId,HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal) {
    var body=object(request);
    if (body.size()!=1 || !body.path("email").isTextual()) throw new InvalidAdmission();
    var email=body.get("email").textValue().strip().toLowerCase(Locale.ROOT);
    if (email.codePointCount(0,email.length())>100 || email.codePoints().anyMatch(Character::isISOControl)
        || !validator.validate(new EmailBody(email)).isEmpty()) throw new InvalidAdmission();
    invitations.issueEmail(actor(id,principal),uuid(rankingId),email);
    return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).build();
  }
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record RequestResponse(UUID requestId,String displayName,OffsetDateTime requestedAt,DisplayProgressionBadge progressionBadge,String avatarUrl) {}
  private record EmailBody(@Email @NotBlank String email) {}
  private static RankingActor actor(UUID id,UserDetails p) {
    if (id==null||p==null||!p.isEnabled()||!p.isAccountNonLocked()||!p.isAccountNonExpired()||!p.isCredentialsNonExpired())
      throw new RankingAccessDeniedException();
    return new RankingActor(id,true);
  }
  private static UUID uuid(String value) {
    if (!UUID_PATTERN.matcher(value).matches()) throw new RankingAccessDeniedException();
    return UUID.fromString(value);
  }
  private static void empty(HttpServletRequest request) {
    if (request.getQueryString()!=null || request.getContentLengthLong()>0) throw new InvalidAdmission();
    try { if (request.getInputStream().read()!=-1) throw new InvalidAdmission(); }
    catch (IOException invalid) { throw new InvalidAdmission(); }
  }
  private static JsonNode object(HttpServletRequest request) {
    if (request.getQueryString()!=null || request.getContentLengthLong()>1024) throw new InvalidAdmission();
    try {
      byte[] bytes=request.getInputStream().readNBytes(1025);
      if (bytes.length==0||bytes.length>1024) throw new InvalidAdmission();
      JsonNode value=BODY.readValue(bytes);
      if (value==null||!value.isObject()) throw new InvalidAdmission();
      return value;
    } catch (IOException invalid) { throw new InvalidAdmission(); }
  }
  private static <T> ResponseEntity<T> ok(T result) { return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result); }
  private static ResponseEntity<Map<String,String>> error(HttpStatus status,String code) {
    return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("code",code));
  }
  private static final class InvalidAdmission extends RuntimeException {}
  private static final class QueueFull extends RuntimeException {}
  @ExceptionHandler(InvalidAdmission.class)
  public ResponseEntity<Map<String,String>> invalid() { return error(HttpStatus.BAD_REQUEST,"ranking.invalid_admission"); }
  @ExceptionHandler(QueueFull.class)
  public ResponseEntity<Map<String,String>> full() { return error(HttpStatus.CONFLICT,"ranking.waitlist_full"); }
  @ExceptionHandler({RankingAccessDeniedException.class,com.moviemux.ranking.domain.exception.RankingInvitationNotFoundException.class})
  public ResponseEntity<Map<String,String>> notFound() { return error(HttpStatus.NOT_FOUND,"ranking.not_found"); }
}
