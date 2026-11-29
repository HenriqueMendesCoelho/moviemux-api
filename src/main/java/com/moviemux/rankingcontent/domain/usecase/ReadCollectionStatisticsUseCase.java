package com.moviemux.rankingcontent.domain.usecase;

import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.rankingcontent.domain.model.CollectionStatistics;
import java.util.UUID;

public interface ReadCollectionStatisticsUseCase {
  CollectionStatistics execute(RankingActor actor, UUID collection);
}
