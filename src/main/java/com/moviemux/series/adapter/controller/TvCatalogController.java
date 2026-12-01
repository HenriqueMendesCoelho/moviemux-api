package com.moviemux.series.adapter.controller;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.moviemux.series.domain.exception.TvCatalogNotFoundException;
import com.moviemux.series.domain.exception.TvCatalogUnavailableException;
import com.moviemux.series.domain.model.TvCatalog;
import com.moviemux.series.domain.repository.TvCatalogProvider;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="tv.enabled", havingValue="true")
@RestController
@RequestMapping("/tv/catalog")
public class TvCatalogController {
  private final TvCatalogProvider provider;
  public TvCatalogController(TvCatalogProvider provider){this.provider=provider;}

  @GetMapping("/search")
  public ResponseEntity<SearchResponse> search(HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID actor,@AuthenticationPrincipal UserDetails principal){
    requireActor(actor,principal);
    validate(request,Set.of("query","page","language"));
    String query=request.getParameter("query");
    if(query==null || query.codePoints().anyMatch(Character::isISOControl))throw invalid();
    query=query.strip();
    if(query.isEmpty()||query.codePointCount(0,query.length())>100)throw invalid();
    String rawPage=request.getParameter("page");
    int page=rawPage==null?1:number(rawPage,1,500);
    var result=provider.search(query,page,language(request));
    return ok(new SearchResponse(result.page(),result.totalPages(),result.items().stream().map(SeriesResponse::from).toList()));
  }

  @GetMapping("/{tmdbId}")
  public ResponseEntity<SeriesDetailsResponse> series(@PathVariable String tmdbId,HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID actor,@AuthenticationPrincipal UserDetails principal){
    requireActor(actor,principal);validate(request,Set.of("language"));
    var result=provider.series(id(tmdbId),language(request));
    var item=result.series();
    return ok(new SeriesDetailsResponse(item.tmdbId(),item.name(),item.originalName(),item.posterPath(),item.backdropPath(),item.firstAirDate(),
        result.seasons().stream().map(SeasonResponse::from).toList()));
  }

  @GetMapping("/{tmdbId}/seasons/{seasonNumber}")
  public ResponseEntity<SeasonDetailsResponse> season(@PathVariable String tmdbId,@PathVariable String seasonNumber,HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID actor,@AuthenticationPrincipal UserDetails principal){
    requireActor(actor,principal);validate(request,Set.of("language"));
    var result=provider.season(id(tmdbId),number(seasonNumber,0,Integer.MAX_VALUE),language(request));
    return ok(new SeasonDetailsResponse(result.tmdbId(),result.seasonNumber(),result.episodes().stream().map(EpisodeResponse::from).toList()));
  }

  private static void requireActor(UUID actor,UserDetails principal){
    if(actor==null||principal==null||!principal.isEnabled()||!principal.isAccountNonLocked()
        ||!principal.isAccountNonExpired()||!principal.isCredentialsNonExpired())throw new TvCatalogNotFoundException();
  }
  private static void validate(HttpServletRequest request,Set<String> allowed){
    if(request.getContentLengthLong()>0||(request.getQueryString()!=null&&request.getQueryString().length()>4096))throw invalid();
    try{if(request.getInputStream().read()!=-1)throw invalid();}catch(IOException unreadable){throw invalid();}
    if(request.getParameterMap().entrySet().stream().anyMatch(e->!allowed.contains(e.getKey())||e.getValue().length!=1))throw invalid();
  }
  private static String language(HttpServletRequest request){
    String lang=request.getParameter("language");
    if(lang==null)return "pt-BR";
    if(!lang.equals("pt-BR")&&!lang.equals("en-US"))throw invalid();
    return lang;
  }
  private static int number(String s,int min,int max){
    if(s==null||!s.matches("0|[1-9][0-9]{0,9}"))throw invalid();
    try{int parsed=Integer.parseInt(s);if(parsed<min||parsed>max)throw invalid();return parsed;}
    catch(NumberFormatException ex){throw invalid();}
  }
  private static long id(String s){
    if(s==null||!s.matches("[1-9][0-9]{0,18}"))throw invalid();
    try{return Long.parseLong(s);}catch(NumberFormatException ex){throw invalid();}
  }
  private static <T> ResponseEntity<T> ok(T value){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value);}
  private static InvalidQuery invalid(){return new InvalidQuery();}
  private static final class InvalidQuery extends RuntimeException {}
  @ExceptionHandler(InvalidQuery.class)
  public ResponseEntity<Map<String,String>> invalidQuery(){return error(HttpStatus.BAD_REQUEST,"tv.invalid_catalog_request");}
  @ExceptionHandler(TvCatalogNotFoundException.class)
  public ResponseEntity<Map<String,String>> notFound(){return error(HttpStatus.NOT_FOUND,"catalog.not_found");}
  @ExceptionHandler(TvCatalogUnavailableException.class)
  public ResponseEntity<Map<String,String>> unavailable(){return error(HttpStatus.BAD_GATEWAY,"tv.catalog_unavailable");}
  private static ResponseEntity<Map<String,String>> error(HttpStatus status,String code){return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("code",code));}

  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record SeriesResponse(long tmdbId,String name,String originalName,String posterPath,String backdropPath,LocalDate firstAirDate) {
    static SeriesResponse from(TvCatalog.Series s){return new SeriesResponse(s.tmdbId(),s.name(),s.originalName(),s.posterPath(),s.backdropPath(),s.firstAirDate());}
  }
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record SeasonResponse(long tmdbId,int seasonNumber,Integer episodeCount){
    static SeasonResponse from(TvCatalog.Season s){return new SeasonResponse(s.tmdbId(),s.seasonNumber(),s.episodeCount());}
  }
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record EpisodeResponse(long tmdbId,int episodeNumber,LocalDate airDate,Integer runtime){
    static EpisodeResponse from(TvCatalog.Episode e){return new EpisodeResponse(e.tmdbId(),e.episodeNumber(),e.airDate(),e.runtime());}
  }
  public record SearchResponse(int page,int totalPages,List<SeriesResponse> items) {}
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record SeriesDetailsResponse(long tmdbId,String name,String originalName,String posterPath,String backdropPath,LocalDate firstAirDate,List<SeasonResponse> seasons) {}
  public record SeasonDetailsResponse(long tmdbId,int seasonNumber,List<EpisodeResponse> episodes) {}
}
