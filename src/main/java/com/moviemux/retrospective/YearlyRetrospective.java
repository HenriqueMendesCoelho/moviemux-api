package com.moviemux.retrospective;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.ALWAYS)
public record YearlyRetrospective(int year, UUID collectionId, boolean partial, long ratingCount,
    long filmCount, long ratedRoundCount, long estimatedMinutes, BigDecimal averageRating,
    List<Month> months, List<Film> topFilms) {
  public record Month(int month, long count) {}
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record Film(UUID movieId, String portugueseTitle, String englishTitle, String posterPath,
      long ratingCount, BigDecimal averageRating) {}
}
