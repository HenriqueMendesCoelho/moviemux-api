package com.moviemux.friendship.adapter.controller;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.*;
import com.moviemux.friendship.adapter.repository.postgres.FriendshipPostgres;
import com.moviemux.friendship.adapter.repository.postgres.FriendshipUsernamePostgres;
import com.moviemux.friendship.domain.FriendshipFailure;
import static com.moviemux.friendship.domain.FriendshipFailure.Reason.*;
import com.moviemux.friendship.domain.FriendshipView.*;
import com.moviemux.progression.domain.model.DisplayProgressionBadge;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/friendships")
public class FriendshipController {
 private final FriendshipPostgres store;
 private final FriendshipUsernamePostgres usernames;
 private static final Pattern UUID_PATTERN=Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
 private static final ObjectReader JSON=new ObjectMapper().readerFor(JsonNode.class)
    .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY,DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
 public FriendshipController(FriendshipPostgres store,FriendshipUsernamePostgres usernames){this.store=store;this.usernames=usernames;}
 @JsonInclude(JsonInclude.Include.ALWAYS)
 public record CandidateResponse(UUID recipientId,String displayName,String avatarUrl,DisplayProgressionBadge progressionBadge){}
 @JsonInclude(JsonInclude.Include.ALWAYS)
 public record FriendResponse(UUID friendshipId,String displayName,String avatarUrl,DisplayProgressionBadge progressionBadge,OffsetDateTime createdAt){}
 @JsonInclude(JsonInclude.Include.ALWAYS)
 public record PageResponse<T>(List<T> items,UUID nextCursor){}
 public record RequestReceipt(UUID friendshipId){}
 @JsonInclude(JsonInclude.Include.ALWAYS)
 public record UsernameResponse(String username,OffsetDateTime canChangeAt){}
 @JsonInclude(JsonInclude.Include.ALWAYS)
 public record LookupResponse(String username,String displayName,String avatarUrl,DisplayProgressionBadge progressionBadge){}
 @GetMapping("/username/me")
 public ResponseEntity<UsernameResponse> selfUsername(HttpServletRequest req,@AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal){
   UUID current=actor(id,principal);query(req,Set.of());
   var value=usernames.self(current);return ok(new UsernameResponse(value.username(),value.canChangeAt()));
 }
 @PutMapping("/username/me")
 public ResponseEntity<UsernameResponse> setUsername(HttpServletRequest req,@AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal){
   UUID current=actor(id,principal);var value=usernames.set(current,body(req,"username"));return ok(new UsernameResponse(value.username(),value.canChangeAt()));
 }
 @PostMapping("/lookup")
 public ResponseEntity<LookupResponse> lookup(HttpServletRequest req,@AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal){
   UUID current=actor(id,principal);var value=usernames.lookup(current,body(req,"username"));
   return ok(new LookupResponse(value.username(),value.identity().displayName(),null,value.identity().progressionBadge()));
 }
 @PostMapping("/requests/by-username")
 public ResponseEntity<RequestReceipt> requestUsername(HttpServletRequest req,@AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal){
   UUID current=actor(id,principal);var value=usernames.request(current,body(req,"username"));
   return ResponseEntity.status(value.created()?201:200).cacheControl(CacheControl.noStore()).body(new RequestReceipt(value.friendshipId()));
 }
 @GetMapping("/candidates")
 public ResponseEntity<PageResponse<CandidateResponse>> candidates(HttpServletRequest req,
    @AuthenticationPrincipal(expression="userid") UUID actor,@AuthenticationPrincipal UserDetails principal){
   UUID current=actor(actor,principal);query(req,Set.of("limit","after"));
   var p=store.candidates(current,after(req),limit(req));
   return ok(new PageResponse<>(p.items().stream().map(x->new CandidateResponse(x.recipientId(),x.identity().displayName(),x.identity().avatarUrl(),x.identity().progressionBadge())).toList(),p.nextCursor()));
 }
 @GetMapping
 public ResponseEntity<PageResponse<FriendResponse>> list(HttpServletRequest req,
    @AuthenticationPrincipal(expression="userid") UUID actor,@AuthenticationPrincipal UserDetails principal){
   UUID current=actor(actor,principal);query(req,Set.of("view","limit","after"));
   View view;
   try{view=View.valueOf(Objects.requireNonNull(req.getParameter("view")));}
   catch(IllegalArgumentException|NullPointerException invalid){throw fail(INVALID_REQUEST);}
   var p=store.list(current,view,after(req),limit(req));
   return ok(new PageResponse<>(p.items().stream().map(x->new FriendResponse(x.friendshipId(),x.identity().displayName(),x.identity().avatarUrl(),x.identity().progressionBadge(),x.createdAt())).toList(),p.nextCursor()));
 }
 @PostMapping("/requests")
 public ResponseEntity<RequestReceipt> request(HttpServletRequest req,
    @AuthenticationPrincipal(expression="userid") UUID actor,@AuthenticationPrincipal UserDetails principal){
   UUID current=actor(actor,principal);var data=body(req,"recipient_id");
   var r=store.request(current,uuid(data));
   return ResponseEntity.status(r.created()?201:200).cacheControl(CacheControl.noStore()).body(new RequestReceipt(r.friendshipId()));
 }
 @PostMapping("/{id}/{operation:accept|decline|remove|block|unblock}")
 public ResponseEntity<Void> act(@PathVariable String id,@PathVariable String operation,HttpServletRequest req,
    @AuthenticationPrincipal(expression="userid") UUID actor,@AuthenticationPrincipal UserDetails principal){
   UUID current=actor(actor,principal);empty(req);
   store.act(current,uuid(id),Action.valueOf(operation.toUpperCase(Locale.ROOT)));
   return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
 }
 private static <T> ResponseEntity<T> ok(T body){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);}
 private static FriendshipFailure fail(FriendshipFailure.Reason r){return new FriendshipFailure(r);}
 private static UUID actor(UUID id,UserDetails p){
   if(id==null||p==null||!p.isEnabled()||!p.isAccountNonLocked()||!p.isAccountNonExpired()||!p.isCredentialsNonExpired())throw fail(NOT_FOUND);
   return id;
 }
 private static void query(HttpServletRequest req,Set<String> allowed){
   if(req.getContentLengthLong()>0)throw fail(INVALID_REQUEST);
   for(var e:req.getParameterMap().entrySet())
     if(!allowed.contains(e.getKey())||e.getValue().length!=1)throw fail(INVALID_REQUEST);
 }
 private static int limit(HttpServletRequest req){
   String raw=req.getParameter("limit");if(raw==null)return 20;
   if(!raw.matches("[1-9][0-9]?"))throw fail(INVALID_REQUEST);
   int n=Integer.parseInt(raw);if(n>50)throw fail(INVALID_REQUEST);return n;
 }
 private static UUID after(HttpServletRequest req){String raw=req.getParameter("after");return raw==null?null:uuid(raw);}
 private static UUID uuid(String raw){if(raw==null||!UUID_PATTERN.matcher(raw).matches())throw fail(INVALID_REQUEST);return UUID.fromString(raw);}
 private static String body(HttpServletRequest req,String key){
   if(req.getQueryString()!=null||req.getContentLengthLong()>1024)throw fail(INVALID_REQUEST);
   try{
     byte[] bytes=req.getInputStream().readNBytes(1025);if(bytes.length==0||bytes.length>1024)throw fail(INVALID_REQUEST);
     JsonNode n=JSON.readValue(bytes);if(n==null||!n.isObject()||n.size()!=1||!n.path(key).isTextual())throw fail(INVALID_REQUEST);
     return n.get(key).textValue();
   }catch(IOException invalid){throw fail(INVALID_REQUEST);}
 }
 private static void empty(HttpServletRequest req){
   if(req.getQueryString()!=null||req.getContentLengthLong()>0)throw fail(INVALID_REQUEST);
   try{if(req.getInputStream().read()!=-1)throw fail(INVALID_REQUEST);}
   catch(IOException unreadable){throw fail(INVALID_REQUEST);}
 }
 @ExceptionHandler(FriendshipFailure.class)
 public ResponseEntity<Map<String,String>> error(FriendshipFailure e){
   var status=switch(e.reason()){
     case NOT_FOUND->404;case INVALID_REQUEST->400;
     case INCOMING_PENDING,COOLDOWN,INVALID_TRANSITION,USERNAME_UNAVAILABLE,USERNAME_COOLDOWN->409;case RATE_LIMIT,PENDING_LIMIT,LOOKUP_LIMIT->429;
   };
   return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("code","friendship."+e.reason().name().toLowerCase(Locale.ROOT)));
 }
 @ExceptionHandler({DataAccessException.class,TransactionException.class})
 public ResponseEntity<Map<String,String>> unavailable(){return ResponseEntity.status(500).cacheControl(CacheControl.noStore()).body(Map.of("code","friendship.operation_failed"));}
}
