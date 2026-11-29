package com.moviemux.rankingcontent.adapter.controller;

import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.rankingcontent.domain.exception.RankingEntriesDeniedException;
import com.moviemux.rankingcontent.domain.model.CollectionStatistics;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.util.List;
import com.moviemux.rankingcontent.domain.usecase.ReadCollectionStatisticsUseCase;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping({"/movies/collections/{rankingId}/statistics", "/rankings/{rankingId}/statistics"})
public class CollectionStatisticsController {
  private final ReadCollectionStatisticsUseCase statistics;

  public CollectionStatisticsController(ReadCollectionStatisticsUseCase statistics) {
    this.statistics = statistics;
  }

  @GetMapping
  public ResponseEntity<StatisticsResponse> get(
      @PathVariable UUID rankingId,
      @AuthenticationPrincipal(expression = "userid") UUID actorId,
      @AuthenticationPrincipal UserDetails principal) {
    if (actorId == null || principal == null) throw new RankingEntriesDeniedException();
    var actor = new RankingActor(actorId, principal.isEnabled() && principal.isAccountNonLocked()
        && principal.isAccountNonExpired() && principal.isCredentialsNonExpired());
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(StatisticsResponse.from(statistics.execute(actor, rankingId)));
  }

  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record StatisticsResponse(long totalMovies,long totalRuntime,BigDecimal averageRuntime,BigDecimal averageRating,
      long ratingCount,List<GenreResponse> moviesByGenre,List<MonthResponse> moviesByMonth,PersonalResponse personal) {
    static StatisticsResponse from(CollectionStatistics s){
      var p=s.personal();
      return new StatisticsResponse(s.totalMovies(),s.totalRuntime(),s.averageRuntime(),s.averageRating(),s.ratingCount(),
          s.moviesByGenre().stream().map(g->new GenreResponse(g.genreId(),g.name(),g.tmdbId(),g.count())).toList(),
          s.moviesByMonth().stream().map(m->new MonthResponse(m.month(),m.count())).toList(),
          new PersonalResponse(p.ratingCount(),p.averageRating(),p.averageRuntime(),p.moviesAdded(),p.totalRuntime(),p.ratedMovies()));
    }
  }
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record GenreResponse(long genreId,String name,Long tmdbId,long count){}
  public record MonthResponse(String month,long count){}
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record PersonalResponse(long ratingCount,BigDecimal averageRating,BigDecimal averageRuntime,
      long moviesAdded,long totalRuntime,long ratedMovies){}

  @ExceptionHandler(RankingEntriesDeniedException.class)
  ResponseEntity<Map<String,String>> denied() {
    return ResponseEntity.status(HttpStatus.NOT_FOUND).cacheControl(CacheControl.noStore())
        .body(Map.of("code", "ranking.not_found"));
  }
}
