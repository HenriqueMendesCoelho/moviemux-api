package com.moviemux.rankingcontent.adapter.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.moviemux.rankingcontent.domain.model.RatingComment;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.rankingcontent.domain.exception.*;
import com.moviemux.rankingcontent.domain.usecase.WriteOwnRoundRatingUseCase;
import com.moviemux.rankingcontent.domain.model.OwnRatingRecovery;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController
@RequestMapping({"/movies/collections/{rankingId}/rounds/{roundId}/rating/me", "/rankings/{rankingId}/rounds/{roundId}/rating/me"})
public class OwnRoundRatingController {
  private final WriteOwnRoundRatingUseCase useCase;
  public OwnRoundRatingController(WriteOwnRoundRatingUseCase useCase){this.useCase=useCase;}
  @PostMapping
  public ResponseEntity<RatingResponse> create(@PathVariable UUID rankingId,@PathVariable UUID roundId,
      @RequestBody JsonNode body,@AuthenticationPrincipal(expression="userid") UUID actorId,
      @AuthenticationPrincipal UserDetails principal) {
    var actor=actor(actorId,principal);int score=score(body);
    var comment=comment(body);
    var result=comment.supplied()?useCase.create(actor,rankingId,roundId,score,comment):useCase.create(actor,rankingId,roundId,score);
    return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(new RatingResponse(result.roundId(),result.score(),result.comment()));
  }
  @PatchMapping
  public ResponseEntity<RatingResponse> update(@PathVariable UUID rankingId,@PathVariable UUID roundId,
      @RequestBody JsonNode body,@AuthenticationPrincipal(expression="userid") UUID actorId,
      @AuthenticationPrincipal UserDetails principal) {
    var actor=actor(actorId,principal);int score=score(body);
    var comment=comment(body);
    var result=comment.supplied()?useCase.update(actor,rankingId,roundId,score,comment):useCase.update(actor,rankingId,roundId,score);
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new RatingResponse(result.roundId(),result.score(),result.comment()));
  }
  @DeleteMapping
  public ResponseEntity<OwnRatingRecovery.Removal> remove(@PathVariable UUID rankingId,@PathVariable UUID roundId,
      @AuthenticationPrincipal(expression="userid") UUID actorId,@AuthenticationPrincipal UserDetails principal) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(useCase.remove(actor(actorId,principal),rankingId,roundId));
  }
  @PostMapping("/restore")
  public ResponseEntity<RestorationResponse> restore(@PathVariable UUID rankingId,@PathVariable UUID roundId,
      @AuthenticationPrincipal(expression="userid") UUID actorId,@AuthenticationPrincipal UserDetails principal) {
    var restored=useCase.restore(actor(actorId,principal),rankingId,roundId);
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new RestorationResponse(restored.roundId(),restored.score(),restored.comment()));
  }
  private RankingActor actor(UUID actorId,UserDetails principal) {
    if(actorId==null || principal==null)throw new RankingEntriesDeniedException();
    return new RankingActor(actorId,principal.isEnabled() && principal.isAccountNonLocked()
        && principal.isAccountNonExpired() && principal.isCredentialsNonExpired());
  }
  private int score(JsonNode body) {
    if(body==null || !body.isObject() || !body.path("score").isIntegralNumber() || !body.path("score").canConvertToInt())throw new InvalidOwnRoundRatingException();
    int value=body.path("score").intValue();
    if(value<0 || value>10)throw new InvalidOwnRoundRatingException();
    return value;
  }
  private RatingComment comment(JsonNode body) {
    var value=body.get("comment");
    if(value==null)return RatingComment.omitted();
    if(value.isNull())return RatingComment.supplied(null);
    if(!value.isTextual())throw new InvalidOwnRoundRatingException();
    return RatingComment.supplied(value.textValue());
  }
  public record RestorationResponse(UUID roundId,@JsonInclude(JsonInclude.Include.ALWAYS) Integer score,@JsonInclude(JsonInclude.Include.NON_NULL) String comment) { @Override public String toString(){return "RatingResponse[redacted]";} }
  public record RatingResponse(UUID roundId,int score,@JsonInclude(JsonInclude.Include.NON_NULL) String comment) { @Override public String toString(){return "RatingResponse[redacted]";} }
  @ExceptionHandler(RankingEntriesDeniedException.class)
  public ResponseEntity<Map<String,String>> notFound(){return error(HttpStatus.NOT_FOUND,"ranking.not_found");}
  @ExceptionHandler(DuplicateOwnRoundRatingException.class)
  public ResponseEntity<Map<String,String>> duplicate(){return error(HttpStatus.CONFLICT,"ranking.rating_exists");}
  @ExceptionHandler(ArchivedOwnRoundRatingException.class)
  public ResponseEntity<Map<String,String>> archived(){return error(HttpStatus.CONFLICT,"ranking.archived_read_only");}
  @ExceptionHandler({InvalidOwnRoundRatingException.class,HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class})
  public ResponseEntity<Map<String,String>> invalid(){return error(HttpStatus.BAD_REQUEST,"ranking.invalid_rating");}
  @ExceptionHandler({DataAccessException.class,TransactionException.class})
  public ResponseEntity<Map<String,String>> failed(){return error(HttpStatus.INTERNAL_SERVER_ERROR,"ranking.operation_failed");}
  private ResponseEntity<Map<String,String>> error(HttpStatus status,String code){return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("code",code));}
}
