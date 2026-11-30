package com.moviemux.rankingcontent.adapter.controller;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.rankingcontent.domain.exception.*;
import com.moviemux.rankingcontent.domain.model.BulkRatingCopyCommand;
import com.moviemux.rankingcontent.domain.usecase.ApplyOwnRatingsBulkUseCase;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({"/movies/collections/{destinationRankingId}/ratings/me/copy-bulk-apply",
    "/rankings/{destinationRankingId}/ratings/me/copy-bulk-apply"})
public class ApplyOwnRatingsBulkController {
  private static final int MAX_BODY_BYTES=32*1024;
  private static final Pattern UUID_PATTERN=Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
  private static final ObjectReader BODY=new ObjectMapper().readerFor(JsonNode.class)
    .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY,DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
  private final ApplyOwnRatingsBulkUseCase copies;
  public ApplyOwnRatingsBulkController(ApplyOwnRatingsBulkUseCase copies){this.copies=copies;}
  @PostMapping
  public ResponseEntity<Receipt> apply(@PathVariable String destinationRankingId,HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID actorId,@AuthenticationPrincipal UserDetails principal){
    if(actorId==null||principal==null||!principal.isEnabled()||!principal.isAccountNonLocked()
        ||!principal.isAccountNonExpired()||!principal.isCredentialsNonExpired())throw new RankingEntriesDeniedException();
    if(!UUID_PATTERN.matcher(destinationRankingId).matches())throw new RankingEntriesDeniedException();
    var result=copies.apply(new RankingActor(actorId,true),parse(request,UUID.fromString(destinationRankingId)));
    var items=new ArrayList<ItemReceipt>();
    for(int i=0;i<result.size();i++)items.add(new ItemReceipt(i,result.get(i).roundId(),result.get(i).score()));
    return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(new Receipt(List.copyOf(items)));
  }
  private BulkRatingCopyCommand parse(HttpServletRequest request,UUID destination){
    if(request.getQueryString()!=null||request.getContentLengthLong()>MAX_BODY_BYTES)throw new InvalidRatingCopyException();
    try{
      byte[] bytes=request.getInputStream().readNBytes(MAX_BODY_BYTES+1);
      if(bytes.length==0||bytes.length>MAX_BODY_BYTES)throw new InvalidRatingCopyException();
      JsonNode body=BODY.readValue(bytes);
      if(body==null||!body.isObject()||body.size()!=2)throw new InvalidRatingCopyException();
      UUID source=uuid(body,"source_ranking_id");var values=body.path("items");
      if(!values.isArray()||values.isEmpty()||values.size()>50)throw new InvalidRatingCopyException();
      var items=new ArrayList<BulkRatingCopyCommand.Item>();
      for(var item:values){
        if(!item.isObject()||item.size()!=3||!item.path("preview_token").isTextual())throw new InvalidRatingCopyException();
        items.add(new BulkRatingCopyCommand.Item(uuid(item,"destination_entry_id"),uuid(item,"destination_round_id"),item.get("preview_token").textValue()));
      }
      return new BulkRatingCopyCommand(source,destination,List.copyOf(items));
    }catch(IOException malformed){throw new InvalidRatingCopyException();}
  }
  private UUID uuid(JsonNode node,String field){
    var value=node.path(field);
    if(!value.isTextual()||!UUID_PATTERN.matcher(value.textValue()).matches())throw new InvalidRatingCopyException();
    return UUID.fromString(value.textValue());
  }
  public record ItemReceipt(int index,UUID roundId,int score){@Override public String toString(){return "ItemReceipt[redacted]";}}
  public record Receipt(List<ItemReceipt> items){@Override public String toString(){return "Receipt[redacted]";}}
  @ExceptionHandler(InvalidRatingCopyException.class)
  public ResponseEntity<Map<String,String>> invalid(){return error(HttpStatus.BAD_REQUEST,"ranking.invalid_rating_copy");}
  @ExceptionHandler(RankingEntriesDeniedException.class)
  public ResponseEntity<Map<String,String>> missing(){return error(HttpStatus.NOT_FOUND,"ranking.not_found");}
  @ExceptionHandler(StaleRatingCopyException.class)
  public ResponseEntity<Map<String,String>> stale(){return error(HttpStatus.CONFLICT,"ranking.rating_copy_stale");}
  @ExceptionHandler(DuplicateOwnRoundRatingException.class)
  public ResponseEntity<Map<String,String>> duplicate(){return error(HttpStatus.CONFLICT,"ranking.rating_exists");}
  @ExceptionHandler(RatingCopyUnavailableException.class)
  public ResponseEntity<Map<String,String>> unavailable(){return error(HttpStatus.SERVICE_UNAVAILABLE,"ranking.rating_copy_unavailable");}
  @ExceptionHandler({DataAccessException.class,TransactionException.class})
  public ResponseEntity<Map<String,String>> failed(){return error(HttpStatus.INTERNAL_SERVER_ERROR,"ranking.operation_failed");}
  private static ResponseEntity<Map<String,String>> error(HttpStatus status,String code){return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("code",code));}
}
