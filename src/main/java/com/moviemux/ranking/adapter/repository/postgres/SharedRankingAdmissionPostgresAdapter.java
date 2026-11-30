package com.moviemux.ranking.adapter.repository.postgres;

import com.moviemux.ranking.domain.exception.RankingAccessDeniedException;
import com.moviemux.ranking.domain.port.RankingAdmissionRequests;
import com.moviemux.ranking.domain.port.SharedRankingAdmission;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class SharedRankingAdmissionPostgresAdapter implements SharedRankingAdmission {
  private final RankingShareTokensPostgresAdapter shares;
  private final RankingAdmissionRequestsPostgresAdapter requests;
  private final JoinOpenRankingPostgresAdapter joins;
  public SharedRankingAdmissionPostgresAdapter(RankingShareTokensPostgresAdapter shares,
      RankingAdmissionRequestsPostgresAdapter requests,JoinOpenRankingPostgresAdapter joins) {
    this.shares=shares;this.requests=requests;this.joins=joins;
  }
  @Override public RankingAdmissionRequests.Discovery discover(String token,UUID actor) {
    return requests.discover(shares.resolveLocked(token),actor,true);
  }
  @Override public boolean request(String token,UUID actor) {
    return requests.request(shares.resolveLocked(token),actor,true);
  }
  @Override public void join(String token,UUID actor) {
    if(!joins.join(shares.resolveLocked(token),actor,true)) throw new RankingAccessDeniedException();
  }
}
