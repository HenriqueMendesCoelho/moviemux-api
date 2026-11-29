package com.moviemux.rankingcontent.adapter.repository.postgres;

import com.moviemux.rankingcontent.domain.model.CollectionStatistics;
import com.moviemux.rankingcontent.domain.model.CollectionStatistics.GenreCount;
import com.moviemux.rankingcontent.domain.model.CollectionStatistics.MonthCount;
import com.moviemux.rankingcontent.domain.model.CollectionStatistics.Personal;
import com.moviemux.rankingcontent.domain.port.ReadCollectionStatistics;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class CollectionStatisticsPostgresAdapter implements ReadCollectionStatistics {
  private final NamedParameterJdbcTemplate jdbc;

  public CollectionStatisticsPostgresAdapter(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  private record Totals(long count, long runtime, BigDecimal averageRuntime,
      BigDecimal averageRating, long ratingCount) {}

  private static final String ACTIVE_FILMS = """
      select e.entry_id,e.movie_id,e.created_at,e.added_by_author_id,m.runtime
      from ranking_movie_entry e join movie m on m.id=e.movie_id
      where e.ranking_id=:collection and e.removed_at is null
      """;

  @Override
  public Optional<CollectionStatistics> find(UUID collection, UUID actor, YearMonth currentMonth) {
    var scope = Map.of("collection", collection, "actor", actor);
    boolean allowed = Boolean.TRUE.equals(jdbc.queryForObject("""
        select exists(select 1 from ranking r
        join ranking_membership m on m.ranking_id=r.id and m.user_id=:actor and m.active
        join user_statistics s on s.user_id=m.user_id and s.consecutive_failed_login_attempts<10
        where r.id=:collection and (r.owner_user_id=:actor or exists(
          select 1 from ranking_membership_grant g where g.ranking_id=r.id
          and g.user_id=:actor and g.capability='READ')))
        """, scope, Boolean.class));
    if (!allowed) return Optional.empty();

    Totals totals = jdbc.queryForObject("with films as (" + ACTIVE_FILMS + """
        ), runtime as (
          select count(*) total,coalesce(sum(runtime),0) minutes,round(avg(runtime),2) runtime_average from films
        ), rating as (
          select round(avg(n.score),2) rating_average,count(n.score) votes
          from films f join ranking_movie_round t on t.ranking_id=:collection and t.entry_id=f.entry_id and t.revealed is true
          join ranking_movie_rating n on n.ranking_id=t.ranking_id and n.round_id=t.round_id
        )
        select * from runtime cross join rating
        """, scope, (rs,i) -> new Totals(rs.getLong("total"), rs.getLong("minutes"),
        rs.getBigDecimal("runtime_average"), rs.getBigDecimal("rating_average"), rs.getLong("votes")));

    var genres = jdbc.query("with films as (" + ACTIVE_FILMS + """
        )
        select g.id,g.name,g.tmdb_id,count(distinct f.entry_id) total
        from films f join movies_genres mg on mg.movie_id=f.movie_id
        join movie_genre g on g.id=mg.genre_id
        group by g.id,g.name,g.tmdb_id order by total desc,g.name,g.id
        """, scope, (rs,i) -> new GenreCount(rs.getLong("id"), rs.getString("name"),
        rs.getObject("tmdb_id", Long.class), rs.getLong("total")));

    var months = jdbc.query("with films as (" + ACTIVE_FILMS + """
        ), months as (
          select generate_series(cast(:firstMonth as date),cast(:lastMonth as date),interval '1 month') as month_start
        ), counts as (
          select date_trunc('month',created_at at time zone 'UTC') as month_start,count(*) total
          from films group by 1
        )
        select to_char(months.month_start,'YYYY-MM') as month_key,coalesce(counts.total,0) total
        from months left join counts on counts.month_start=months.month_start order by months.month_start
        """, Map.of("collection", collection, "firstMonth",currentMonth.minusMonths(5).atDay(1),
        "lastMonth",currentMonth.atDay(1)), (rs,i) -> new MonthCount(rs.getString("month_key"),rs.getLong("total")));

    Personal personal = jdbc.queryForObject("with films as (" + ACTIVE_FILMS + """
        ), own_author as (
          select author_id from ranking_author_identity where ranking_id=:collection and account_id=:actor
        ), own_ratings as (
          select f.entry_id,n.score from films f
          join ranking_movie_round t on t.ranking_id=:collection and t.entry_id=f.entry_id
          join ranking_movie_rating n on n.ranking_id=t.ranking_id and n.round_id=t.round_id
          join own_author a on a.author_id=n.author_id where n.score is not null
        ), ratings as (
          select round(avg(score),2) rating_average,count(*) votes from own_ratings
        ), rated_films as (
          select count(*) rated_movies,coalesce(sum(f.runtime),0) minutes,round(avg(f.runtime),2) runtime_average
          from films f where exists(select 1 from own_ratings n where n.entry_id=f.entry_id)
        ), added as (
          select count(*) movies_added from films f join own_author a on a.author_id=f.added_by_author_id
        )
        select * from ratings cross join rated_films cross join added
        """, scope, (rs,i) -> new Personal(rs.getLong("votes"),rs.getBigDecimal("rating_average"),
        rs.getBigDecimal("runtime_average"),rs.getLong("movies_added"),rs.getLong("minutes"),rs.getLong("rated_movies")));

    return Optional.of(new CollectionStatistics(totals.count(),totals.runtime(),totals.averageRuntime(),
        totals.averageRating(),totals.ratingCount(),genres,months,personal));
  }
}
