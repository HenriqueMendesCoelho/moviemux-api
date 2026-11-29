package com.moviemux.ranking.domain.usecase.impl;

import com.moviemux.ranking.domain.exception.InvalidRankingNameException;
import com.moviemux.ranking.domain.exception.RankingAccessDeniedException;
import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.ranking.domain.model.RankingName;
import com.moviemux.ranking.domain.model.RankingNames;
import com.moviemux.ranking.domain.port.RankingNameSettings;
import com.moviemux.ranking.domain.usecase.ManageRankingNameUseCase;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class ManageRankingNameUseCaseImpl implements ManageRankingNameUseCase {
  private final RankingNameSettings settings;
  public ManageRankingNameUseCaseImpl(RankingNameSettings settings) { this.settings = Objects.requireNonNull(settings); }

  @Override
  @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
  public RankingName current(RankingActor actor, UUID rankingId) {
    var result = settings.current(rankingId, actorId(actor,rankingId));
    if (result == null) throw new RankingAccessDeniedException();
    return result;
  }

  @Override public RankingName set(RankingActor actor, UUID rankingId, String name) {
    UUID account = actorId(actor,rankingId);
    String normalized;
    try { normalized = RankingNames.normalize(name); }
    catch (IllegalArgumentException invalid) { throw new InvalidRankingNameException(); }
    var result = settings.set(rankingId,account,normalized);
    if (result == null || !normalized.equals(result.name())) throw new RankingAccessDeniedException();
    return result;
  }
  private UUID actorId(RankingActor actor, UUID rankingId) {
    if (actor == null || !actor.accountEnabled() || rankingId == null) throw new RankingAccessDeniedException();
    return actor.userId();
  }
}
