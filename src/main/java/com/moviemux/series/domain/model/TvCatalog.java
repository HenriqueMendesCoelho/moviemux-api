package com.moviemux.series.domain.model;

import java.time.LocalDate;
import java.util.List;

/** Typed provider metadata only; never a collection, rating, viewing event or private account record. */
public final class TvCatalog {
  private TvCatalog() {}
  public record Series(long tmdbId,String name,String originalName,String posterPath,String backdropPath,LocalDate firstAirDate) {}
  public record Season(long tmdbId,int seasonNumber,Integer episodeCount) {}
  public record Episode(long tmdbId,int episodeNumber,LocalDate airDate,Integer runtime) {}
  public record SearchPage(int page,int totalPages,List<Series> items) {
    public SearchPage { items=List.copyOf(items); }
  }
  public record SeriesDetails(Series series,List<Season> seasons) {
    public SeriesDetails { seasons=List.copyOf(seasons); }
  }
  public record SeasonDetails(long tmdbId,int seasonNumber,List<Episode> episodes) {
    public SeasonDetails { episodes=List.copyOf(episodes); }
  }
}
