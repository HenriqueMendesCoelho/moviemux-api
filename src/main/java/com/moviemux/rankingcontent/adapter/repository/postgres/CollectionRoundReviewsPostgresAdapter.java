package com.moviemux.rankingcontent.adapter.repository.postgres;
import com.moviemux.progression.domain.model.DisplayProgressionBadge;
import com.moviemux.avatar.domain.AvatarPath;
import com.moviemux.avatar.domain.AvatarAvailability;
import com.moviemux.rankingcontent.domain.model.CollectionRoundReviews;
import com.moviemux.rankingcontent.domain.model.CollectionRoundReviews.Review;
import com.moviemux.rankingcontent.domain.port.ReadCollectionRoundReviews;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.stereotype.Repository;

@Repository
public class CollectionRoundReviewsPostgresAdapter implements ReadCollectionRoundReviews {
 private final NamedParameterJdbcTemplate jdbc;
 private final AvatarAvailability avatarEnabled;
 @org.springframework.beans.factory.annotation.Autowired
 public CollectionRoundReviewsPostgresAdapter(NamedParameterJdbcTemplate jdbc,AvatarAvailability avatarEnabled){this.jdbc=jdbc;this.avatarEnabled=avatarEnabled;}
 public CollectionRoundReviewsPostgresAdapter(NamedParameterJdbcTemplate jdbc){this(jdbc,()->false);}
 @Override public Optional<CollectionRoundReviews> find(UUID collection,UUID actor,UUID entry,UUID round,int page,int size,CollectionRoundReviews.Order order){
  String sorting=switch(order){
   case NAME_ASC -> "lower(display_name) asc nulls last,public_code";
   case NAME_DESC -> "lower(display_name) desc nulls last,public_code";
   case SCORE_DESC -> "score desc nulls last,public_code";
   case UPDATED_DESC -> "coalesce(updated_at,created_at) desc,public_code";
  };
  return jdbc.query("""
    with eligible as (
      select t.round_id,t.ranking_id,t.revealed from ranking_movie_round t
      join ranking_movie_entry e on e.ranking_id=t.ranking_id and e.entry_id=t.entry_id and e.removed_at is null
      join ranking r on r.id=t.ranking_id
      join ranking_membership m on m.ranking_id=r.id and m.user_id=:actor and m.active
      join user_statistics s on s.user_id=m.user_id and s.consecutive_failed_login_attempts<10
      where t.ranking_id=:collection and t.entry_id=:entry and t.round_id=:round
        and (r.owner_user_id=:actor or exists(select 1 from ranking_membership_grant g
        where g.ranking_id=r.id and g.user_id=:actor and g.capability='READ'))
    ), rows as (
      select coalesce(m.membership_id,a.deleted_public_code) public_code,
        case when position('@' in u.name)=0 then u.name end display_name,
        a.account_id is null deleted,coalesce(a.account_id=:actor,false) own,n.score,n.comment,n.created_at,n.updated_at,xp.xp_units badge_xp,coalesce(lb.granted,false) badge_legacy,av.version avatar_version
      from eligible t join ranking_movie_rating n on n.ranking_id=t.ranking_id and n.round_id=t.round_id and t.revealed is true
      join ranking_author_identity a on a.ranking_id=n.ranking_id and a.author_id=n.author_id
      left join "user" u on u.id=a.account_id
      left join progression_account xp on xp.account_id=u.id
      left join progression_legacy_badge lb on lb.account_id=u.id
      left join user_profile_avatar av on av.account_id=u.id
      and exists(select 1 from user_statistics avatar_status where avatar_status.user_id=u.id and avatar_status.consecutive_failed_login_attempts<10)
      and not exists(select 1 from friendship_pair blocked where blocked.low_id=least(:actor,u.id)
        and blocked.high_id=greatest(:actor,u.id) and (blocked.low_blocked or blocked.high_blocked))
      left join ranking_membership m on m.ranking_id=a.ranking_id and m.user_id=a.account_id
    ), page as (
      select *,row_number() over(order by %1$s) ordinal from rows order by %1$s limit :size offset :offset
    )
    select e.round_id,e.revealed,(select count(*) from rows) total,p.* from eligible e left join page p on true order by p.ordinal
    """.formatted(sorting),new MapSqlParameterSource().addValue("collection",collection).addValue("actor",actor).addValue("entry",entry)
      .addValue("round",round).addValue("size",size).addValue("offset",(page-1L)*size),rs->{
      if(!rs.next())return Optional.empty();
      UUID id=rs.getObject("round_id",UUID.class);Boolean revealed=rs.getObject("revealed",Boolean.class);
      long total=rs.getLong("total");
      var items=new ArrayList<Review>();
      do {
        UUID code=rs.getObject("public_code",UUID.class);
        if(code!=null)items.add(new Review(code,rs.getString("display_name"),rs.getBoolean("deleted"),rs.getBoolean("own"),
          rs.getObject("score",Integer.class),rs.getObject("created_at",OffsetDateTime.class),rs.getObject("updated_at",OffsetDateTime.class),
          DisplayProgressionBadge.project(rs.getString("display_name"),rs.getBigDecimal("badge_xp"),rs.getBoolean("badge_legacy")),avatarEnabled.enabled()?AvatarPath.of(rs.getObject("avatar_version",UUID.class),rs.getString("display_name")):null,rs.getString("comment")));
      }while(rs.next());
      return Optional.of(new CollectionRoundReviews(id,revealed,items,total));
    });
 }
 @Override public Optional<CollectionRoundReviews.Participation> participation(UUID collection,UUID actor,UUID entry,UUID round,int page,int size){
  return jdbc.query("""
    with eligible as (
      select t.round_id,t.ranking_id,t.revealed from ranking_movie_round t
      join ranking_movie_entry e on e.ranking_id=t.ranking_id and e.entry_id=t.entry_id and e.removed_at is null
      join ranking r on r.id=t.ranking_id
      join ranking_membership m on m.ranking_id=r.id and m.user_id=:actor and m.active
      join user_statistics s on s.user_id=m.user_id and s.consecutive_failed_login_attempts<10
      where t.ranking_id=:collection and t.entry_id=:entry and t.round_id=:round
        and (r.owner_user_id=:actor or exists(select 1 from ranking_membership_grant g
        where g.ranking_id=r.id and g.user_id=:actor and g.capability='READ'))
    ), participants as (
      select coalesce(m.membership_id,a.deleted_public_code) public_code,
        case when position('@' in u.name)=0 then u.name end display_name,
        a.account_id is null deleted,coalesce(a.account_id=:actor,false) own
      from eligible t join ranking_movie_rating n on n.ranking_id=t.ranking_id and n.round_id=t.round_id
        and t.revealed is false
      join ranking_author_identity a on a.ranking_id=n.ranking_id and a.author_id=n.author_id
      left join "user" u on u.id=a.account_id
      left join ranking_membership m on m.ranking_id=a.ranking_id and m.user_id=a.account_id
    ), page as (
      select *,row_number() over(order by lower(display_name) asc nulls last,public_code) ordinal
      from participants order by lower(display_name) asc nulls last,public_code limit :size offset :offset
    )
    select e.round_id,e.revealed,(select count(*) from participants) total,p.*
    from eligible e left join page p on true order by p.ordinal
    """,new MapSqlParameterSource().addValue("collection",collection).addValue("actor",actor).addValue("entry",entry)
      .addValue("round",round).addValue("size",size).addValue("offset",(page-1L)*size),rs->{
      if(!rs.next())return Optional.empty();
      UUID id=rs.getObject("round_id",UUID.class);Boolean revealed=rs.getObject("revealed",Boolean.class);
      long total=rs.getLong("total");
      var items=new ArrayList<CollectionRoundReviews.Participant>();
      do {
        UUID code=rs.getObject("public_code",UUID.class);
        if(code!=null)items.add(new CollectionRoundReviews.Participant(code,rs.getString("display_name"),rs.getBoolean("deleted"),rs.getBoolean("own")));
      }while(rs.next());
      return Optional.of(new CollectionRoundReviews.Participation(id,revealed,items,total));
    });
 }
 @Override public Optional<CollectionRoundReviews.OwnStatus> own(UUID collection,UUID actor,UUID entry,UUID round){
  return jdbc.query("""
    select t.round_id,n.author_id is not null present,n.score,n.comment,
      case when n.author_id is null and r.archived_at is null and (r.owner_user_id=:actor or
        exists(select 1 from ranking_membership_grant grant_row where grant_row.ranking_id=r.id
          and grant_row.user_id=:actor and grant_row.capability='RATE_OWN'))
        then recovery.removed_at+interval '24 hours' end recoverable_until
    from ranking_movie_round t
    join ranking_movie_entry e on e.ranking_id=t.ranking_id and e.entry_id=t.entry_id and e.removed_at is null
    join ranking r on r.id=t.ranking_id
    join ranking_membership m on m.ranking_id=r.id and m.user_id=:actor and m.active
    join user_statistics s on s.user_id=m.user_id and s.consecutive_failed_login_attempts<10
    left join ranking_author_identity a on a.ranking_id=t.ranking_id and a.account_id=:actor
    left join ranking_movie_rating n on n.ranking_id=t.ranking_id and n.round_id=t.round_id and n.author_id=a.author_id
    left join ranking_movie_rating_recovery recovery on recovery.ranking_id=t.ranking_id
      and recovery.round_id=t.round_id and recovery.author_id=a.author_id
      and recovery.removed_at>clock_timestamp()-interval '24 hours'
    where t.ranking_id=:collection and t.entry_id=:entry and t.round_id=:round
      and (r.owner_user_id=:actor or exists(select 1 from ranking_membership_grant g
      where g.ranking_id=r.id and g.user_id=:actor and g.capability='READ'))
    """,Map.of("collection",collection,"actor",actor,"entry",entry,"round",round),
    (rs,n)->new CollectionRoundReviews.OwnStatus(rs.getObject("round_id",UUID.class),rs.getBoolean("present"),rs.getObject("score",Integer.class),rs.getObject("recoverable_until",OffsetDateTime.class),rs.getString("comment"))).stream().findFirst();
 }
}
