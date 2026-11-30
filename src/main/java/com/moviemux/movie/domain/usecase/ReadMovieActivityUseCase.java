package com.moviemux.movie.domain.usecase;

import com.moviemux.movie.domain.repository.MovieActivityReader;
import com.moviemux.movie.domain.repository.MovieActivityRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class ReadMovieActivityUseCase implements MovieActivityReader {
  private final MovieActivityRepository repository;

  @Override
  public Activity read(UUID userId) {
    var facts = repository.read(userId);
    // Historical incomplete records remain stored, but null is not a numerical rating.
    var rated = facts.reviews().stream().filter(review -> review.note() != null).toList();
    int displayTime = rated.stream().filter(review -> review.runtime() != null)
        .mapToInt(review -> review.runtime()).sum();
    double average = rated.stream().mapToDouble(review -> review.note()).average().orElse(0);
    return new Activity(rated.size(), facts.ownedMovies().size(), displayTime, average);
  }
}
