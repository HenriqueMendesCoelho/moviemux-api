package com.moviemux.ranking.domain.usecase.impl;

import com.moviemux.ranking.domain.model.*;
import com.moviemux.ranking.domain.port.*;
import com.moviemux.ranking.domain.exception.*;
import com.moviemux.ranking.domain.usecase.CreateRankingUseCase;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@Transactional(isolation=Isolation.READ_COMMITTED)
public class CreateRankingUseCaseImpl implements CreateRankingUseCase {
  private final CreateRanking rankings;
  private final CurrentRankingCreationQuota quotas;
  public CreateRankingUseCaseImpl(CreateRanking rankings, CurrentRankingCreationQuota quotas) {
    this.rankings=Objects.requireNonNull(rankings);
    this.quotas=Objects.requireNonNull(quotas);
  }
  @Override public RankingSummary create(RankingActor actor, String name, RankingVisibility visibility, RankingAdmission admission) {
    if(actor==null || !actor.accountEnabled()) throw new RankingAccessDeniedException();
    String normalized=normalize(name);
    if(visibility==null || admission==null) throw new InvalidRankingCreationException();
    var configured=quotas.find();
    if(!actor.globalAdmin() && (configured==null || configured.isEmpty() || configured.get().maxOwned()<1))
      throw new RankingCreationUnavailableException();
    var result=rankings.create(actor.userId(),normalized,visibility,admission,configured == null ? null : configured.orElse(null));
    if(result==null || result.rankingId()==null || !normalized.equals(result.name())
        || result.visibility()!=visibility || result.admission()!=admission
        || result.capabilities()==null || !result.capabilities().equals(EnumSet.allOf(RankingCapability.class)))
      throw new RankingAccessDeniedException();
    return result;
  }
  private String normalize(String name) {
    try { return RankingNames.normalize(name); }
    catch (IllegalArgumentException invalid) { throw new InvalidRankingCreationException(); }
  }
}
