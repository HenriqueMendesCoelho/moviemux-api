package com.moviemux.rankingcontent.domain.usecase;

import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.rankingcontent.domain.model.OwnRoundRating;
import com.moviemux.rankingcontent.domain.model.OwnRatingRecovery;
import java.util.UUID;
import com.moviemux.rankingcontent.domain.model.RatingComment;

public interface WriteOwnRoundRatingUseCase {
  OwnRoundRating create(RankingActor actor, UUID rankingId, UUID roundId, Integer score);
  OwnRoundRating update(RankingActor actor, UUID rankingId, UUID roundId, Integer score);
  OwnRoundRating create(RankingActor actor,UUID rankingId,UUID roundId,Integer score,RatingComment comment);
  OwnRoundRating update(RankingActor actor,UUID rankingId,UUID roundId,Integer score,RatingComment comment);
  OwnRatingRecovery.Removal remove(RankingActor actor, UUID rankingId, UUID roundId);
  OwnRatingRecovery.Restoration restore(RankingActor actor, UUID rankingId, UUID roundId);
}
