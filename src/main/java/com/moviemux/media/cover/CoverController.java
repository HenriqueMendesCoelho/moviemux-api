package com.moviemux.media.cover;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.moviemux.avatar.adapter.image.AvatarImageProcessor;
import com.moviemux.avatar.domain.AvatarFailure;
import static com.moviemux.avatar.domain.AvatarFailure.Reason.*;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;

@RestController
public class CoverController{
 private final CoverService service;
 public CoverController(CoverService service){this.service=service;}
 @JsonInclude(JsonInclude.Include.ALWAYS)
 public record State(boolean enabled,boolean editable,UUID version){}
 private static State from(CoverService.State s){return new State(s.enabled(),s.editable(),s.version());}
 private UUID actor(UUID id,UserDetails principal){
  if(id==null||principal==null||!principal.isEnabled()||!principal.isAccountNonLocked()||!principal.isAccountNonExpired()||!principal.isCredentialsNonExpired())
   throw new AvatarFailure(NOT_FOUND);
  return id;
 }
 private CoverKind kind(HttpServletRequest req){return req.getRequestURI().substring(req.getContextPath().length()).startsWith("/user/wishlist/")?CoverKind.WATCHLIST:CoverKind.COLLECTION;}
 private static void empty(HttpServletRequest req){
  if(req.getQueryString()!=null||req.getContentLengthLong()>0)throw new AvatarFailure(INVALID_IMAGE);
  try{if(req.getInputStream().read()!=-1)throw new AvatarFailure(INVALID_IMAGE);}
  catch(IOException e){throw new AvatarFailure(INVALID_IMAGE);}
 }
 private <T> ResponseEntity<T> ok(T body){return ResponseEntity.ok().cacheControl(CacheControl.noStore().cachePrivate()).body(body);}
 private ResponseEntity<byte[]> jpeg(byte[] result){return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).contentLength(result.length)
   .cacheControl(CacheControl.noStore().cachePrivate()).header("X-Content-Type-Options","nosniff").body(result);}
 @GetMapping({"/movies/collections/{id}/cover","/rankings/{id}/cover","/user/wishlist/{id}/cover"})
 public ResponseEntity<State> state(@PathVariable UUID id,HttpServletRequest req,@AuthenticationPrincipal(expression="userid") UUID user,@AuthenticationPrincipal UserDetails principal){
  empty(req);return ok(from(service.state(kind(req),actor(user,principal),id)));
 }
 @PutMapping({"/movies/collections/{id}/cover","/rankings/{id}/cover","/user/wishlist/{id}/cover"})
 public ResponseEntity<State> upload(@PathVariable UUID id,HttpServletRequest req,@AuthenticationPrincipal(expression="userid") UUID user,@AuthenticationPrincipal UserDetails principal){
  UUID current=actor(user,principal);CoverKind kind=kind(req);
  if(req.getQueryString()!=null||req.getHeader("Content-Encoding")!=null)throw new AvatarFailure(INVALID_IMAGE);
  var state=service.state(kind,current,id);
  if(!state.enabled())throw new AvatarFailure(DISABLED);
  if(!state.editable())throw new AvatarFailure(NOT_FOUND);
  if(req.getContentLengthLong()>AvatarImageProcessor.MAX_INPUT)throw new AvatarFailure(TOO_LARGE);
  try{byte[] image=req.getInputStream().readNBytes(AvatarImageProcessor.MAX_INPUT+1);
   if(image.length>AvatarImageProcessor.MAX_INPUT)throw new AvatarFailure(TOO_LARGE);
   return ok(from(service.upload(kind,current,id,req.getContentType(),image)));
  }catch(IOException e){throw new AvatarFailure(INVALID_IMAGE);}
 }
 @DeleteMapping({"/movies/collections/{id}/cover","/rankings/{id}/cover","/user/wishlist/{id}/cover"})
 public ResponseEntity<State> delete(@PathVariable UUID id,HttpServletRequest req,@AuthenticationPrincipal(expression="userid") UUID user,@AuthenticationPrincipal UserDetails principal){
  empty(req);return ok(from(service.remove(kind(req),actor(user,principal),id)));
 }
 @GetMapping({"/movies/collections/{id}/cover/image","/rankings/{id}/cover/image","/user/wishlist/{id}/cover/image"})
 public ResponseEntity<byte[]> image(@PathVariable UUID id,HttpServletRequest req,@AuthenticationPrincipal(expression="userid") UUID user,@AuthenticationPrincipal UserDetails principal){
  empty(req);return jpeg(service.image(kind(req),actor(user,principal),id));
 }
 @GetMapping({"/public/movies/collections/{id}/cover/image","/public/rankings/{id}/cover/image"})
 public ResponseEntity<byte[]> publicImage(@PathVariable UUID id,HttpServletRequest req){empty(req);return jpeg(service.publicImage(id,null));}
 @GetMapping({"/public/movies/collections/shared/cover/image","/public/rankings/shared/cover/image"})
 public ResponseEntity<byte[]> sharedImage(HttpServletRequest req){
  empty(req);var headers=java.util.Collections.list(req.getHeaders("X-MovieMux-Share"));
  if(headers.size()!=1)throw new AvatarFailure(NOT_FOUND);
  return jpeg(service.publicImage(null,headers.getFirst()));
 }
 @ExceptionHandler(AvatarFailure.class)
 public ResponseEntity<Map<String,String>> error(AvatarFailure e){
  int status=switch(e.reason()){case INVALID_IMAGE->400;case TOO_LARGE->413;case DISABLED,UNAVAILABLE->503;case RATE_LIMIT->429;case NOT_FOUND->404;};
  return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).cacheControl(CacheControl.noStore().cachePrivate()).header("X-Content-Type-Options","nosniff").body(Map.of("code","cover."+e.reason().name().toLowerCase(Locale.ROOT)));
 }
 @ExceptionHandler({DataAccessException.class,TransactionException.class})
 public ResponseEntity<Map<String,String>> unavailable(){return error(new AvatarFailure(UNAVAILABLE));}
}
