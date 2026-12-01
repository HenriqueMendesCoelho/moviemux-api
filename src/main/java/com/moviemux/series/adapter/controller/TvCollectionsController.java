package com.moviemux.series.adapter.controller;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.moviemux.ranking.domain.model.RankingNames;
import com.moviemux.series.domain.model.TvCollections.*;
import com.moviemux.series.domain.repository.TvCollectionMembership;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Validator;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import static com.moviemux.series.adapter.controller.TvCollectionHttp.*;

@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="tv.enabled", havingValue="true")
@RestController
@RequestMapping("/tv/collections")
public class TvCollectionsController {
  private final TvCollectionMembership collections;
  private final Validator validator;
  public TvCollectionsController(TvCollectionMembership collections,Validator validator){this.collections=collections;this.validator=validator;}
  @PostMapping
  public ResponseEntity<Summary> create(HttpServletRequest request,@AuthenticationPrincipal(expression="userid") UUID user,
      @AuthenticationPrincipal UserDetails principal){
    UUID actor=actor(user,principal);
    var value=body(request,Set.of("name","admission"));
    String name;try{name=RankingNames.normalize(text(value.get("name")));}catch(IllegalArgumentException e){throw new Invalid();}
    var result=collections.create(actor,name,mode(text(value.get("admission"))));
    return ResponseEntity.status(201).cacheControl(org.springframework.http.CacheControl.noStore()).body(result);
  }
  @GetMapping
  public ResponseEntity<PageResponse<Summary>> list(HttpServletRequest request,@AuthenticationPrincipal(expression="userid") UUID user,
      @AuthenticationPrincipal UserDetails principal){
    UUID actor=actor(user,principal);var p=paging(request);var result=collections.list(actor,p.after(),p.limit());
    return ok(new PageResponse<>(result.items(),result.nextCursor()));
  }
  @GetMapping("/{collection}")
  public ResponseEntity<Summary> detail(@PathVariable String collection,HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID user,@AuthenticationPrincipal UserDetails principal){
    empty(request);return ok(collections.detail(id(collection),actor(user,principal)));
  }
  @PutMapping("/{collection}/settings/admission")
  public ResponseEntity<Summary> setAdmission(@PathVariable String collection,HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID user,@AuthenticationPrincipal UserDetails principal){
    var value=body(request,Set.of("admission","confirm"));
    if(!value.path("confirm").isBoolean()||!value.get("confirm").booleanValue())throw new Invalid();
    return ok(collections.setAdmission(id(collection),actor(user,principal),mode(text(value.get("admission")))));
  }
  @GetMapping("/{collection}/admission")
  public ResponseEntity<AdmissionState> admission(@PathVariable String collection,HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID user,@AuthenticationPrincipal UserDetails principal){
    empty(request);return ok(collections.admission(id(collection),actor(user,principal)));
  }
  @PostMapping("/{collection}/join")
  public ResponseEntity<Void> join(@PathVariable String collection,HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID user,@AuthenticationPrincipal UserDetails principal){
    empty(request);collections.join(id(collection),actor(user,principal));return empty(204);
  }
  @PostMapping("/{collection}/invitations/email")
  public ResponseEntity<Void> invite(@PathVariable String collection,HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID user,@AuthenticationPrincipal UserDetails principal){
    var value=body(request,Set.of("email"));
    String email=text(value.get("email")).strip().toLowerCase(Locale.ROOT);
    if(email.codePointCount(0,email.length())>100||email.codePoints().anyMatch(Character::isISOControl)
      ||!validator.validate(new EmailBody(email)).isEmpty())throw new Invalid();
    collections.inviteEmail(id(collection),actor(user,principal),email);return empty(202);
  }
  @GetMapping("/invitations/incoming")
  public ResponseEntity<List<Invitation>> incoming(HttpServletRequest request,@AuthenticationPrincipal(expression="userid") UUID user,
      @AuthenticationPrincipal UserDetails principal){
    empty(request);return ok(collections.incoming(actor(user,principal)));
  }
  @PostMapping("/{collection}/invitations/{invitation}/accept")
  public ResponseEntity<Void> accept(@PathVariable String collection,@PathVariable String invitation,HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID user,@AuthenticationPrincipal UserDetails principal){
    empty(request);collections.accept(id(collection),id(invitation),actor(user,principal));return empty(204);
  }
  @GetMapping("/{collection}/members")
  public ResponseEntity<List<MemberPhoto>> members(@PathVariable String collection,HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID user,@AuthenticationPrincipal UserDetails principal){
    empty(request);return ok(collections.members(id(collection),actor(user,principal)).stream().map(MemberPhoto::from).toList());
  }
  @PutMapping("/{collection}/members/{membership}/capabilities")
  public ResponseEntity<Void> replace(@PathVariable String collection,@PathVariable String membership,HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID user,@AuthenticationPrincipal UserDetails principal){
    var value=body(request,Set.of("capabilities")).get("capabilities");
    if(!value.isArray()||value.size()>Capability.values().length)throw new Invalid();
    var grants=EnumSet.noneOf(Capability.class);
    for(var item:value){
      try{if(!grants.add(Capability.valueOf(text(item))))throw new Invalid();}
      catch(IllegalArgumentException e){throw new Invalid();}
    }
    collections.replaceCapabilities(id(collection),id(membership),actor(user,principal),grants);return empty(204);
  }
  private Admission mode(String value){try{return Admission.valueOf(value);}catch(IllegalArgumentException e){throw new Invalid();}}
  private record EmailBody(@Email @NotBlank String email){}
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record PageResponse<T>(List<T> items,UUID nextCursor){}
}
