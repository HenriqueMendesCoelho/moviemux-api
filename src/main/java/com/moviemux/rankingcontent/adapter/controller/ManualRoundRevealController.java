package com.moviemux.rankingcontent.adapter.controller;
import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.rankingcontent.domain.exception.*;
import com.moviemux.rankingcontent.domain.model.RoundRevealView;
import com.moviemux.rankingcontent.domain.usecase.ManuallyRevealRoundUseCase;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
@RestController
@RequestMapping({"/movies/collections/{rankingId}/entries/{entryId}/rounds/{roundId}/reveal","/rankings/{rankingId}/entries/{entryId}/rounds/{roundId}/reveal"})
public class ManualRoundRevealController {
  private final ManuallyRevealRoundUseCase rounds;
  public ManualRoundRevealController(ManuallyRevealRoundUseCase rounds){this.rounds=rounds;}
  @PostMapping public ResponseEntity<RoundRevealView> post(@PathVariable UUID rankingId,@PathVariable UUID entryId,@PathVariable UUID roundId,
      @AuthenticationPrincipal(expression="userid") UUID actorId,@AuthenticationPrincipal UserDetails principal,HttpServletRequest request){
    if(actorId==null||principal==null)throw new RankingEntriesDeniedException();
    if(request.getQueryString()!=null||request.getContentLengthLong()>0)throw new InvalidReveal();
    try{if(request.getInputStream().read()!=-1)throw new InvalidReveal();}
    catch(IOException invalid){throw new InvalidReveal();}
    var actor=new RankingActor(actorId,principal.isEnabled()&&principal.isAccountNonLocked()&&principal.isAccountNonExpired()&&principal.isCredentialsNonExpired());
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(rounds.reveal(actor,rankingId,entryId,roundId));
  }
  private static class InvalidReveal extends RuntimeException{}
  @ExceptionHandler(InvalidReveal.class) ResponseEntity<Map<String,String>> invalid(){return error(HttpStatus.BAD_REQUEST,"ranking.invalid_round_reveal");}
  @ExceptionHandler({RankingEntriesDeniedException.class,MethodArgumentTypeMismatchException.class}) ResponseEntity<Map<String,String>> denied(){return error(HttpStatus.NOT_FOUND,"ranking.not_found");}
  @ExceptionHandler(ArchivedCatalogEntryException.class) ResponseEntity<Map<String,String>> archived(){return error(HttpStatus.CONFLICT,"ranking.archived_read_only");}
  @ExceptionHandler(RoundRevealUnavailableException.class) ResponseEntity<Map<String,String>> unavailable(){return error(HttpStatus.CONFLICT,"ranking.round_reveal_unavailable");}
  @ExceptionHandler({DataAccessException.class,TransactionException.class}) ResponseEntity<Map<String,String>> failed(){return error(HttpStatus.INTERNAL_SERVER_ERROR,"ranking.operation_failed");}
  private ResponseEntity<Map<String,String>> error(HttpStatus status,String code){return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("code",code));}
}
