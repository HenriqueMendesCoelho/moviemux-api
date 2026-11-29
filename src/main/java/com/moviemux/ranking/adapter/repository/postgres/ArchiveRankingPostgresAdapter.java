package com.moviemux.ranking.adapter.repository.postgres;

import com.moviemux.ranking.domain.exception.RankingAccessDeniedException;
import com.moviemux.ranking.domain.port.ArchiveRanking;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional(propagation=Propagation.MANDATORY)
public class ArchiveRankingPostgresAdapter implements ArchiveRanking {
  private final NamedParameterJdbcTemplate jdbc;

  public ArchiveRankingPostgresAdapter(NamedParameterJdbcTemplate jdbc) {
    this.jdbc=jdbc;
  }

  @Override
  public OffsetDateTime archive(UUID rankingId,UUID actorId) {
    var scope=Map.of("rank",rankingId,"actor",actorId);
    // The same rank lock serializes collection mutations, ownership changes and archive retries.
    var owned=jdbc.query("""
        select archived_at from ranking where id=:rank and owner_user_id=:actor for update
        """,scope,(rs,n)->new Current(rs.getObject("archived_at",OffsetDateTime.class)));
    if(owned.isEmpty())throw new RankingAccessDeniedException();
    if(jdbc.queryForList("""
        select u.id from "user" u
        join ranking_membership m on m.ranking_id=:rank and m.user_id=u.id and m.active
        join user_statistics s on s.user_id=u.id and s.consecutive_failed_login_attempts<10
        where u.id=:actor for key share of u for share of s,m
        """,scope,UUID.class).isEmpty())throw new RankingAccessDeniedException();
    var prior=owned.getFirst().archivedAt();
    if(prior!=null)return prior;
    return jdbc.queryForObject("update ranking set archived_at=clock_timestamp() where id=:rank returning archived_at",
        scope,OffsetDateTime.class);
  }

  private record Current(OffsetDateTime archivedAt){}
}
