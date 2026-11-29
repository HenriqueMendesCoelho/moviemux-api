package com.moviemux.rankingcontent.adapter.controller;

import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.rankingcontent.adapter.controller.dto.CollectionLibraryHttpDto;
import com.moviemux.rankingcontent.domain.exception.*;
import com.moviemux.rankingcontent.domain.model.CollectionLibraryView.*;
import com.moviemux.rankingcontent.domain.usecase.ReadCollectionLibraryUseCase;
import java.util.*;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.TransactionException;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController
@RequestMapping({"/movies/collections/{rankingId}/library","/rankings/{rankingId}/library"})
public class CollectionLibraryController {
  private final ReadCollectionLibraryUseCase library;
  public CollectionLibraryController(ReadCollectionLibraryUseCase library){this.library=library;}
  @GetMapping public ResponseEntity<CollectionLibraryHttpDto.Page> browse(@PathVariable UUID rankingId,
      @RequestParam(defaultValue="") String title,@RequestParam(defaultValue="") String genres,
      @RequestParam(defaultValue="TITLE_ASC") Order sort,@RequestParam(defaultValue="1") int page,
      @RequestParam(defaultValue="30") int size,@RequestParam(defaultValue="pt-BR") String language,
      @AuthenticationPrincipal(expression="userid") UUID actorId,@AuthenticationPrincipal UserDetails principal){
    var actor=actor(actorId,principal);
    if(!Set.of("pt-BR","en").contains(language)||genres.length()>400)throw new InvalidRankingEntriesPageException();
    List<Long> ids;
    try{ids=genres.isBlank()?List.of():Arrays.stream(genres.split(",",-1)).map(Long::valueOf).toList();}
    catch(NumberFormatException invalid){throw new InvalidRankingEntriesPageException();}
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(CollectionLibraryHttpDto.page(library.browse(actor,rankingId,new Query(title,ids,sort,page,size,language.equals("pt-BR")))));
  }
  @GetMapping("/{entryId}") public ResponseEntity<CollectionLibraryHttpDto.Detail> detail(@PathVariable UUID rankingId,@PathVariable UUID entryId,
      @AuthenticationPrincipal(expression="userid") UUID actorId,@AuthenticationPrincipal UserDetails principal){
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(CollectionLibraryHttpDto.detail(library.detail(actor(actorId,principal),rankingId,entryId)));
  }
  @GetMapping("/{entryId}/rounds") public ResponseEntity<CollectionLibraryHttpDto.RoundPage> rounds(@PathVariable UUID rankingId,@PathVariable UUID entryId,
      @RequestParam(required=false) Long before,@RequestParam(defaultValue="20") int limit,
      @AuthenticationPrincipal(expression="userid") UUID actorId,@AuthenticationPrincipal UserDetails principal){
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(CollectionLibraryHttpDto.rounds(library.rounds(actor(actorId,principal),rankingId,entryId,before,limit)));
  }
  private RankingActor actor(UUID id,UserDetails principal){
    if(id==null||principal==null)throw new RankingEntriesDeniedException();
    return new RankingActor(id,principal.isEnabled()&&principal.isAccountNonLocked()&&principal.isAccountNonExpired()&&principal.isCredentialsNonExpired());
  }
  @ExceptionHandler(RankingEntriesDeniedException.class) ResponseEntity<Map<String,String>> denied(){return error(HttpStatus.NOT_FOUND,"ranking.not_found");}
  @ExceptionHandler({InvalidRankingEntriesPageException.class,MethodArgumentTypeMismatchException.class}) ResponseEntity<Map<String,String>> invalid(){return error(HttpStatus.BAD_REQUEST,"ranking.invalid_page");}
  @ExceptionHandler({DataAccessException.class,TransactionException.class}) ResponseEntity<Map<String,String>> failed(){return error(HttpStatus.INTERNAL_SERVER_ERROR,"ranking.operation_failed");}
  private ResponseEntity<Map<String,String>> error(HttpStatus status,String code){return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("code",code));}
}
