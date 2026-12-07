package com.moviemux.rankingcontent.adapter.controller;
import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.rankingcontent.domain.exception.*;
import com.moviemux.rankingcontent.adapter.controller.dto.CollectionRoundReviewsHttpDto;
import com.moviemux.rankingcontent.domain.model.CollectionRoundReviews;
import com.moviemux.rankingcontent.domain.usecase.ReadCollectionRoundReviewsUseCase;
import java.util.UUID;
import java.util.Map;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.TransactionException;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
@RestController
@RequestMapping({"/movies/collections/{rankingId}/entries/{entryId}/rounds/{roundId}/reviews","/rankings/{rankingId}/entries/{entryId}/rounds/{roundId}/reviews"})
public class CollectionRoundReviewsController {
 private final ReadCollectionRoundReviewsUseCase reviews;
 public CollectionRoundReviewsController(ReadCollectionRoundReviewsUseCase reviews){this.reviews=reviews;}
 @GetMapping public ResponseEntity<CollectionRoundReviewsHttpDto.Page> get(@PathVariable UUID rankingId,@PathVariable UUID entryId,@PathVariable UUID roundId,
   @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="5") int size,@RequestParam(defaultValue="NAME_ASC") CollectionRoundReviews.Order sort,
   @AuthenticationPrincipal(expression="userid") UUID actorId,@AuthenticationPrincipal UserDetails principal){
   if(actorId==null||principal==null)throw new RankingEntriesDeniedException();
   var actor=new RankingActor(actorId,principal.isEnabled()&&principal.isAccountNonLocked()&&principal.isAccountNonExpired()&&principal.isCredentialsNonExpired());
   return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(CollectionRoundReviewsHttpDto.page(reviews.read(actor,rankingId,entryId,roundId,page,size,sort)));
 }
 @GetMapping("/participants") public ResponseEntity<CollectionRoundReviewsHttpDto.Participation> participation(@PathVariable UUID rankingId,@PathVariable UUID entryId,@PathVariable UUID roundId,
   @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size,
   @AuthenticationPrincipal(expression="userid") UUID actorId,@AuthenticationPrincipal UserDetails principal){
   if(actorId==null||principal==null)throw new RankingEntriesDeniedException();
   var actor=new RankingActor(actorId,principal.isEnabled()&&principal.isAccountNonLocked()&&principal.isAccountNonExpired()&&principal.isCredentialsNonExpired());
   return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(CollectionRoundReviewsHttpDto.participation(reviews.participation(actor,rankingId,entryId,roundId,page,size)));
 }
 @GetMapping("/me") public ResponseEntity<CollectionRoundReviewsHttpDto.Own> own(@PathVariable UUID rankingId,@PathVariable UUID entryId,@PathVariable UUID roundId,
   @AuthenticationPrincipal(expression="userid") UUID actorId,@AuthenticationPrincipal UserDetails principal){
   if(actorId==null||principal==null)throw new RankingEntriesDeniedException();
   var actor=new RankingActor(actorId,principal.isEnabled()&&principal.isAccountNonLocked()&&principal.isAccountNonExpired()&&principal.isCredentialsNonExpired());
   return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(CollectionRoundReviewsHttpDto.own(reviews.own(actor,rankingId,entryId,roundId)));
 }
 @ExceptionHandler(RankingEntriesDeniedException.class) ResponseEntity<Map<String,String>> denied(){return error(HttpStatus.NOT_FOUND,"ranking.not_found");}
 @ExceptionHandler({InvalidRankingEntriesPageException.class,MethodArgumentTypeMismatchException.class}) ResponseEntity<Map<String,String>> invalid(){return error(HttpStatus.BAD_REQUEST,"ranking.invalid_page");}
 @ExceptionHandler({DataAccessException.class,TransactionException.class}) ResponseEntity<Map<String,String>> failed(){return error(HttpStatus.INTERNAL_SERVER_ERROR,"ranking.operation_failed");}
 private ResponseEntity<Map<String,String>> error(HttpStatus status,String code){return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("code",code));}
}
