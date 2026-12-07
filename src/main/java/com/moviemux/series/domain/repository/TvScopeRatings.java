package com.moviemux.series.domain.repository;

import com.moviemux.series.domain.model.TvCollections.Reviews;
import com.moviemux.rankingcontent.domain.model.RatingComment;
import java.math.BigDecimal;
import java.util.UUID;

public interface TvScopeRatings {
  // A null season denotes the whole series entry, not a season or episode aggregate.
  record Target(UUID collection, UUID entry, UUID season, UUID actor) {}
  record Detail(Integer seasonNumber, Integer ownScore, boolean revealed, boolean canReveal, Long reviewCount,
                Long totalScore, BigDecimal averageRating, String ownComment) {
    public Detail(Integer seasonNumber,Integer ownScore,boolean revealed,boolean canReveal,
        Long reviewCount,Long totalScore,BigDecimal averageRating) {
      this(seasonNumber,ownScore,revealed,canReveal,reviewCount,totalScore,averageRating,null);
    }
    @Override public String toString(){return "Detail[redacted]";}
  }
  Detail detail(Target target);
  Reviews reviews(Target target);
  default void rate(Target target,int score){rate(target,score,RatingComment.omitted());}
  void rate(Target target,int score,RatingComment comment);
  void reveal(Target target);
}
