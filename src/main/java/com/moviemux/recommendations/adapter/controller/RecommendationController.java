package com.moviemux.recommendations.adapter.controller;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.*;
import com.moviemux.progression.domain.model.DisplayProgressionBadge;
import com.moviemux.recommendations.adapter.repository.postgres.RecommendationPostgres;
import com.moviemux.recommendations.domain.exception.RecommendationFailure;
import static com.moviemux.recommendations.domain.exception.RecommendationFailure.Reason.*;
import com.moviemux.recommendations.domain.model.RecommendationInput;
import com.moviemux.recommendations.domain.model.RecommendationView.*;
import com.moviemux.recommendations.domain.model.RecommendationView.MediaType;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.http.*;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.TransactionException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/recommendations")
public class RecommendationController {
 private static final int MAX_BODY=8192;
 private static final Pattern UUID_PATTERN=Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
 private static final ObjectReader BODY=new ObjectMapper().readerFor(JsonNode.class)
    .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY,DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
 private final RecommendationPostgres store;
 public RecommendationController(RecommendationPostgres store){this.store=store;}
 @JsonInclude(JsonInclude.Include.ALWAYS)
 public record IdentityResponse(String displayName,String avatarUrl,DisplayProgressionBadge progressionBadge){}
 @JsonInclude(JsonInclude.Include.ALWAYS)
 public record RecipientResponse(UUID recipientId,String displayName,String avatarUrl,DisplayProgressionBadge progressionBadge){}
 @JsonInclude(JsonInclude.Include.ALWAYS)
 public record ItemResponse(UUID recommendationId,Direction direction,IdentityResponse counterpart,
    MediaType mediaType,int tmdbId,String title,String posterPath,String message,OffsetDateTime createdAt,boolean unread,
    String response,OffsetDateTime respondedAt){}
 @JsonInclude(JsonInclude.Include.ALWAYS)
 public record PageResponse<T>(List<T> items,UUID nextCursor){}
 public record Count(long count){}
 private static <T> ResponseEntity<T> ok(T body){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);}
 private static UUID actor(UUID id,UserDetails p){
   if(id==null||p==null||!p.isEnabled()||!p.isAccountNonLocked()||!p.isAccountNonExpired()||!p.isCredentialsNonExpired())
     throw new RecommendationFailure(NOT_FOUND);
   return id;
 }
 @GetMapping("/recipients")
 public ResponseEntity<PageResponse<RecipientResponse>> recipients(HttpServletRequest req,
      @AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails p){
   UUID current=actor(id,p);query(req,Set.of("limit","after"));
   var page=store.recipients(current,after(req),limit(req));
   return ok(new PageResponse<>(page.items().stream().map(x->new RecipientResponse(x.recipientId(),
       x.identity().displayName(),x.identity().avatarUrl(),x.identity().progressionBadge())).toList(),page.nextCursor()));
 }
 @GetMapping
 public ResponseEntity<PageResponse<ItemResponse>> list(HttpServletRequest req,
      @AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails p){
   UUID current=actor(id,p);query(req,Set.of("direction","limit","after"));
   Direction direction;
   try{direction=Direction.valueOf(Objects.requireNonNull(req.getParameter("direction")));}
   catch(IllegalArgumentException|NullPointerException e){throw new RecommendationFailure(INVALID_REQUEST);}
   var page=store.list(current,direction,after(req),limit(req));
   return ok(new PageResponse<>(page.items().stream().map(RecommendationController::item).toList(),page.nextCursor()));
 }
 @GetMapping("/unread-count")
 public ResponseEntity<Count> count(HttpServletRequest req,@AuthenticationPrincipal(expression="userid") UUID id,
      @AuthenticationPrincipal UserDetails p){
   UUID current=actor(id,p);query(req,Set.of());return ok(new Count(store.unread(current)));
 }
 @PostMapping
 public ResponseEntity<ItemResponse> send(HttpServletRequest req,@AuthenticationPrincipal(expression="userid") UUID id,
      @AuthenticationPrincipal UserDetails p){
   UUID current=actor(id,p);var body=body(req,Set.of("recipient_id","media_type","tmdb_id","title","poster_path","message"));
   UUID recipient=uuid(string(body.get("recipient_id"),false));
   MediaType media;
   try{media=MediaType.valueOf(string(body.get("media_type"),false));}
   catch(IllegalArgumentException e){throw new RecommendationFailure(INVALID_REQUEST);}
   var tmdb=body.get("tmdb_id");
   if(!tmdb.isIntegralNumber()||!tmdb.canConvertToInt()||tmdb.intValue()<1)throw new RecommendationFailure(INVALID_REQUEST);
   var card=new Card(media,tmdb.intValue(),RecommendationInput.text(string(body.get("title"),false),150,false,false),
      RecommendationInput.poster(string(body.get("poster_path"),true)),RecommendationInput.text(string(body.get("message"),true),500,true,true));
   return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(item(store.send(current,recipient,card)));
 }
 @PostMapping("/{recommendationId}/read")
 public ResponseEntity<Void> read(@PathVariable String recommendationId,HttpServletRequest req,
      @AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails p){
   UUID current=actor(id,p);empty(req);store.read(current,uuid(recommendationId));
   return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
 }
 @PostMapping("/{recommendationId}/respond")
 public ResponseEntity<ItemResponse> respond(@PathVariable String recommendationId,HttpServletRequest req,
      @AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails p){
   UUID current=actor(id,p);var body=body(req,Set.of("response"));
   return ok(item(store.respond(current,uuid(recommendationId),RecommendationInput.text(string(body.get("response"),false),500,false,true))));
 }
 private static ItemResponse item(Item item){
   var peer=item.counterpart();var card=item.card();
   return new ItemResponse(item.recommendationId(),item.direction(),new IdentityResponse(peer.displayName(),peer.avatarUrl(),peer.progressionBadge()),
      card.mediaType(),card.tmdbId(),card.title(),card.posterPath(),card.message(),item.createdAt(),item.unread(),item.response(),item.respondedAt());
 }
 private static void query(HttpServletRequest req,Set<String> allowed){
   for(var e:req.getParameterMap().entrySet())
     if(!allowed.contains(e.getKey())||e.getValue().length!=1)throw new RecommendationFailure(INVALID_REQUEST);
 }
 private static int limit(HttpServletRequest req){
   String raw=req.getParameter("limit");if(raw==null)return 20;
   if(!raw.matches("[1-9][0-9]?"))throw new RecommendationFailure(INVALID_REQUEST);
   int value=Integer.parseInt(raw);if(value>50)throw new RecommendationFailure(INVALID_REQUEST);return value;
 }
 private static UUID after(HttpServletRequest req){String raw=req.getParameter("after");return raw==null?null:uuid(raw);}
 private static UUID uuid(String raw){
   if(raw==null||!UUID_PATTERN.matcher(raw).matches())throw new RecommendationFailure(INVALID_REQUEST);
   return UUID.fromString(raw);
 }
 private static String string(JsonNode n,boolean nullable){
   if(nullable&&n.isNull())return null;
   if(!n.isTextual())throw new RecommendationFailure(INVALID_REQUEST);
   return n.textValue();
 }
 private static JsonNode body(HttpServletRequest req,Set<String> keys){
   if(req.getQueryString()!=null || req.getContentLengthLong()>MAX_BODY)throw new RecommendationFailure(INVALID_REQUEST);
   try{
     byte[] bytes=req.getInputStream().readNBytes(MAX_BODY+1);
     if(bytes.length==0||bytes.length>MAX_BODY)throw new RecommendationFailure(INVALID_REQUEST);
     JsonNode n=BODY.readValue(bytes);
     if(n==null||!n.isObject()||n.size()!=keys.size()||keys.stream().anyMatch(key->!n.has(key)))throw new RecommendationFailure(INVALID_REQUEST);
     return n;
   }catch(IOException e){throw new RecommendationFailure(INVALID_REQUEST);}
 }
 private static void empty(HttpServletRequest req){
   if(req.getQueryString()!=null||req.getContentLengthLong()>0)throw new RecommendationFailure(INVALID_REQUEST);
   try{if(req.getInputStream().read()!=-1)throw new RecommendationFailure(INVALID_REQUEST);}
   catch(IOException e){throw new RecommendationFailure(INVALID_REQUEST);}
 }
 @ExceptionHandler({DataAccessException.class,TransactionException.class})
 public ResponseEntity<Map<String,String>> unavailable(){
   return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).cacheControl(CacheControl.noStore())
     .body(Map.of("code","recommendation.operation_failed"));
 }
 @ExceptionHandler(RecommendationFailure.class)
 public ResponseEntity<Map<String,String>> error(RecommendationFailure e){
   var status=switch(e.reason()){
     case NOT_FOUND->HttpStatus.NOT_FOUND;case INVALID_REQUEST->HttpStatus.BAD_REQUEST;
     case ALREADY_RESPONDED->HttpStatus.CONFLICT;case RATE_LIMIT->HttpStatus.TOO_MANY_REQUESTS;
     case TV_DISABLED->HttpStatus.SERVICE_UNAVAILABLE;
   };
   return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("code","recommendation."+e.reason().name().toLowerCase(Locale.ROOT)));
 }
}
