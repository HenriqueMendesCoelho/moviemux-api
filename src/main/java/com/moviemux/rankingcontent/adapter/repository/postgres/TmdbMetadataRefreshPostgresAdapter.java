package com.moviemux.rankingcontent.adapter.repository.postgres;

import com.moviemux.rankingcontent.domain.model.TmdbMovieCandidate;
import java.time.OffsetDateTime;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Short transactions for durable, serial background catalog maintenance. */
@Repository
public class TmdbMetadataRefreshPostgresAdapter {
  private final NamedParameterJdbcTemplate jdbc;
  public static final int MAX_DAILY_ATTEMPTS = 24;
  public static final int MIN_ATTEMPT_INTERVAL_SECONDS = 120;
  private static final int LEASE_MINUTES = 5;

  public TmdbMetadataRefreshPostgresAdapter(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public record Claim(UUID movieId, long tmdbId, UUID token, int previousFailures) {}
  private record Budget(LocalDate day,int attempts,OffsetDateTime nextAttempt,OffsetDateTime leaseUntil,
                        OffsetDateTime now,LocalDate today) {}
  private record Due(UUID movieId,long tmdbId,int failures) {}

  @Transactional
  public Optional<Claim> claim(int configuredDailyLimit) {
    String phase=jdbc.queryForObject("select current_legacy_board_phase()",new MapSqlParameterSource(),String.class);
    if (!"ACTIVE".equals(phase) && !"LEGACY".equals(phase)) return Optional.empty();
    int limit = Math.max(1,Math.min(MAX_DAILY_ATTEMPTS,configuredDailyLimit));
    var budget = jdbc.query("""
        select budget_day, attempts, next_attempt_at, lease_until,
          clock_timestamp() now_at,(clock_timestamp() at time zone 'UTC')::date today
        from movie_metadata_refresh_budget where id=1 for update
        """,new MapSqlParameterSource(),(rs,n)-> new Budget(
            rs.getObject("budget_day",LocalDate.class),rs.getInt("attempts"),
            rs.getObject("next_attempt_at",OffsetDateTime.class),rs.getObject("lease_until",OffsetDateTime.class),
            rs.getObject("now_at",OffsetDateTime.class),rs.getObject("today",LocalDate.class))).getFirst();
    // Do not resume early after wall clock rollback. DB time is shared across replicas.
    if (budget.day().isAfter(budget.today()) || budget.nextAttempt().isAfter(budget.now())
        || (budget.leaseUntil()!=null&&budget.leaseUntil().isAfter(budget.now()))) return Optional.empty();
    int attempts = budget.day().equals(budget.today()) ? budget.attempts() : 0;
    if (attempts>=limit) return Optional.empty();
    var due = jdbc.query("""
        select id,tmdb_id,metadata_refresh_failures
        from movie where tmdb_id > 0 and tmdb_id <= 2147483647
          and (not metadata_manual_override or description_en is null)
          and (metadata_next_refresh_at is null or metadata_next_refresh_at<=clock_timestamp())
        order by metadata_next_refresh_at asc nulls first,id
        limit 1 for update
        """,new MapSqlParameterSource(),(rs,n)->new Due(rs.getObject("id",UUID.class),rs.getLong("tmdb_id"),
            rs.getInt("metadata_refresh_failures"))).stream().findFirst();
    if(due.isEmpty()) return Optional.empty();
    Due item=due.get();
    UUID token=UUID.randomUUID();
    // The attempt is charged before I/O, including crashes, failures and empty responses.
    jdbc.update("""
        update movie_metadata_refresh_budget set budget_day=:today,attempts=:attempts,
          next_attempt_at=clock_timestamp()+:gap*interval '1 second',
          claim_token=:token,claimed_movie=:movie,lease_until=clock_timestamp()+:lease*interval '1 minute'
        where id=1
        """,new MapSqlParameterSource().addValue("today",budget.today()).addValue("attempts",attempts+1)
        .addValue("gap",MIN_ATTEMPT_INTERVAL_SECONDS).addValue("token",token).addValue("movie",item.movieId())
        .addValue("lease",LEASE_MINUTES));
    // A crashed claimant has a delayed retry instead of immediate repeated calls.
    jdbc.update("""
        update movie set metadata_next_refresh_at=clock_timestamp()+interval '12 hours'
        where id=:movie
        """,new MapSqlParameterSource("movie",item.movieId()));
    return Optional.of(new Claim(item.movieId(),item.tmdbId(),token,item.failures()));
  }

  @Transactional
  public boolean succeed(Claim claim,TmdbMovieCandidate candidate,int configuredRefreshDays) {
    if(!owns(claim)) return false;
    if(candidate==null||candidate.tmdbId()!=claim.tmdbId()) throw new IllegalArgumentException("Catalog identity mismatch");
    int days = Math.max(30,Math.min(90,configuredRefreshDays));
    // This transaction alone is a provider-origin write. Manual metadata changes still win
    // if committed before this statement, since protection is read under the row update lock.
    jdbc.queryForObject("select set_config('moviemux.metadata_refresh','provider',true)",
        new MapSqlParameterSource(),String.class);
    var params = new MapSqlParameterSource().addValue("movie",claim.movieId()).addValue("tmdb",claim.tmdbId())
        .addValue("pt",candidate.portugueseTitle()).addValue("en",candidate.englishTitle()).addValue("original",candidate.originalTitle())
        .addValue("director",candidate.director()).addValue("poster",safePoster(candidate.urlImage()))
        .addValue("ptTrailer",candidate.portugueseUrlTrailer()).addValue("enTrailer",candidate.englishUrlTrailer())
        .addValue("description",candidate.portugueseDescription()).addValue("descriptionEn",candidate.descriptionEn())
        .addValue("release",candidate.releaseDate()).addValue("runtime",candidate.runtime()).addValue("days",days);
    int changed=jdbc.update("""
        update movie set
          portuguese_title=case when metadata_manual_override then portuguese_title else coalesce(:pt,portuguese_title) end,
          english_title=case when metadata_manual_override then english_title else coalesce(:en,english_title) end,
          original_title=case when metadata_manual_override then original_title else coalesce(:original,original_title) end,
          director=case when metadata_manual_override then director else coalesce(:director,director) end,
          url_image=case when metadata_manual_override or (url_image is not null
            and url_image !~ '^https?://image[.]tmdb[.]org/t/p/(original|w[0-9]+)/[A-Za-z0-9_-]+[.](jpg|jpeg|png|webp)$'
            and url_image !~ '^/[A-Za-z0-9_-]+[.](jpg|jpeg|png|webp)$')
            then url_image else coalesce(:poster,url_image) end,
          portuguese_url_trailer=case when metadata_manual_override then portuguese_url_trailer else coalesce(:ptTrailer,portuguese_url_trailer) end,
          english_url_trailer=case when metadata_manual_override then english_url_trailer else coalesce(:enTrailer,english_url_trailer) end,
          description=case when metadata_manual_override then description else coalesce(:description,description) end,
          description_en=case when metadata_manual_override then coalesce(description_en,:descriptionEn)
            else coalesce(:descriptionEn,description_en) end,
          release_date=case when metadata_manual_override then release_date else coalesce(:release,release_date) end,
          runtime=case when metadata_manual_override then runtime else coalesce(:runtime,runtime) end,
          metadata_last_success_at=clock_timestamp(),metadata_refresh_failures=0,
          metadata_next_refresh_at=clock_timestamp()+:days*interval '1 day'
        where id=:movie and tmdb_id=:tmdb
        """,params);
    release(claim,0);
    return changed==1;
  }

  @Transactional
  public void fail(Claim claim,long retrySeconds,long globalPauseSeconds) {
    if (!owns(claim)) return;
    jdbc.update("""
        update movie set metadata_refresh_failures=least(metadata_refresh_failures+1,20),
          metadata_next_refresh_at=clock_timestamp()+:retry*interval '1 second'
        where id=:movie and tmdb_id=:tmdb
        """,new MapSqlParameterSource().addValue("retry",retrySeconds).addValue("movie",claim.movieId())
        .addValue("tmdb",claim.tmdbId()));
    release(claim,globalPauseSeconds);
  }

  private boolean owns(Claim claim) {
    return !jdbc.query("""
        select id from movie_metadata_refresh_budget
        where id=1 and claim_token=:token and claimed_movie=:movie
          and lease_until>clock_timestamp() for update
        """,new MapSqlParameterSource().addValue("token",claim.token()).addValue("movie",claim.movieId()),
        (rs,n)->rs.getShort(1)).isEmpty();
  }

  private void release(Claim claim,long globalPauseSeconds) {
    jdbc.update("""
        update movie_metadata_refresh_budget set claim_token=null,claimed_movie=null,lease_until=null,
          next_attempt_at=greatest(next_attempt_at,clock_timestamp()+:pause*interval '1 second')
        where id=1 and claim_token=:token
        """,new MapSqlParameterSource().addValue("token",claim.token()).addValue("pause",globalPauseSeconds));
  }

  private static String safePoster(String value) {
    return value!=null&&value.matches("https://image[.]tmdb[.]org/t/p/(original|w[0-9]+)/[A-Za-z0-9_-]+[.](jpg|jpeg|png|webp)")
        ? value : null;
  }
}
