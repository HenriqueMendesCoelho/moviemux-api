package com.moviemux.ranking.domain.usecase;

import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.ranking.domain.model.RankingName;
import java.util.UUID;

public interface ManageRankingNameUseCase {
  RankingName current(RankingActor actor, UUID rankingId);
  RankingName set(RankingActor actor, UUID rankingId, String name);
}
