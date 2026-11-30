package com.moviemux.ranking.adapter.repository.postgres;

import com.moviemux.ranking.domain.exception.RankingMembershipLimitException;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/** All ordinary membership creation paths use the same transaction-scoped account lock. */
final class RankingParticipationQuota {
  static final int MAX_ACTIVE_MEMBERSHIPS = 300;

  private RankingParticipationQuota() {}

  static void lock(NamedParameterJdbcTemplate jdbc, UUID actor) {
    jdbc.query("select pg_advisory_xact_lock(hashtextextended('moviemux.ranking.create:' || cast(:actor as text), 0))",
        Map.of("actor", actor), rows -> { rows.next(); return null; });
  }

  static boolean currentGlobalAdmin(NamedParameterJdbcTemplate jdbc, UUID actor) {
    // Role.ADM's persisted code is 1. Lock existing role rows until the operation commits;
    // local ownership or collection capabilities never confer this exemption.
    return !jdbc.queryForList(
        "select roles from user_roles where user_id=:actor and roles=1 for share",
        Map.of("actor", actor), Integer.class).isEmpty();
  }

  static void checkAvailable(NamedParameterJdbcTemplate jdbc, UUID actor) {
    Long active = jdbc.queryForObject(
        "select (select count(*) from ranking_membership where user_id=:actor and active)+(select count(*) from tv_collection_membership where user_id=:actor and active)",
        Map.of("actor", actor), Long.class);
    if (active == null || active >= MAX_ACTIVE_MEMBERSHIPS) throw new RankingMembershipLimitException();
  }
}
