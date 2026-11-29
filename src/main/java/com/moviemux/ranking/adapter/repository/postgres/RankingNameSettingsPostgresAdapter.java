package com.moviemux.ranking.adapter.repository.postgres;

import com.moviemux.ranking.domain.exception.RankingAccessDeniedException;
import com.moviemux.ranking.domain.model.RankingName;
import com.moviemux.ranking.domain.port.RankingNameSettings;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class RankingNameSettingsPostgresAdapter implements RankingNameSettings {
  private final NamedParameterJdbcTemplate jdbc;
  public RankingNameSettingsPostgresAdapter(NamedParameterJdbcTemplate jdbc) { this.jdbc = jdbc; }

  @Override public RankingName current(UUID rankingId, UUID actorId) {
    return jdbc.query("""
        select r.name from ranking r
        join ranking_membership m on m.ranking_id=r.id and m.user_id=:actor and m.active
        join user_statistics s on s.user_id=m.user_id and s.consecutive_failed_login_attempts<10
        where r.id=:rank and r.owner_user_id=:actor and r.archived_at is null
        """, Map.of("rank",rankingId,"actor",actorId), (rs,n)->new RankingName(rs.getString("name")))
        .stream().findFirst().orElseThrow(RankingAccessDeniedException::new);
  }

  @Override public RankingName set(UUID rankingId, UUID actorId, String name) {
    var scope=Map.of("rank",rankingId,"actor",actorId);
    var current=jdbc.query("""
        select name from ranking where id=:rank and owner_user_id=:actor and archived_at is null for update
        """,scope,(rs,n)->new RankingName(rs.getString("name"))).stream().findFirst()
        .orElseThrow(RankingAccessDeniedException::new);
    if (jdbc.queryForList("""
        select u.id from "user" u join user_statistics s on s.user_id=u.id
        join ranking_membership m on m.ranking_id=:rank and m.user_id=u.id and m.active
        where u.id=:actor and s.consecutive_failed_login_attempts<10
        for key share of u for share of s
        """,scope,UUID.class).isEmpty()) throw new RankingAccessDeniedException();
    if (!Objects.equals(current.name(),name) && jdbc.update("update ranking set name=:name where id=:rank",
        Map.of("rank",rankingId,"name",name))!=1) throw new DataIntegrityViolationException("Collection name unavailable");
    return new RankingName(name);
  }
}
