package com.moviemux.ranking.domain.usecase.impl;

import com.moviemux.ranking.domain.exception.RankingAccessDeniedException;
import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.ranking.domain.port.ArchiveRanking;
import com.moviemux.ranking.domain.usecase.ArchiveRankingUseCase;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class ArchiveRankingUseCaseImpl implements ArchiveRankingUseCase {
  private final ArchiveRanking rankings;

  public ArchiveRankingUseCaseImpl(ArchiveRanking rankings) {
    this.rankings=rankings;
  }

  @Override
  public OffsetDateTime execute(RankingActor actor,UUID rankingId) {
    if(actor==null||!actor.accountEnabled()||rankingId==null)throw new RankingAccessDeniedException();
    return rankings.archive(rankingId,actor.userId());
  }
}
