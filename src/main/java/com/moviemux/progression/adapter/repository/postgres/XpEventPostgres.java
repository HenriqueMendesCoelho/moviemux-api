package com.moviemux.progression.adapter.repository.postgres;

import com.moviemux.progression.domain.exception.ProgressionDeniedException;
import com.moviemux.progression.domain.repository.XpEventMultiplier;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class XpEventPostgres implements XpEventMultiplier {
  public static class InvalidEvent extends RuntimeException {}
  public static class EventConflict extends RuntimeException {}
  public record Event(UUID id, String title, OffsetDateTime startsAt, OffsetDateTime endsAt, OffsetDateTime canceledAt) {}

  private final NamedParameterJdbcTemplate jdbc;

  public XpEventPostgres(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public int multiplierAt(OffsetDateTime at) {
    return activeAt(at).isEmpty() ? 1 : 2;
  }

  private List<Event> activeAt(OffsetDateTime at) {
    return jdbc.query("""
        select id,title,starts_at,ends_at,canceled_at from progression_xp_event
        where canceled_at is null and tstzrange(starts_at,ends_at,'[)') @> cast(:at as timestamptz)
        """, Map.of("at", at), (rs, index) -> event(rs));
  }

  @Transactional(readOnly = true)
  public Event active(UUID actor) {
    if (actor == null || !Boolean.TRUE.equals(jdbc.queryForObject("""
        select exists(select 1 from user_statistics where user_id=:actor and consecutive_failed_login_attempts<10)
        """, Map.of("actor", actor), Boolean.class))) throw new ProgressionDeniedException();
    return activeAt(now()).stream().findFirst().orElse(null);
  }

  @Transactional
  public List<Event> list(UUID actor) {
    requireAdmin(actor);
    return jdbc.query("""
        select id,title,starts_at,ends_at,canceled_at from progression_xp_event
        order by starts_at desc,id limit 50
        """, Map.of(), (rs, index) -> event(rs));
  }

  @Transactional
  public Event create(UUID actor, String title, OffsetDateTime starts, OffsetDateTime ends) {
    requireAdmin(actor);
    if (title == null) throw new InvalidEvent();
    title = title.strip();
    if (title.isEmpty() || title.codePointCount(0,title.length()) > 80
        || title.codePoints().anyMatch(Character::isISOControl) || starts == null || ends == null) throw new InvalidEvent();
    // Serialize schedule mutations even when the first event is yet to be inserted.
    jdbc.query("select pg_advisory_xact_lock(6446515202)", Map.of(), rs -> { });
    var now = now();
    if (starts.isBefore(now) || starts.isAfter(now.plusDays(180)) || !ends.isAfter(starts)
        || ends.isAfter(starts.plusHours(720))) throw new InvalidEvent();
    if (jdbc.queryForObject("""
        select count(*) from progression_xp_event where canceled_at is null and ends_at>:now
        """, Map.of("now",now), Long.class) >= 20
        || Boolean.TRUE.equals(jdbc.queryForObject("""
        select exists(select 1 from progression_xp_event where canceled_at is null
          and tstzrange(starts_at,ends_at,'[)') && tstzrange(:starts,:ends,'[)'))
        """, Map.of("starts", starts, "ends", ends), Boolean.class))) throw new EventConflict();
    return jdbc.query("""
        insert into progression_xp_event(id,title,starts_at,ends_at,created_at,created_by)
        values (:id,:title,:starts,:ends,:now,:actor) returning id,title,starts_at,ends_at,canceled_at
        """, Map.of("id",UUID.randomUUID(),"title",title,"starts",starts,"ends",ends,"now",now,"actor",actor),
        (rs,index) -> event(rs)).getFirst();
  }

  @Transactional
  public void cancel(UUID actor, UUID id) {
    requireAdmin(actor);
    jdbc.query("select pg_advisory_xact_lock(6446515202)", Map.of(), rs -> { });
    var now = now();
    var params = Map.of("id", id, "actor", actor, "now",now);
    if (jdbc.update("""
        update progression_xp_event set canceled_at=:now,canceled_by=:actor
        where id=:id and canceled_at is null and ends_at>:now
        """, params)==0 && !Boolean.TRUE.equals(jdbc.queryForObject("""
        select exists(select 1 from progression_xp_event where id=:id and canceled_at is not null)
        """, params, Boolean.class))) throw new ProgressionDeniedException();
  }

  private OffsetDateTime now() {
    return jdbc.queryForObject("select clock_timestamp()", Map.of(), OffsetDateTime.class);
  }

  private void requireAdmin(UUID actor) {
    if (actor == null) throw new ProgressionDeniedException();
    var params = Map.of("actor", actor);
    if (jdbc.queryForList("""
        select user_id from user_statistics where user_id=:actor and consecutive_failed_login_attempts<10 for share
        """,params,UUID.class).isEmpty() || jdbc.queryForList("""
        select roles from user_roles where user_id=:actor and roles=1 for share
        """,params,Integer.class).isEmpty()) throw new ProgressionDeniedException();
  }

  private static Event event(ResultSet rs) throws SQLException {
    var canceled = rs.getObject("canceled_at", OffsetDateTime.class);
    return new Event(rs.getObject("id",UUID.class),rs.getString("title"),
        rs.getObject("starts_at",OffsetDateTime.class).withOffsetSameInstant(ZoneOffset.UTC),
        rs.getObject("ends_at",OffsetDateTime.class).withOffsetSameInstant(ZoneOffset.UTC),
        canceled == null ? null : canceled.withOffsetSameInstant(ZoneOffset.UTC));
  }
}
