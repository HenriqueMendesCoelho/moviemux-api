package com.moviemux.series.adapter.repository.postgres;

import com.moviemux.series.domain.exception.TvCatalogConflictException;
import com.moviemux.series.domain.model.TvCatalog;
import com.moviemux.series.domain.repository.TvCatalogStore;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class TvCatalogStorePostgresAdapter implements TvCatalogStore {
  private final NamedParameterJdbcTemplate jdbc;
  public TvCatalogStorePostgresAdapter(NamedParameterJdbcTemplate jdbc){this.jdbc=jdbc;}

  @Override public Optional<UUID> findSeries(long tmdbId) {
    return jdbc.queryForList("select id from tv_series_catalog where tmdb_id=:tmdb",Map.of("tmdb",tmdbId),UUID.class)
        .stream().findFirst();
  }

  @Override @Transactional
  public UUID saveSeries(TvCatalog.SeriesDetails details,OffsetDateTime fetchedAt) {
    Objects.requireNonNull(details);Objects.requireNonNull(fetchedAt);
    var m=details.series();
    var p=new MapSqlParameterSource().addValue("id",UUID.randomUUID()).addValue("tmdb",m.tmdbId())
        .addValue("name",m.name()).addValue("original",m.originalName()).addValue("poster",m.posterPath())
        .addValue("backdrop",m.backdropPath()).addValue("firstAir",m.firstAirDate()).addValue("fetched",fetchedAt);
    jdbc.update("""
        insert into tv_series_catalog(id,tmdb_id,name,original_name,poster_path,backdrop_path,first_air_date,fetched_at)
        values (:id,:tmdb,:name,:original,:poster,:backdrop,:firstAir,:fetched)
        on conflict(tmdb_id) do update set name=excluded.name,original_name=excluded.original_name,
          poster_path=excluded.poster_path,backdrop_path=excluded.backdrop_path,
          first_air_date=excluded.first_air_date,fetched_at=excluded.fetched_at
        where tv_series_catalog.fetched_at<excluded.fetched_at
        """,p);
    UUID id=jdbc.queryForObject("select id from tv_series_catalog where tmdb_id=:tmdb for update",p,UUID.class);
    for(var season:details.seasons()) saveSeasonSummary(id,season,fetchedAt);
    return id;
  }

  private UUID saveSeasonSummary(UUID seriesId,TvCatalog.Season season,OffsetDateTime fetchedAt) {
    var p=new MapSqlParameterSource().addValue("id",UUID.randomUUID()).addValue("series",seriesId)
      .addValue("tmdb",season.tmdbId()).addValue("number",season.seasonNumber())
      .addValue("count",season.episodeCount()).addValue("fetched",fetchedAt);
    jdbc.update("""
        insert into tv_season_catalog(id,series_id,tmdb_id,season_number,episode_count,fetched_at)
        values (:id,:series,:tmdb,:number,:count,:fetched)
        on conflict(tmdb_id) do update set season_number=excluded.season_number,episode_count=excluded.episode_count,
            fetched_at=excluded.fetched_at
        where tv_season_catalog.series_id=excluded.series_id and tv_season_catalog.fetched_at<excluded.fetched_at
        """,p);
    return jdbc.queryForList("select id from tv_season_catalog where series_id=:series and tmdb_id=:tmdb for update",p,UUID.class)
        .stream().findFirst().orElseThrow(TvCatalogConflictException::new);
  }

  @Override @Transactional
  public UUID saveSeason(UUID seriesId,TvCatalog.SeasonDetails details,OffsetDateTime fetchedAt) {
    Objects.requireNonNull(details);Objects.requireNonNull(fetchedAt);
    if(jdbc.queryForList("select id from tv_series_catalog where id=:series for update",Map.of("series",seriesId),UUID.class).isEmpty())
      throw new TvCatalogConflictException();
    var p=new MapSqlParameterSource().addValue("series",seriesId).addValue("tmdb",details.tmdbId())
        .addValue("number",details.seasonNumber()).addValue("fetched",fetchedAt);
    UUID seasonId=jdbc.queryForList("select id from tv_season_catalog where series_id=:series and tmdb_id=:tmdb for update",p,UUID.class)
        .stream().findFirst().orElseThrow(TvCatalogConflictException::new);
    jdbc.update("""
        update tv_season_catalog set season_number=:number,fetched_at=:fetched
        where series_id=:series and tmdb_id=:tmdb and fetched_at<:fetched
        """,p);
    for(var episode:details.episodes()) {
      var e=new MapSqlParameterSource().addValue("id",UUID.randomUUID()).addValue("series",seriesId)
          .addValue("season",seasonId).addValue("tmdb",episode.tmdbId()).addValue("number",episode.episodeNumber())
          .addValue("air",episode.airDate()).addValue("runtime",episode.runtime()).addValue("fetched",fetchedAt);
      jdbc.update("""
        insert into tv_episode_catalog(id,series_id,season_id,tmdb_id,episode_number,air_date,runtime,fetched_at)
        values (:id,:series,:season,:tmdb,:number,:air,:runtime,:fetched)
        on conflict(tmdb_id) do update set episode_number=excluded.episode_number,air_date=excluded.air_date,
            runtime=excluded.runtime,fetched_at=excluded.fetched_at
        where tv_episode_catalog.series_id=excluded.series_id and tv_episode_catalog.season_id=excluded.season_id
          and tv_episode_catalog.fetched_at<excluded.fetched_at
        """,e);
      if(jdbc.queryForList("""
          select id from tv_episode_catalog where series_id=:series and season_id=:season and tmdb_id=:tmdb
          """,e,UUID.class).isEmpty()) throw new TvCatalogConflictException();
    }
    return seasonId;
  }
}
