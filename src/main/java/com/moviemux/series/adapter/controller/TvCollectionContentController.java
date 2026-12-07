package com.moviemux.series.adapter.controller;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.moviemux.series.domain.exception.TvCatalogConflictException;
import com.moviemux.series.domain.model.TvCollections.*;
import com.moviemux.series.domain.repository.TvCatalogProvider;
import com.moviemux.series.domain.repository.TvCollectionContent;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import static com.moviemux.series.adapter.controller.TvCollectionHttp.*;

@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="tv.enabled", havingValue="true")
@RestController
@RequestMapping("/tv/collections/{collection}/entries")
public class TvCollectionContentController {
  private final TvCollectionContent content;
  private final TvCatalogProvider provider;
  public TvCollectionContentController(TvCollectionContent content,TvCatalogProvider provider){this.content=content;this.provider=provider;}
  @GetMapping
  public ResponseEntity<TvCollectionsController.PageResponse<EntryResponse>> list(@PathVariable String collection,HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID user,@AuthenticationPrincipal UserDetails principal){
    var p=paging(request);var result=content.entries(id(collection),actor(user,principal),p.after(),p.limit());
    return ok(new TvCollectionsController.PageResponse<>(result.items().stream().map(EntryResponse::from).toList(),result.nextCursor()));
  }
  @PostMapping("/tmdb")
  public ResponseEntity<EntryResponse> attach(@PathVariable String collection,HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID user,@AuthenticationPrincipal UserDetails principal){
    UUID rank=id(collection),actor=actor(user,principal);
    long tmdb=providerId(body(request,Set.of("tmdb_id")).get("tmdb_id"));
    // Authorization and existing canonical lookup are a short transaction; provider I/O is outside.
    var existing=content.attachExisting(rank,actor,tmdb);
    if(existing.isPresent())return ok(EntryResponse.from(existing.get()));
    var detail=provider.series(tmdb,"pt-BR");
    if(detail.series().tmdbId()!=tmdb)throw new TvCatalogConflictException();
    var result=content.attachFetched(rank,actor,detail,OffsetDateTime.now());
    return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(EntryResponse.from(result));
  }
  @GetMapping("/{entry}/seasons")
  public ResponseEntity<List<SeasonResponse>> seasons(@PathVariable String collection,@PathVariable String entry,HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID user,@AuthenticationPrincipal UserDetails principal){
    empty(request);return ok(content.seasons(id(collection),id(entry),actor(user,principal)).stream().map(SeasonResponse::from).toList());
  }
  @PostMapping("/{entry}/seasons/{season}/sync")
  public ResponseEntity<Void> sync(@PathVariable String collection,@PathVariable String entry,@PathVariable String season,HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID user,@AuthenticationPrincipal UserDetails principal){
    empty(request);UUID rank=id(collection),seriesEntry=id(entry),seasonId=id(season),actor=actor(user,principal);
    var source=content.syncSource(rank,seriesEntry,seasonId,actor);
    var fetched=provider.season(source.tmdbSeriesId(),source.seasonNumber(),"pt-BR");
    if(fetched.tmdbId()!=source.tmdbSeasonId())throw new TvCatalogConflictException();
    content.sync(rank,seriesEntry,seasonId,actor,source,fetched,OffsetDateTime.now());return empty(204);
  }
  @GetMapping("/{entry}/seasons/{season}/episodes")
  public ResponseEntity<List<EpisodeResponse>> episodes(@PathVariable String collection,@PathVariable String entry,@PathVariable String season,
      HttpServletRequest request,@AuthenticationPrincipal(expression="userid") UUID user,@AuthenticationPrincipal UserDetails principal){
    empty(request);return ok(content.episodes(id(collection),id(entry),id(season),actor(user,principal)).stream().map(EpisodeResponse::from).toList());
  }
  @GetMapping("/{entry}/episodes/{episode}")
  public ResponseEntity<EpisodeDetailResponse> episode(@PathVariable String collection,@PathVariable String entry,@PathVariable String episode,
      HttpServletRequest request,@AuthenticationPrincipal(expression="userid") UUID user,@AuthenticationPrincipal UserDetails principal){
    empty(request);return ok(EpisodeDetailResponse.from(content.episode(id(collection),id(entry),id(episode),actor(user,principal))));
  }
  @GetMapping("/{entry}/episodes/{episode}/reviews")
  public ResponseEntity<ReviewPhotos> reviews(@PathVariable String collection,@PathVariable String entry,@PathVariable String episode,
      HttpServletRequest request,@AuthenticationPrincipal(expression="userid") UUID user,@AuthenticationPrincipal UserDetails principal){
    empty(request);return ok(ReviewPhotos.from(content.reviews(id(collection),id(entry),id(episode),actor(user,principal))));
  }
  @PutMapping("/{entry}/episodes/{episode}/rating/me")
  public ResponseEntity<Rating> rate(@PathVariable String collection,@PathVariable String entry,@PathVariable String episode,
      HttpServletRequest request,@AuthenticationPrincipal(expression="userid") UUID user,@AuthenticationPrincipal UserDetails principal){
    var rating=ratingBody(request);
    UUID c=id(collection),e=id(entry),p=id(episode),a=actor(user,principal);
    return ok(rating.comment().supplied()?content.rate(c,e,p,a,rating.score(),rating.comment()):content.rate(c,e,p,a,rating.score()));
  }
  @PostMapping("/{entry}/episodes/{episode}/reveal")
  public ResponseEntity<Disclosure> reveal(@PathVariable String collection,@PathVariable String entry,@PathVariable String episode,
      HttpServletRequest request,@AuthenticationPrincipal(expression="userid") UUID user,@AuthenticationPrincipal UserDetails principal){
    empty(request);return ok(content.reveal(id(collection),id(entry),id(episode),actor(user,principal)));
  }
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record EntryResponse(UUID entryId,UUID seriesId,long tmdbId,String name,String originalName,String posterPath,String backdropPath,LocalDate firstAirDate){
    static EntryResponse from(Entry e){return new EntryResponse(e.entryId(),e.seriesId(),e.tmdbId(),e.name(),e.originalName(),e.posterPath(),e.backdropPath(),e.firstAirDate());}
  }
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record SeasonResponse(UUID seasonId,long tmdbId,int seasonNumber,Integer episodeCount,boolean synced){
    static SeasonResponse from(Season s){return new SeasonResponse(s.seasonId(),s.tmdbId(),s.seasonNumber(),s.episodeCount(),s.synced());}
  }
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record EpisodeResponse(UUID episodeId,int episodeNumber,LocalDate airDate,Integer runtime,boolean revealed,Integer ownScore){
    static EpisodeResponse from(Episode e){return new EpisodeResponse(e.episodeId(),e.episodeNumber(),e.airDate(),e.runtime(),e.revealed(),e.ownScore());}
  }
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record EpisodeDetailResponse(UUID episodeId,int episodeNumber,LocalDate airDate,Integer runtime,boolean revealed,Integer ownScore,
      boolean canReveal,Long reviewCount,Long totalScore,BigDecimal averageRating,String ownComment){
    @Override public String toString(){return "EpisodeDetailResponse[redacted]";}
    static EpisodeDetailResponse from(EpisodeDetail e){return new EpisodeDetailResponse(e.episodeId(),e.episodeNumber(),e.airDate(),e.runtime(),e.revealed(),
      e.ownScore(),e.canReveal(),e.reviewCount(),e.totalScore(),e.averageRating(),e.ownComment());}
  }
}
