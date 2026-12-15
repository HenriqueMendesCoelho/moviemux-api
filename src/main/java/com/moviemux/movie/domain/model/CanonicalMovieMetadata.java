package com.moviemux.movie.domain.model;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class CanonicalMovieMetadata {
  private CanonicalMovieMetadata() {}
  public record Genre(long id,String name,Long tmdbId) {}
  public record View(UUID id,String portugueseTitle,String englishTitle,String originalTitle,String director,
      String urlImage,String portugueseUrlTrailer,String englishUrlTrailer,String description,LocalDate releaseDate,
      Long tmdbId,String imdbId,Integer runtime,List<Genre> genres, String descriptionEn) {
    public View(UUID id,String portugueseTitle,String englishTitle,String originalTitle,String director,
        String urlImage,String portugueseUrlTrailer,String englishUrlTrailer,String description,LocalDate releaseDate,
        Long tmdbId,String imdbId,Integer runtime,List<Genre> genres) {
      this(id,portugueseTitle,englishTitle,originalTitle,director,urlImage,portugueseUrlTrailer,
          englishUrlTrailer,description,releaseDate,tmdbId,imdbId,runtime,genres,null);
    }
  }
  public record Edit(String portugueseTitle,String englishTitle,String originalTitle,String director,
      String urlImage,String portugueseUrlTrailer,String englishUrlTrailer,String description,LocalDate releaseDate,
      Long tmdbId,String imdbId,Integer runtime,List<Long> genres) {}
}
