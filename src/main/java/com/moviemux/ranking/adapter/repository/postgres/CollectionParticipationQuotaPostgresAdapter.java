package com.moviemux.ranking.adapter.repository.postgres;

import com.moviemux.ranking.domain.repository.CollectionParticipationQuota;
import com.moviemux.ranking.domain.port.CurrentRankingCreationQuota;
import com.moviemux.ranking.domain.exception.RankingCreationLimitException;
import com.moviemux.ranking.domain.exception.RankingCreationUnavailableException;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional(propagation=Propagation.MANDATORY)
public class CollectionParticipationQuotaPostgresAdapter implements CollectionParticipationQuota {
  private final NamedParameterJdbcTemplate jdbc;
  private final CurrentRankingCreationQuota configuration;
  public CollectionParticipationQuotaPostgresAdapter(NamedParameterJdbcTemplate jdbc,CurrentRankingCreationQuota configuration){
    this.jdbc=jdbc;this.configuration=configuration;
  }
  @Override public void requireJoin(UUID actor){
    RankingParticipationQuota.lock(jdbc,actor);
    if(!RankingParticipationQuota.currentGlobalAdmin(jdbc,actor)) RankingParticipationQuota.checkAvailable(jdbc,actor);
  }
  @Override public void requireCreate(UUID actor){
    RankingParticipationQuota.lock(jdbc,actor);
    if(RankingParticipationQuota.currentGlobalAdmin(jdbc,actor))return;
    var quota=configuration.find().orElseThrow(RankingCreationUnavailableException::new);
    RankingParticipationQuota.checkAvailable(jdbc,actor);
    Long owned=jdbc.queryForObject("""
      select (select count(*) from ranking where owner_user_id=:actor)
          +(select count(*) from tv_collection where owner_user_id=:actor)
      """,Map.of("actor",actor),Long.class);
    if(owned==null||owned>=quota.maxOwned())throw new RankingCreationLimitException();
  }
}
