package com.moviemux.avatar.adapter.controller;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.moviemux.avatar.adapter.image.AvatarImageProcessor;
import com.moviemux.avatar.application.ProfileAvatarService;
import com.moviemux.avatar.domain.AvatarFailure;
import static com.moviemux.avatar.domain.AvatarFailure.Reason.*;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Locale;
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
public class ProfileAvatarController {
 private final ProfileAvatarService service;
 private static final Pattern UUID_PATTERN=Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
 public ProfileAvatarController(ProfileAvatarService service){this.service=service;}
 @JsonInclude(JsonInclude.Include.ALWAYS)
 public record State(boolean enabled,String avatarUrl){}
 private static State from(ProfileAvatarService.State s){return new State(s.enabled(),s.avatarUrl());}
 private static UUID actor(UUID id,UserDetails p){
   if(id==null||p==null||!p.isEnabled()||!p.isAccountNonLocked()||!p.isAccountNonExpired()||!p.isCredentialsNonExpired())throw new AvatarFailure(NOT_FOUND);
   return id;
 }
 private static <T> ResponseEntity<T> ok(T value){return ResponseEntity.ok().cacheControl(CacheControl.noStore().cachePrivate()).body(value);}
 private static void empty(HttpServletRequest req){
   if(req.getQueryString()!=null||req.getContentLengthLong()>0)throw new AvatarFailure(INVALID_IMAGE);
   try{if(req.getInputStream().read()!=-1)throw new AvatarFailure(INVALID_IMAGE);}
   catch(IOException failure){throw new AvatarFailure(INVALID_IMAGE);}
 }
 @GetMapping("/user/avatar")
 public ResponseEntity<State> state(HttpServletRequest req,@AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal){
   empty(req);return ok(from(service.state(actor(id,principal))));
 }
 @PutMapping("/user/avatar")
 public ResponseEntity<State> upload(HttpServletRequest req,@AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal){
   UUID current=actor(id,principal);
   if(req.getQueryString()!=null)throw new AvatarFailure(INVALID_IMAGE);
   if(!service.state(current).enabled())throw new AvatarFailure(DISABLED);
   if(req.getContentLengthLong()>AvatarImageProcessor.MAX_INPUT)throw new AvatarFailure(TOO_LARGE);
   try{
     byte[] bytes=req.getInputStream().readNBytes(AvatarImageProcessor.MAX_INPUT+1);
     if(bytes.length>AvatarImageProcessor.MAX_INPUT)throw new AvatarFailure(TOO_LARGE);
     return ok(from(service.upload(current,req.getContentType(),bytes)));
   }catch(IOException failure){throw new AvatarFailure(INVALID_IMAGE);}
 }
 @DeleteMapping("/user/avatar")
 public ResponseEntity<State> remove(HttpServletRequest req,@AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal){
   empty(req);return ok(from(service.remove(actor(id,principal))));
 }
 @GetMapping("/avatars/{version}")
 public ResponseEntity<byte[]> image(@PathVariable String version,HttpServletRequest req,
     @AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal){
   empty(req);
   if(!UUID_PATTERN.matcher(version).matches())throw new AvatarFailure(NOT_FOUND);
   byte[] bytes=service.image(actor(id,principal),UUID.fromString(version));
   return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).contentLength(bytes.length)
     .cacheControl(CacheControl.noStore().cachePrivate()).header("X-Content-Type-Options","nosniff").body(bytes);
 }
 @ExceptionHandler(AvatarFailure.class)
 public ResponseEntity<Map<String,String>> error(AvatarFailure e){
   int status=switch(e.reason()){
     case INVALID_IMAGE->400;case TOO_LARGE->413;case DISABLED,UNAVAILABLE->503;case RATE_LIMIT->429;case NOT_FOUND->404;
   };
   return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).cacheControl(CacheControl.noStore().cachePrivate())
     .header("X-Content-Type-Options","nosniff").body(Map.of("code","avatar."+e.reason().name().toLowerCase(Locale.ROOT)));
 }
 @ExceptionHandler({DataAccessException.class,TransactionException.class})
 public ResponseEntity<Map<String,String>> unavailable(){
   return error(new AvatarFailure(UNAVAILABLE));
 }
}
