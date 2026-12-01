package com.moviemux.wishlist.adapter.controller;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.*;
import com.moviemux.wishlist.adapter.repository.postgres.WishlistIntersectionPostgres;
import com.moviemux.wishlist.domain.exception.WishlistIntersectionFailure;
import static com.moviemux.wishlist.domain.exception.WishlistIntersectionFailure.Reason.*;
import com.moviemux.wishlist.domain.model.WishlistIntersection.*;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({"/movies/collections/{collection}/watchlists/{watchlist}/intersection",
    "/rankings/{collection}/watchlists/{watchlist}/intersection"})
public class WishlistIntersectionController {
  private static final int MAX_BODY=4096;
  private static final Pattern UUID_PATTERN=Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
  private static final Pattern POSITIVE=Pattern.compile("[1-9][0-9]{0,9}");
  private static final ObjectReader BODY=new ObjectMapper().readerFor(JsonNode.class)
      .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY,DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
  private final WishlistIntersectionPostgres store;
  public WishlistIntersectionController(WishlistIntersectionPostgres store){this.store=store;}
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record PageResponse(List<Item> items,Integer nextCursor){}
  private static WishlistIntersectionFailure fail(WishlistIntersectionFailure.Reason reason){return new WishlistIntersectionFailure(reason);}
  private static UUID actor(UUID id,UserDetails principal){
    if(id==null||principal==null||!principal.isEnabled()||!principal.isAccountNonLocked()||
        !principal.isAccountNonExpired()||!principal.isCredentialsNonExpired())throw fail(NOT_FOUND);
    return id;
  }
  private static UUID scope(String id){
    if(!UUID_PATTERN.matcher(id).matches())throw fail(NOT_FOUND);
    return UUID.fromString(id);
  }
  private static <T> ResponseEntity<T> ok(T body){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);}
  private static int positive(String value){
    if(!POSITIVE.matcher(value).matches())throw fail(INVALID);
    try{return Integer.parseInt(value);}catch(NumberFormatException invalid){throw fail(INVALID);}
  }
  private record Paging(int after,int limit){}
  private static Paging paging(HttpServletRequest req){
    try{if(req.getContentLengthLong()>0||req.getInputStream().read()!=-1)throw fail(INVALID);}
    catch(IOException e){throw fail(INVALID);}
    String query=req.getQueryString();
    Integer after=null,limit=null;
    if(query!=null){
      if(query.isEmpty()||query.length()>48)throw fail(INVALID);
      for(String part:query.split("&",-1)){
        if(part.startsWith("after=")&&after==null)after=positive(part.substring(6));
        else if(part.startsWith("limit=")&&limit==null)limit=positive(part.substring(6));
        else throw fail(INVALID);
      }
    }
    if(limit!=null&&limit>100)throw fail(INVALID);
    return new Paging(after==null?0:after,limit==null?50:limit);
  }
  private static List<Integer> selection(HttpServletRequest req){
    if(req.getQueryString()!=null||req.getContentLengthLong()>MAX_BODY)throw fail(INVALID);
    try{
      byte[] raw=req.getInputStream().readNBytes(MAX_BODY+1);
      if(raw.length==0||raw.length>MAX_BODY)throw fail(INVALID);
      JsonNode body=BODY.readValue(raw);
      if(body==null||!body.isObject()||body.size()!=1||!body.path("tmdb_ids").isArray())throw fail(INVALID);
      var values=body.get("tmdb_ids");
      if(values.isEmpty()||values.size()>100)throw fail(INVALID);
      var ids=new LinkedHashSet<Integer>();
      for(JsonNode id:values){
        if(!id.isIntegralNumber()||!id.canConvertToInt()||id.intValue()<=0||!ids.add(id.intValue()))throw fail(INVALID);
      }
      return List.copyOf(ids);
    }catch(IOException invalid){throw fail(INVALID);}
  }
  @GetMapping
  public ResponseEntity<PageResponse> list(@PathVariable String collection,@PathVariable String watchlist,
      HttpServletRequest req,@AuthenticationPrincipal(expression="userid") UUID user,@AuthenticationPrincipal UserDetails principal){
    var actor=actor(user,principal);var page=paging(req);
    var result=store.list(actor,scope(collection),scope(watchlist),page.after(),page.limit());
    return ok(new PageResponse(result.items(),result.nextCursor()));
  }
  @PostMapping("/remove")
  public ResponseEntity<Removal> remove(@PathVariable String collection,@PathVariable String watchlist,
      HttpServletRequest req,@AuthenticationPrincipal(expression="userid") UUID user,@AuthenticationPrincipal UserDetails principal){
    var actor=actor(user,principal);return ok(store.remove(actor,scope(collection),scope(watchlist),selection(req)));
  }
  @ExceptionHandler(WishlistIntersectionFailure.class)
  public ResponseEntity<Map<String,String>> error(WishlistIntersectionFailure failure){
    return switch(failure.reason()){
      case INVALID->error(400,"wishlist.invalid_intersection_request");
      case NOT_FOUND->error(404,"wishlist.not_found");
      case STALE->error(409,"wishlist.intersection_stale");
    };
  }
  @ExceptionHandler({DataAccessException.class,TransactionException.class})
  public ResponseEntity<Map<String,String>> unavailable(){return error(503,"wishlist.intersection_unavailable");}
  private static ResponseEntity<Map<String,String>> error(int status,String code){
    return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("code",code));
  }
}
