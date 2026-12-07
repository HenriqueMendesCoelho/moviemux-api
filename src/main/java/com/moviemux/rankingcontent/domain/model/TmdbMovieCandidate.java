package com.moviemux.rankingcontent.domain.model;

import java.time.LocalDate;

/** Verified-film candidate; missing optional provider metadata remains null. */
public record TmdbMovieCandidate(long tmdbId, String imdbId, String portugueseTitle, String englishTitle,
    String originalTitle, String director, String urlImage, String portugueseUrlTrailer,
    String englishUrlTrailer, String description, LocalDate releaseDate, Integer runtime,
    String descriptionPtBr, String descriptionEn) {
  public TmdbMovieCandidate(long tmdbId, String imdbId, String portugueseTitle, String englishTitle,
      String originalTitle, String director, String urlImage, String portugueseUrlTrailer,
      String englishUrlTrailer, String description, LocalDate releaseDate, Integer runtime) {
    this(tmdbId, imdbId, portugueseTitle, englishTitle, originalTitle, director, urlImage,
        portugueseUrlTrailer, englishUrlTrailer, description, releaseDate, runtime, description, null);
  }
  public String portugueseDescription() {
    return descriptionPtBr == null ? description : descriptionPtBr;
  }
}
