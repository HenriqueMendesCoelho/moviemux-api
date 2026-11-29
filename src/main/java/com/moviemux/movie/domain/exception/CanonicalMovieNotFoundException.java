package com.moviemux.movie.domain.exception;

public final class CanonicalMovieNotFoundException extends RuntimeException {
  public CanonicalMovieNotFoundException(){super("Canonical movie not found");}
}
