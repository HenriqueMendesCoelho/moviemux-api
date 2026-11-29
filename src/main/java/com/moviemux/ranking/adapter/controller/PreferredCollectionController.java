package com.moviemux.ranking.adapter.controller;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.*;
import com.moviemux.ranking.domain.exception.RankingAccessDeniedException;
import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.ranking.domain.usecase.ManagePreferredCollectionUseCase;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/user/movie-collection-preference")
public class PreferredCollectionController {
 private final ManagePreferredCollectionUseCase settings;
 private static final Pattern UUID_PATTERN=Pattern.compile("[a-fA-F0-9]{8}(?:-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}");
 private static final ObjectReader BODY=new ObjectMapper().readerFor(JsonNode.class).with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY,DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
 public PreferredCollectionController(ManagePreferredCollectionUseCase settings){this.settings=settings;}
 @GetMapping public ResponseEntity<Preference> current(@AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal,HttpServletRequest req){
  requireEmpty(req);return response(settings.current(actor(id,principal)));
 }
 @PutMapping public ResponseEntity<Preference> set(@AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal,HttpServletRequest req){
  var actor=actor(id,principal);
  if(req.getQueryString()!=null||req.getContentLengthLong()>512)throw new InvalidPreference();
  try{
    var bytes=req.getInputStream().readNBytes(513);
    if(bytes.length==0||bytes.length>512)throw new InvalidPreference();
    JsonNode node=BODY.readValue(bytes);
    if(node==null||!node.isObject()||node.size()!=1||!node.path("ranking_id").isTextual()||!UUID_PATTERN.matcher(node.get("ranking_id").asText()).matches())throw new InvalidPreference();
    return response(settings.set(actor,UUID.fromString(node.get("ranking_id").asText())));
  }catch(IOException invalid){throw new InvalidPreference();}
 }
 @DeleteMapping public ResponseEntity<Void> clear(@AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal,HttpServletRequest req){
  requireEmpty(req);settings.clear(actor(id,principal));return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
 }
 private void requireEmpty(HttpServletRequest req){
  if(req.getQueryString()!=null||req.getContentLengthLong()>0)throw new InvalidPreference();
  try{if(req.getInputStream().read()!=-1)throw new InvalidPreference();}catch(IOException invalid){throw new InvalidPreference();}
 }
 private RankingActor actor(UUID id,UserDetails principal){
  if(id==null||principal==null)throw new RankingAccessDeniedException();
  return new RankingActor(id,principal.isEnabled()&&principal.isAccountNonLocked()&&principal.isAccountNonExpired()&&principal.isCredentialsNonExpired());
 }
 @JsonInclude(JsonInclude.Include.ALWAYS) public record Preference(UUID rankingId){}
 private ResponseEntity<Preference> response(UUID id){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Preference(id));}
 private static class InvalidPreference extends RuntimeException{}
 @ExceptionHandler(InvalidPreference.class) ResponseEntity<Map<String,String>> invalid(){return ResponseEntity.badRequest().cacheControl(CacheControl.noStore()).body(Map.of("code","ranking.invalid_preference"));}
 @ExceptionHandler(RankingAccessDeniedException.class) ResponseEntity<Map<String,String>> denied(){return ResponseEntity.status(HttpStatus.NOT_FOUND).cacheControl(CacheControl.noStore()).body(Map.of("code","ranking.not_found"));}
}
