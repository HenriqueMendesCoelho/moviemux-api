package com.moviemux.series.adapter.repository.postgres;
import com.moviemux.progression.domain.model.DisplayProgressionBadge;
import com.moviemux.avatar.domain.AvatarPath;
import com.moviemux.avatar.domain.AvatarAvailability;

import com.moviemux.progression.domain.repository.ProgressionEarning;
import com.moviemux.series.domain.exception.TvCatalogConflictException;
import com.moviemux.series.domain.exception.TvCollectionDeniedException;
import com.moviemux.series.domain.model.TvCatalog;
import com.moviemux.series.domain.model.TvCollections.*;
import com.moviemux.rankingcontent.domain.model.RatingComment;
import com.moviemux.series.domain.repository.TvCatalogStore;
import com.moviemux.series.domain.repository.TvCollectionContent;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class TvCollectionContentPostgresAdapter implements TvCollectionContent {
  private final NamedParameterJdbcTemplate jdbc;
  private final AvatarAvailability avatarEnabled;
  private final TvCollectionAccess access;
  private final TvCatalogStore catalog;
  private final ProgressionEarning progression;
  public TvCollectionContentPostgresAdapter(NamedParameterJdbcTemplate jdbc,TvCollectionAccess access,
      TvCatalogStore catalog,ProgressionEarning progression,AvatarAvailability avatarEnabled){
    this.jdbc=jdbc;this.access=access;this.catalog=catalog;this.progression=progression;this.avatarEnabled=avatarEnabled;
  }
  private record ScopedEntry(UUID series,UUID creator){}
  private ScopedEntry entry(UUID collection,UUID entry){
    return jdbc.query("""
      select series_id,creator_user_id from tv_collection_entry where collection_id=:collection and entry_id=:entry
      """,Map.of("collection",collection,"entry",entry),(r,i)->new ScopedEntry(r.getObject("series_id",UUID.class),r.getObject("creator_user_id",UUID.class)))
      .stream().findFirst().orElseThrow(TvCollectionDeniedException::new);
  }
  private static final String ENTRY_SELECT="""
      select e.entry_id,e.series_id,s.tmdb_id,s.name,s.original_name,s.poster_path,s.backdrop_path,s.first_air_date
      from tv_collection_entry e join tv_series_catalog s on s.id=e.series_id
      """;
  private Entry readEntry(java.sql.ResultSet r,int i)throws java.sql.SQLException{
    return new Entry(r.getObject("entry_id",UUID.class),r.getObject("series_id",UUID.class),r.getLong("tmdb_id"),r.getString("name"),
      r.getString("original_name"),r.getString("poster_path"),r.getString("backdrop_path"),r.getObject("first_air_date",LocalDate.class));
  }
  @Override public Page<Entry> entries(UUID collection,UUID actor,UUID after,int limit){
    access.require(collection,actor,Capability.READ);
    var p=new MapSqlParameterSource().addValue("collection",collection).addValue("after",after).addValue("limit",limit+1);
    var rows=jdbc.query(ENTRY_SELECT+"""
      where e.collection_id=:collection and (cast(:after as uuid) is null or e.entry_id>cast(:after as uuid))
      order by e.entry_id limit :limit
      """,p,this::readEntry);
    var items=rows.stream().limit(limit).toList();
    return new Page<>(items,rows.size()>limit?items.getLast().entryId():null);
  }
  @Override public Optional<Entry> attachExisting(UUID collection,UUID actor,long tmdbId){
    access.require(collection,actor,Capability.READ,Capability.ADD_ENTRY);
    return catalog.findSeries(tmdbId).map(series->link(collection,actor,series));
  }
  @Override public Entry attachFetched(UUID collection,UUID actor,TvCatalog.SeriesDetails details,OffsetDateTime fetchedAt){
    access.require(collection,actor,Capability.READ,Capability.ADD_ENTRY);
    UUID series=catalog.findSeries(details.series().tmdbId()).orElseGet(()->catalog.saveSeries(details,fetchedAt));
    return link(collection,actor,series);
  }
  private Entry link(UUID collection,UUID actor,UUID series){
    var p=Map.of("collection",collection,"actor",actor,"series",series,"entry",UUID.randomUUID());
    jdbc.update("""
      insert into tv_collection_entry(collection_id,entry_id,series_id,creator_user_id,created_at)
      values (:collection,:entry,:series,:actor,clock_timestamp()) on conflict(collection_id,series_id) do nothing
      """,p);
    return jdbc.query(ENTRY_SELECT+" where e.collection_id=:collection and e.series_id=:series",p,this::readEntry)
      .stream().findFirst().orElseThrow(TvCollectionDeniedException::new);
  }
  @Override public List<Season> seasons(UUID collection,UUID entry,UUID actor){
    access.require(collection,actor,Capability.READ);var scope=entry(collection,entry);
    return jdbc.query("""
      select id,tmdb_id,season_number,episode_count,episodes_synced_at is not null as synced from tv_season_catalog
      where series_id=:series order by season_number,id limit 200
      """,Map.of("series",scope.series()),(r,i)->new Season(r.getObject("id",UUID.class),r.getLong("tmdb_id"),r.getInt("season_number"),
      r.getObject("episode_count",Integer.class),r.getBoolean("synced")));
  }
  @Override public SeasonSource syncSource(UUID collection,UUID entry,UUID season,UUID actor){
    access.require(collection,actor,Capability.READ,Capability.ADD_ENTRY);
    return source(entry(collection,entry),season);
  }
  private SeasonSource source(ScopedEntry entry,UUID season){
    return jdbc.query("""
      select s.series_id,c.tmdb_id as series_tmdb,s.tmdb_id as season_tmdb,s.season_number from tv_season_catalog s
      join tv_series_catalog c on c.id=s.series_id where s.series_id=:series and s.id=:season
      """,Map.of("series",entry.series(),"season",season),(r,i)->new SeasonSource(r.getObject("series_id",UUID.class),
      r.getLong("series_tmdb"),r.getLong("season_tmdb"),r.getInt("season_number")))
      .stream().findFirst().orElseThrow(TvCollectionDeniedException::new);
  }
  @Override public void sync(UUID collection,UUID entry,UUID season,UUID actor,SeasonSource prior,TvCatalog.SeasonDetails details,OffsetDateTime fetchedAt){
    access.require(collection,actor,Capability.READ,Capability.ADD_ENTRY);
    var scoped=entry(collection,entry);
    // Lock catalog parent before rechecking the selected stable season; another collection
    // may be synchronizing the same series independently.
    jdbc.queryForObject("select id from tv_series_catalog where id=:series for update",Map.of("series",scoped.series()),UUID.class);
    var current=source(scoped,season);
    if(!current.equals(prior)||details.tmdbId()!=current.tmdbSeasonId()||details.seasonNumber()!=current.seasonNumber())
      throw new TvCatalogConflictException();
    UUID stored=catalog.saveSeason(current.seriesId(),details,fetchedAt);
    if(!stored.equals(season))throw new TvCatalogConflictException();
    jdbc.update("""
      update tv_season_catalog set episodes_synced_at=:fetched where id=:season and series_id=:series
      and (episodes_synced_at is null or episodes_synced_at<:fetched)
      """,Map.of("fetched",fetchedAt,"season",season,"series",current.seriesId()));
  }
  private static final String EPISODE_SELECT="""
      select e.id,e.episode_number,e.air_date,e.runtime,coalesce(d.revealed,false) as revealed,n.score as own_score
      from tv_episode_catalog e
      left join tv_episode_disclosure d on d.collection_id=:collection and d.entry_id=:entry and d.episode_id=e.id
      left join tv_episode_rating n on n.collection_id=:collection and n.entry_id=:entry and n.episode_id=e.id and n.user_id=:actor
      """;
  private Episode readEpisode(java.sql.ResultSet r,int i)throws java.sql.SQLException{
    return new Episode(r.getObject("id",UUID.class),r.getInt("episode_number"),r.getObject("air_date",LocalDate.class),
      r.getObject("runtime",Integer.class),r.getBoolean("revealed"),r.getObject("own_score",Integer.class));
  }
  @Override public List<Episode> episodes(UUID collection,UUID entry,UUID season,UUID actor){
    access.require(collection,actor,Capability.READ);
    var e=entry(collection,entry);source(e,season);
    return jdbc.query(EPISODE_SELECT+"""
      where e.series_id=:series and e.season_id=:season order by e.episode_number,e.id limit 500
      """,Map.of("collection",collection,"entry",entry,"actor",actor,"series",e.series(),"season",season),this::readEpisode);
  }
  private Episode currentEpisode(UUID collection,UUID entry,UUID episode,UUID actor,ScopedEntry e){
    return jdbc.query(EPISODE_SELECT+" where e.series_id=:series and e.id=:episode",
      Map.of("collection",collection,"entry",entry,"actor",actor,"series",e.series(),"episode",episode),this::readEpisode)
      .stream().findFirst().orElseThrow(TvCollectionDeniedException::new);
  }
  private boolean canReveal(TvCollectionAccess.Scope scope,UUID actor,ScopedEntry entry){
    return access.allowed(scope,actor,Capability.REVEAL_ENTRY)
      || (entry.creator().equals(actor)&&access.allowed(scope,actor,Capability.REVEAL_OWN_ENTRY));
  }
  private Map<String,UUID> ratingScope(UUID collection,UUID entry,UUID episode,UUID actor,ScopedEntry e){
    return Map.of("collection",collection,"entry",entry,"episode",episode,"actor",actor,"series",e.series());
  }
  @Override public EpisodeDetail episode(UUID collection,UUID entry,UUID episode,UUID actor){
    var scope=access.require(collection,actor,Capability.READ);var e=entry(collection,entry);
    var v=currentEpisode(collection,entry,episode,actor,e);
    Long count=null,total=null;BigDecimal average=null;
    if(v.revealed()){
      var values=jdbc.queryForMap("""
        select count(*) as count,coalesce(sum(score),0) as total from tv_episode_rating
        where collection_id=:collection and entry_id=:entry and episode_id=:episode
        """,ratingScope(collection,entry,episode,actor,e));
      count=((Number)values.get("count")).longValue();total=((Number)values.get("total")).longValue();
      if(count>0)average=BigDecimal.valueOf(total).divide(BigDecimal.valueOf(count),2,RoundingMode.HALF_UP);
    }
    String ownComment=jdbc.query("select comment from tv_episode_rating where collection_id=:collection and entry_id=:entry and episode_id=:episode and user_id=:actor",
      ratingScope(collection,entry,episode,actor,e),(r,i)->r.getString("comment")).stream().filter(java.util.Objects::nonNull).findFirst().orElse(null);
    return new EpisodeDetail(v.episodeId(),v.episodeNumber(),v.airDate(),v.runtime(),v.revealed(),v.ownScore(),
      !v.revealed()&&canReveal(scope,actor,e),count,total,average,ownComment);
  }
  @Override public Reviews reviews(UUID collection,UUID entry,UUID episode,UUID actor){
    access.require(collection,actor,Capability.READ);var e=entry(collection,entry);
    var v=currentEpisode(collection,entry,episode,actor,e);
    if(!v.revealed())return new Reviews(false,List.of());
    var rows=jdbc.query("""
      select case when position('@' in u.name)=0 then u.name else 'MovieMux' end display_name,n.score,n.comment,u.name badge_name,xp.xp_units badge_xp,coalesce(lb.granted,false) badge_legacy,av.version avatar_version
      from tv_episode_rating n join "user" u on u.id=n.user_id
      left join progression_account xp on xp.account_id=u.id
      left join progression_legacy_badge lb on lb.account_id=u.id
      left join user_profile_avatar av on av.account_id=u.id
      and exists(select 1 from user_statistics avatar_status where avatar_status.user_id=u.id and avatar_status.consecutive_failed_login_attempts<10)
      and not exists(select 1 from friendship_pair blocked where blocked.low_id=least(:actor,u.id)
        and blocked.high_id=greatest(:actor,u.id) and (blocked.low_blocked or blocked.high_blocked))
      where n.collection_id=:collection and n.entry_id=:entry and n.episode_id=:episode
      order by n.created_at,n.user_id limit 300
      """,ratingScope(collection,entry,episode,actor,e),(r,i)->new Review(r.getString("display_name"),r.getInt("score"),DisplayProgressionBadge.project(r.getString("badge_name"),r.getBigDecimal("badge_xp"),r.getBoolean("badge_legacy")),avatarEnabled.enabled()?AvatarPath.of(r.getObject("avatar_version",UUID.class),r.getString("badge_name")):null,r.getString("comment")));
    return new Reviews(true,rows);
  }
  // Explicit override keeps legacy score-only requests inside the class-level transaction proxy.
  @Override public Rating rate(UUID collection,UUID entry,UUID episode,UUID actor,int score){
    return rate(collection,entry,episode,actor,score,RatingComment.omitted());
  }
  @Override public Rating rate(UUID collection,UUID entry,UUID episode,UUID actor,int score,RatingComment comment){
    if(score<0||score>10)throw new IllegalArgumentException("Invalid episode score");
    access.require(collection,actor,Capability.READ,Capability.RATE_OWN);var e=entry(collection,entry);
    var v=currentEpisode(collection,entry,episode,actor,e);
    var p=new MapSqlParameterSource(ratingScope(collection,entry,episode,actor,e)).addValue("score",score).addValue("comment",comment.value(),java.sql.Types.VARCHAR).addValue("commentSupplied",comment.supplied());
    if(v.ownScore()==null){
      jdbc.update("""
        insert into tv_episode_rating(collection_id,entry_id,series_id,episode_id,user_id,score,comment,created_at,updated_at)
        values (:collection,:entry,:series,:episode,:actor,:score,:comment,clock_timestamp(),clock_timestamp())
        """,p);
      progression.episodeRated(actor,episode);
    }else jdbc.update("""
      update tv_episode_rating set score=:score,comment=case when :commentSupplied then :comment else comment end,updated_at=clock_timestamp()
      where collection_id=:collection and entry_id=:entry and episode_id=:episode and user_id=:actor
      and (score<>:score or (:commentSupplied and comment is distinct from :comment))
      """,p);
    return new Rating(episode,score);
  }
  @Override public Disclosure reveal(UUID collection,UUID entry,UUID episode,UUID actor){
    var scope=access.require(collection,actor,Capability.READ);var e=entry(collection,entry);
    currentEpisode(collection,entry,episode,actor,e);
    if(!canReveal(scope,actor,e))throw new TvCollectionDeniedException();
    jdbc.update("""
      insert into tv_episode_disclosure(collection_id,entry_id,series_id,episode_id,revealed)
      values (:collection,:entry,:series,:episode,true) on conflict(collection_id,entry_id,episode_id)
      do update set revealed=true where not tv_episode_disclosure.revealed
      """,ratingScope(collection,entry,episode,actor,e));
    return new Disclosure(episode,true);
  }
}
