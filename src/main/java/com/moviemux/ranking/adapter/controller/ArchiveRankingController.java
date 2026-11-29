package com.moviemux.ranking.adapter.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.moviemux.ranking.domain.exception.RankingAccessDeniedException;
import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.ranking.domain.usecase.ArchiveRankingUseCase;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({"/movies/collections/{rankingId}/settings/archive","/rankings/{rankingId}/settings/archive"})
public class ArchiveRankingController {
  private final ArchiveRankingUseCase rankings;

  public ArchiveRankingController(ArchiveRankingUseCase rankings){this.rankings=rankings;}

  @PostMapping
  public ResponseEntity<?> archive(@PathVariable UUID rankingId,@RequestBody JsonNode request,
      @AuthenticationPrincipal(expression="userid") UUID actorId,@AuthenticationPrincipal UserDetails principal) {
    if(actorId==null||principal==null)throw new RankingAccessDeniedException();
    if(request==null||!request.isObject()||request.size()!=1||!request.path("confirm").isBoolean()||
        !request.get("confirm").booleanValue())
      return ResponseEntity.badRequest().cacheControl(CacheControl.noStore()).body(Map.of("code","ranking.archive_confirmation_required"));
    var actor=new RankingActor(actorId,principal.isEnabled()&&principal.isAccountNonLocked()&&
        principal.isAccountNonExpired()&&principal.isCredentialsNonExpired());
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new ArchiveResponse(rankings.execute(actor,rankingId)));
  }

  public record ArchiveResponse(OffsetDateTime archivedAt){}

  @ExceptionHandler(RankingAccessDeniedException.class)
  ResponseEntity<Map<String,String>> denied(){
    return ResponseEntity.status(HttpStatus.NOT_FOUND).cacheControl(CacheControl.noStore())
        .body(Map.of("code","ranking.not_found"));
  }
}
