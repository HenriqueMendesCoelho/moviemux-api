package com.moviemux.rankingcontent.adapter.controller;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.moviemux.rankingcontent.domain.exception.InvalidPublicRankingPageException;
import com.moviemux.rankingcontent.domain.port.PublicRankingDiscovery;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({"/public/movies/collections","/public/rankings"})
public class PublicRankingDiscoveryController {
  private static final Pattern UUID_PATTERN=Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
  private final PublicRankingDiscovery discovery;
  public PublicRankingDiscoveryController(PublicRankingDiscovery discovery){this.discovery=discovery;}

  @GetMapping
  public ResponseEntity<PageResponse> browse(HttpServletRequest request) {
    if(request.getContentLengthLong()>0 || (request.getQueryString()!=null&&request.getQueryString().length()>4096))
      throw new InvalidPublicRankingPageException();
    try { if(request.getInputStream().read()!=-1) throw new InvalidPublicRankingPageException(); }
    catch(IOException invalid) { throw new InvalidPublicRankingPageException(); }
    var parameters=request.getParameterMap();
    if(parameters.entrySet().stream().anyMatch(e->!Set.of("after","limit","q").contains(e.getKey())||e.getValue().length!=1))
      throw new InvalidPublicRankingPageException();
    String cursor=request.getParameter("after"),rawLimit=request.getParameter("limit"),query=request.getParameter("q");
    if(cursor!=null&&!UUID_PATTERN.matcher(cursor).matches()) throw new InvalidPublicRankingPageException();
    UUID after=cursor==null?null:UUID.fromString(cursor);
    if(rawLimit!=null&&!rawLimit.matches("[1-9][0-9]?")) throw new InvalidPublicRankingPageException();
    int limit=rawLimit==null?20:Integer.parseInt(rawLimit);
    if(limit>50) throw new InvalidPublicRankingPageException();
    if(query!=null) {
      if(query.codePointCount(0,query.length())>100||query.codePoints().anyMatch(Character::isISOControl))
        throw new InvalidPublicRankingPageException();
      query=query.strip(); if(query.isEmpty()) query=null;
    }
    var rows=discovery.browse(after,limit+1,query);
    var items=rows.stream().limit(limit).map(r->new Item(r.rankingId(),r.rankingName())).toList();
    UUID next=rows.size()>limit?items.getLast().rankingId():null;
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new PageResponse(items,next));
  }
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record Item(UUID rankingId,String rankingName) {}
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record PageResponse(List<Item> items,UUID nextCursor) {}
  @ExceptionHandler(InvalidPublicRankingPageException.class)
  public ResponseEntity<Map<String,String>> invalid() {
    return ResponseEntity.badRequest().cacheControl(CacheControl.noStore()).body(Map.of("code","ranking.invalid_page"));
  }
  @ExceptionHandler(DataAccessException.class)
  public ResponseEntity<Map<String,String>> unavailable() {
    return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).cacheControl(CacheControl.noStore()).body(Map.of("code","ranking.operation_failed"));
  }
}
