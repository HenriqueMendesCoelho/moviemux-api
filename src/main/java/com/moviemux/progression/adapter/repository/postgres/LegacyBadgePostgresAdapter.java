package com.moviemux.progression.adapter.repository.postgres;

import com.moviemux.progression.domain.exception.ProgressionDeniedException;
import com.moviemux.progression.domain.repository.LegacyBadge;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class LegacyBadgePostgresAdapter implements LegacyBadge {
  private final NamedParameterJdbcTemplate jdbc;
  public LegacyBadgePostgresAdapter(NamedParameterJdbcTemplate jdbc) { this.jdbc=jdbc; }

  @Override @Transactional(readOnly=true)
  public boolean own(UUID accountId) { return state(accountId); }

  @Override @Transactional
  public boolean adminGet(UUID actor,UUID subject) {
    requireAdmin(actor);
    requireTarget(subject);
    return state(subject);
  }

  @Override @Transactional
  public void adminSet(UUID actor,UUID subject,boolean granted) {
    requireAdmin(actor);
    requireTarget(subject);
    // Concurrent writes only serialize on this row, never on XP state.
    var params=Map.of("target",subject,"actor",actor,"granted",granted,"id",UUID.randomUUID());
    // Reserve a default false row for serialization. No false default is recorded as an award.
    jdbc.update("""
        insert into progression_legacy_badge(account_id,granted,updated_at,updated_by)
        values(:target,false,clock_timestamp(),:actor) on conflict do nothing
        """,params);
    boolean previous=Boolean.TRUE.equals(jdbc.queryForObject("""
        select granted from progression_legacy_badge where account_id=:target for update
        """,params,Boolean.class));
    if(previous==granted) return;
    jdbc.update("""
        update progression_legacy_badge set granted=:granted,updated_at=clock_timestamp(),updated_by=:actor
        where account_id=:target
        """,params);
    jdbc.update("""
        insert into progression_legacy_badge_audit(id,account_id,actor_id,granted,occurred_at)
        values(:id,:target,:actor,:granted,clock_timestamp())
        """,params);
  }
  private boolean state(UUID subject) {
    return Boolean.TRUE.equals(jdbc.queryForObject("""
        select coalesce((select granted from progression_legacy_badge where account_id=:target),false)
        """,Map.of("target",subject),Boolean.class));
  }
  private void requireTarget(UUID subject) {
    if(subject==null || jdbc.queryForList("select id from \"user\" where id=:target for key share",
        Map.of("target",subject),UUID.class).isEmpty()) throw new ProgressionDeniedException();
  }
  private void requireAdmin(UUID actor) {
    if(actor==null) throw new ProgressionDeniedException();
    var params=Map.of("actor",actor);
    if(jdbc.queryForList("""
        select user_id from user_statistics where user_id=:actor and consecutive_failed_login_attempts<10 for share
        """,params,UUID.class).isEmpty() || jdbc.queryForList("""
        select roles from user_roles where user_id=:actor and roles=1 for share
        """,params,Integer.class).isEmpty()) throw new ProgressionDeniedException();
  }
}
