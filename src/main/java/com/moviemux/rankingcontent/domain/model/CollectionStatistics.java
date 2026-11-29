package com.moviemux.rankingcontent.domain.model;

import java.math.BigDecimal;
import java.util.List;

public record CollectionStatistics(
    long totalMovies,
    long totalRuntime,
    BigDecimal averageRuntime,
    BigDecimal averageRating,
    long ratingCount,
    List<GenreCount> moviesByGenre,
    List<MonthCount> moviesByMonth,
    Personal personal) {

  public record GenreCount(
      long genreId, String name, Long tmdbId, long count) {}

  public record MonthCount(String month, long count) {}

  public record Personal(
      long ratingCount,
      BigDecimal averageRating,
      BigDecimal averageRuntime,
      long moviesAdded,
      long totalRuntime,
      long ratedMovies) {}
}
