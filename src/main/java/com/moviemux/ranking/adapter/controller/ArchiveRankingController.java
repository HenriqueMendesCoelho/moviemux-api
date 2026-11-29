package com.moviemux.ranking.adapter.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.DeserializationFeature;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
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
  private static final int MAX_BODY_BYTES=1024;
  private static final ObjectReader BODY=new ObjectMapper().readerFor(JsonNode.class)
      .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY,DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
  private final ArchiveRankingUseCase rankings;

  public ArchiveRankingController(ArchiveRankingUseCase rankings){this.rankings=rankings;}

  @PostMapping
  public ResponseEntity<?> archive(@PathVariable UUID rankingId,HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID actorId,@AuthenticationPrincipal UserDetails principal) {
    if(actorId==null||principal==null)throw new RankingAccessDeniedException();
    if(!confirmed(request))return invalid();
    var actor=new RankingActor(actorId,principal.isEnabled()&&principal.isAccountNonLocked()&&
        principal.isAccountNonExpired()&&principal.isCredentialsNonExpired());
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new ArchiveResponse(rankings.execute(actor,rankingId)));
  }

  private boolean confirmed(HttpServletRequest request){
    if(request.getQueryString()!=null||request.getContentLengthLong()>MAX_BODY_BYTES)return false;
    try{
      byte[] bytes=request.getInputStream().readNBytes(MAX_BODY_BYTES+1);
      if(bytes.length==0||bytes.length>MAX_BODY_BYTES)return false;
      JsonNode body=BODY.readValue(bytes);
      return body!=null&&body.isObject()&&body.size()==1&&body.path("confirm").isBoolean()
          &&body.get("confirm").booleanValue();
    }catch(IOException invalid){return false;}
  }

  private ResponseEntity<Map<String,String>> invalid(){
    return ResponseEntity.badRequest().cacheControl(CacheControl.noStore())
        .body(Map.of("code","ranking.archive_confirmation_required"));
  }

  public record ArchiveResponse(OffsetDateTime archivedAt){}

  @ExceptionHandler(RankingAccessDeniedException.class)
  ResponseEntity<Map<String,String>> denied(){
    return ResponseEntity.status(HttpStatus.NOT_FOUND).cacheControl(CacheControl.noStore())
        .body(Map.of("code","ranking.not_found"));
  }
}
