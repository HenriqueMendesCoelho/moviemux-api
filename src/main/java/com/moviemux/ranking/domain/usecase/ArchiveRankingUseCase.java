package com.moviemux.ranking.domain.usecase;

import com.moviemux.ranking.domain.model.RankingActor;
import java.time.OffsetDateTime;
import java.util.UUID;

public interface ArchiveRankingUseCase {
  OffsetDateTime execute(RankingActor actor,UUID rankingId);
}
