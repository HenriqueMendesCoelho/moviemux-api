package com.moviemux.retrospective;

import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class YearlyRetrospectiveRepository {
  private final NamedParameterJdbcTemplate jdbc;

  public YearlyRetrospectiveRepository(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  // Authorize and aggregate in one statement: no cross-snapshot membership or reveal leak.
  static final String QUERY = """
      with enabled as (
        select user_id from user_statistics
        where user_id=:actor and consecutive_failed_login_attempts<10
      ), eligible as (
        select r.id from enabled u join ranking_membership m on m.user_id=u.user_id and m.active
        join ranking r on r.id=m.ranking_id and r.archived_at is null
        where (cast(:collection as uuid) is null or r.id=:collection)
          and (r.owner_user_id=u.user_id or exists (
            select 1 from ranking_membership_grant g
            where g.ranking_id=r.id and g.user_id=u.user_id and g.capability='READ'))
      ), authorized as (
        select 1 where exists(select 1 from enabled)
          and (cast(:collection as uuid) is null or exists(select 1 from eligible))
      ), ratings as (
        select e.movie_id, t.ranking_id, t.round_id, n.score, n.created_at, movie.runtime
        from eligible r join ranking_movie_entry e on e.ranking_id=r.id and e.removed_at is null
        join ranking_movie_round t on t.ranking_id=e.ranking_id and t.entry_id=e.entry_id
        join ranking_movie_rating n on n.ranking_id=t.ranking_id and n.round_id=t.round_id
        join movie on movie.id=e.movie_id
        where n.score between 0 and 10 and n.created_at>=:start and n.created_at<:end
          and ((cast(:collection as uuid) is not null and t.revealed is true)
            or (cast(:collection as uuid) is null and exists (
              select 1 from ranking_author_identity a
              where a.ranking_id=n.ranking_id and a.author_id=n.author_id and a.account_id=:actor)))
      ), totals as (
        select count(*) ratings, count(distinct movie_id) films, round(avg(score),2) average from ratings
      ), durations as (
        select count(*) rounds,coalesce(sum(greatest(runtime,0)),0) minutes
        from (select distinct ranking_id,round_id,runtime from ratings) distinct_rounds
      ), monthly as (
        select extract(month from created_at at time zone 'UTC')::int as month_number,count(*) as month_count
        from ratings group by 1
      ), ordered_films as (
        select movie_id,count(*) votes,round(avg(score),2) average,
          row_number() over(order by avg(score) desc,count(*) desc,movie_id) as film_position
        from ratings group by movie_id
        order by avg(score) desc,count(*) desc,movie_id limit 5
      )
      select totals.*,durations.*,months.month_number,coalesce(monthly.month_count,0) as month_count,
        f.movie_id,f.votes,f.average film_average,m.portuguese_title,m.english_title,
        left(m.url_image,512) poster_path
      from authorized cross join totals cross join durations
      cross join generate_series(1,12) as months(month_number)
      left join monthly on monthly.month_number=months.month_number
      left join ordered_films f on f.film_position=months.month_number
      left join movie m on m.id=f.movie_id
      order by months.month_number
      """;

  public Optional<YearlyRetrospective> find(UUID actor, UUID collection, int year,
      OffsetDateTime start, OffsetDateTime end, boolean partial) {
    var params = new MapSqlParameterSource().addValue("actor", actor)
        .addValue("collection", collection, Types.OTHER).addValue("start", start).addValue("end", end);
    return jdbc.query(QUERY, params, rows -> {
      if (!rows.next()) return Optional.empty();
      long ratingCount = rows.getLong("ratings");
      long filmCount = rows.getLong("films");
      long ratedRoundCount = rows.getLong("rounds");
      long estimatedMinutes = rows.getLong("minutes");
      var averageRating = rows.getBigDecimal("average");
      var months = new ArrayList<YearlyRetrospective.Month>();
      var topFilms = new ArrayList<YearlyRetrospective.Film>();
      do {
        months.add(new YearlyRetrospective.Month(rows.getInt("month_number"), rows.getLong("month_count")));
        UUID movieId = rows.getObject("movie_id", UUID.class);
        if (movieId != null) {
          topFilms.add(new YearlyRetrospective.Film(movieId, rows.getString("portuguese_title"),
              rows.getString("english_title"), rows.getString("poster_path"), rows.getLong("votes"),
              rows.getBigDecimal("film_average")));
        }
      } while (rows.next());
      return Optional.of(new YearlyRetrospective(year, collection, partial, ratingCount, filmCount,
          ratedRoundCount, estimatedMinutes, averageRating, List.copyOf(months), List.copyOf(topFilms)));
    });
  }
}
