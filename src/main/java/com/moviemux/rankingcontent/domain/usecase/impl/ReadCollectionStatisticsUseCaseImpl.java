package com.moviemux.rankingcontent.domain.usecase.impl;

import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.rankingcontent.domain.exception.RankingEntriesDeniedException;
import com.moviemux.rankingcontent.domain.model.CollectionStatistics;
import com.moviemux.rankingcontent.domain.port.ReadCollectionStatistics;
import com.moviemux.rankingcontent.domain.usecase.ReadCollectionStatisticsUseCase;
import java.time.Clock;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class ReadCollectionStatisticsUseCaseImpl implements ReadCollectionStatisticsUseCase {
  private final ReadCollectionStatistics statistics;
  private final Clock clock;

  public ReadCollectionStatisticsUseCaseImpl(ReadCollectionStatistics statistics, Clock clock) {
    this.statistics = statistics;
    this.clock = clock;
  }

  @Override
  public CollectionStatistics execute(RankingActor actor, UUID collection) {
    if (actor == null || !actor.accountEnabled() || actor.userId() == null || collection == null) {
      throw new RankingEntriesDeniedException();
    }
    return statistics.find(collection, actor.userId(), YearMonth.now(clock.withZone(ZoneOffset.UTC)))
        .orElseThrow(RankingEntriesDeniedException::new);
  }
}
