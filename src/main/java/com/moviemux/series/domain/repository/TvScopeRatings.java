package com.moviemux.series.domain.repository;

import com.moviemux.series.domain.model.TvCollections.Reviews;
import java.math.BigDecimal;
import java.util.UUID;

public interface TvScopeRatings {
  // A null season denotes the whole series entry, not a season or episode aggregate.
  record Target(UUID collection, UUID entry, UUID season, UUID actor) {}
  record Detail(Integer seasonNumber, Integer ownScore, boolean revealed, boolean canReveal, Long reviewCount,
                Long totalScore, BigDecimal averageRating) {}
  Detail detail(Target target);
  Reviews reviews(Target target);
  void rate(Target target, int score);
  void reveal(Target target);
}
