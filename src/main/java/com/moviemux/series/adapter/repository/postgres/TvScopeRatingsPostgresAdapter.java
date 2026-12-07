package com.moviemux.series.adapter.repository.postgres;

import com.moviemux.progression.domain.model.DisplayProgressionBadge;
import com.moviemux.avatar.domain.AvatarPath;
import com.moviemux.avatar.domain.AvatarAvailability;
import com.moviemux.series.domain.exception.TvCollectionDeniedException;
import com.moviemux.series.domain.model.TvCollections.*;
import com.moviemux.series.domain.repository.TvScopeRatings;
import com.moviemux.rankingcontent.domain.model.RatingComment;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class TvScopeRatingsPostgresAdapter implements TvScopeRatings {
  private final NamedParameterJdbcTemplate jdbc;
  private final AvatarAvailability avatarEnabled;
  private final TvCollectionAccess access;
  public TvScopeRatingsPostgresAdapter(NamedParameterJdbcTemplate jdbc, TvCollectionAccess access,AvatarAvailability avatarEnabled) {
    this.jdbc=jdbc; this.access=access;this.avatarEnabled=avatarEnabled;
  }

  // SQL identifiers and fragments are exclusively server-defined, never request-controlled.
  private enum Kind {
    SERIES("tv_series_rating","tv_series_disclosure","","",""),
    SEASON("tv_season_rating","tv_season_disclosure"," and season_id=:season",",season_id",",:season");
    final String rating, disclosure, filter, columns, values;
    Kind(String rating,String disclosure,String filter,String columns,String values) {
      this.rating=rating;this.disclosure=disclosure;this.filter=filter;this.columns=columns;this.values=values;
    }
  }
  private record Entry(UUID series,UUID creator){}
  private record Scope(Kind kind, MapSqlParameterSource p, Integer seasonNumber, boolean canReveal) {
    String where(){return " where collection_id=:collection and entry_id=:entry"+kind.filter;}
  }
  private Scope scope(Target t, boolean rate) {
    var collection=rate?access.require(t.collection(),t.actor(),Capability.READ,Capability.RATE_OWN)
        :access.require(t.collection(),t.actor(),Capability.READ);
    var p=new MapSqlParameterSource().addValue("collection",t.collection()).addValue("entry",t.entry()).addValue("actor",t.actor());
    var entry=jdbc.query("select series_id,creator_user_id from tv_collection_entry where collection_id=:collection and entry_id=:entry",
        p,(r,i)->new Entry(r.getObject("series_id",UUID.class),r.getObject("creator_user_id",UUID.class)))
        .stream().findFirst().orElseThrow(TvCollectionDeniedException::new);
    p.addValue("series",entry.series());
    var kind=Kind.SERIES;Integer seasonNumber=null;
    if(t.season()!=null){
      kind=Kind.SEASON;p.addValue("season",t.season());
      seasonNumber=jdbc.queryForList("select season_number from tv_season_catalog where id=:season and series_id=:series",p,Integer.class)
          .stream().findFirst().orElseThrow(TvCollectionDeniedException::new);
    }
    boolean canReveal=access.allowed(collection,t.actor(),Capability.REVEAL_ENTRY)
      || (entry.creator().equals(t.actor())&&access.allowed(collection,t.actor(),Capability.REVEAL_OWN_ENTRY));
    return new Scope(kind,p,seasonNumber,canReveal);
  }
  private boolean revealed(Scope s) {
    return jdbc.queryForList("select revealed from "+s.kind.disclosure+s.where(),s.p,Boolean.class).contains(true);
  }
  @Override public Detail detail(Target target) {
    var s=scope(target,false);
    record Own(int score,String comment){}
    var own=jdbc.query("select score,comment from "+s.kind.rating+s.where()+" and user_id=:actor",s.p,
      (r,i)->new Own(r.getInt("score"),r.getString("comment"))).stream().findFirst().orElse(null);
    if(!revealed(s))return new Detail(s.seasonNumber,own==null?null:own.score(),false,s.canReveal,null,null,null,own==null?null:own.comment());
    var counts=jdbc.queryForMap("select count(*) as count,coalesce(sum(score),0) as total from "+s.kind.rating+s.where(),s.p);
    long count=((Number)counts.get("count")).longValue(),total=((Number)counts.get("total")).longValue();
    BigDecimal average=count==0?null:BigDecimal.valueOf(total).divide(BigDecimal.valueOf(count),2,RoundingMode.HALF_UP);
    return new Detail(s.seasonNumber,own==null?null:own.score(),true,false,count,total,average,own==null?null:own.comment());
  }
  @Override public Reviews reviews(Target target) {
    var s=scope(target,false);
    if(!revealed(s))return new Reviews(false,List.of());
    var rows=jdbc.query("""
      select case when position('@' in u.name)=0 then u.name else 'MovieMux' end display_name,n.score,n.comment,
       u.name badge_name,xp.xp_units badge_xp,coalesce(lb.granted,false) badge_legacy,av.version avatar_version
      from %s n join "user" u on u.id=n.user_id
      left join progression_account xp on xp.account_id=u.id
      left join progression_legacy_badge lb on lb.account_id=u.id
      left join user_profile_avatar av on av.account_id=u.id
      and exists(select 1 from user_statistics avatar_status where avatar_status.user_id=u.id and avatar_status.consecutive_failed_login_attempts<10)
      and not exists(select 1 from friendship_pair blocked where blocked.low_id=least(:actor,u.id)
        and blocked.high_id=greatest(:actor,u.id) and (blocked.low_blocked or blocked.high_blocked))
      where n.collection_id=:collection and n.entry_id=:entry %s
      order by n.created_at,n.user_id limit 300
      """.formatted(s.kind.rating,s.kind==Kind.SEASON?"and n.season_id=:season":""),s.p,
      (r,i)->new Review(r.getString("display_name"),r.getInt("score"),DisplayProgressionBadge.project(
          r.getString("badge_name"),r.getBigDecimal("badge_xp"),r.getBoolean("badge_legacy")),avatarEnabled.enabled()?AvatarPath.of(r.getObject("avatar_version",UUID.class),r.getString("badge_name")):null,r.getString("comment")));
    return new Reviews(true,rows);
  }
  @Override public void rate(Target target,int score) {
    rate(target,score,RatingComment.omitted());
  }
  @Override public void rate(Target target,int score,RatingComment comment) {
    if(score<0||score>10)throw new IllegalArgumentException("Invalid TV score");
    var s=scope(target,true);s.p.addValue("score",score).addValue("comment",comment.value(),java.sql.Types.VARCHAR).addValue("commentSupplied",comment.supplied());
    jdbc.update("""
      insert into %s(collection_id,entry_id,series_id%s,user_id,score,comment,created_at,updated_at)
      values (:collection,:entry,:series%s,:actor,:score,:comment,clock_timestamp(),clock_timestamp())
      on conflict(collection_id,entry_id%s,user_id) do update set score=excluded.score,
        comment=case when :commentSupplied then excluded.comment else %s.comment end,updated_at=clock_timestamp()
      where %s.score<>excluded.score OR (:commentSupplied and %s.comment is distinct from excluded.comment)
      """.formatted(s.kind.rating,s.kind.columns,s.kind.values,s.kind.columns,s.kind.rating,s.kind.rating,s.kind.rating),s.p);
    // No progression earning: neither whole series nor season XP has been approved.
  }
  @Override public void reveal(Target target) {
    var s=scope(target,false);
    if(!s.canReveal)throw new TvCollectionDeniedException();
    jdbc.update("""
      insert into %s(collection_id,entry_id,series_id%s,revealed)
      values (:collection,:entry,:series%s,true)
      on conflict(collection_id,entry_id%s) do update set revealed=true where not %s.revealed
      """.formatted(s.kind.disclosure,s.kind.columns,s.kind.values,s.kind.columns,s.kind.disclosure),s.p);
  }
}
