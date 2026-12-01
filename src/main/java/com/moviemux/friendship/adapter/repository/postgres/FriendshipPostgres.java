package com.moviemux.friendship.adapter.repository.postgres;

import com.moviemux.friendship.domain.FriendshipFailure;
import static com.moviemux.friendship.domain.FriendshipFailure.Reason.*;
import com.moviemux.friendship.domain.FriendshipView.*;
import com.moviemux.progression.domain.model.DisplayProgressionBadge;
import com.moviemux.avatar.domain.AvatarPath;
import com.moviemux.avatar.domain.AvatarAvailability;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class FriendshipPostgres {
 private final NamedParameterJdbcTemplate jdbc;
 private final boolean tvEnabled;
 private final AvatarAvailability avatarEnabled;
 public FriendshipPostgres(NamedParameterJdbcTemplate jdbc,@Value("${tv.enabled:false}") boolean tvEnabled,AvatarAvailability avatarEnabled){this.jdbc=jdbc;this.tvEnabled=tvEnabled;this.avatarEnabled=avatarEnabled;}
 private static final String ELIGIBLE="""
 with eligible as (
   select peer.user_id,peer.membership_id,r.id scope_id,false tv
   from ranking r join ranking_membership me on me.ranking_id=r.id and me.user_id=:actor and me.active
   join ranking_membership peer on peer.ranking_id=r.id and peer.active and peer.user_id<>:actor
   join user_statistics stats on stats.user_id=peer.user_id and stats.consecutive_failed_login_attempts<10
   where r.archived_at is null
   and (r.owner_user_id=:actor or exists(select 1 from ranking_membership_grant g where g.ranking_id=r.id and g.user_id=:actor and g.capability='READ'))
   and (r.owner_user_id=peer.user_id or exists(select 1 from ranking_membership_grant g where g.ranking_id=r.id and g.user_id=peer.user_id and g.capability='READ'))
   union all
   select peer.user_id,peer.membership_id,r.id,true
   from tv_collection r join tv_collection_membership me on me.collection_id=r.id and me.user_id=:actor and me.active
   join tv_collection_membership peer on peer.collection_id=r.id and peer.active and peer.user_id<>:actor
   join user_statistics stats on stats.user_id=peer.user_id and stats.consecutive_failed_login_attempts<10
   where :tvEnabled
   and (r.owner_user_id=:actor or exists(select 1 from tv_collection_grant g where g.collection_id=r.id and g.user_id=:actor and g.capability='READ'))
   and (r.owner_user_id=peer.user_id or exists(select 1 from tv_collection_grant g where g.collection_id=r.id and g.user_id=peer.user_id and g.capability='READ'))
 )
 """;
 private static final String IDENTITY="u.name display_name,xp.xp_units badge_xp,coalesce(lb.granted,false) badge_legacy,av.version avatar_version ";
 private static final String BADGES="""
 left join progression_account xp on xp.account_id=u.id
 left join progression_legacy_badge lb on lb.account_id=u.id
 left join user_profile_avatar av on av.account_id=u.id
      and exists(select 1 from user_statistics avatar_status where avatar_status.user_id=u.id and avatar_status.consecutive_failed_login_attempts<10)
      and not exists(select 1 from friendship_pair blocked where blocked.low_id=least(:actor,u.id)
        and blocked.high_id=greatest(:actor,u.id) and (blocked.low_blocked or blocked.high_blocked))
 """;
 private static final String ACTIVE_PAIR="""
 p.state='ACCEPTED' and not p.low_blocked and not p.high_blocked
 """;
 private static final String PARTY="(p.low_id=:actor or p.high_id=:actor)";
 private static final String PEER="case when p.low_id=:actor then p.high_id else p.low_id end";
 private static final String LIVE_PENDING="p.state='PENDING' and p.requested_at>clock_timestamp()-interval '30 days'";
 private static final String UNBLOCKED="not p.low_blocked and not p.high_blocked";
 private record Scope(UUID target,UUID membership,UUID collection,boolean tv){}
 private record Pair(UUID id,UUID low,UUID high,String state,UUID requestedBy,OffsetDateTime requestedAt,
    OffsetDateTime retryAfter,boolean lowBlocked,boolean highBlocked,String lastAction,UUID lastActor) {
   boolean participant(UUID actor){return low.equals(actor)||high.equals(actor);}
   UUID other(UUID actor){return low.equals(actor)?high:low;}
   boolean ownBlock(UUID actor){return low.equals(actor)?lowBlocked:highBlocked;}
   boolean peerBlock(UUID actor){return low.equals(actor)?highBlocked:lowBlocked;}
   boolean blocked(){return lowBlocked||highBlocked;}
   boolean replay(UUID actor,Action action){return action.name().equals(lastAction)&&actor.equals(lastActor);}
 }
 private void enabled(UUID actor,boolean lock){
   if(jdbc.queryForList("select user_id from user_statistics where user_id=:actor and consecutive_failed_login_attempts<10"+
       (lock?" for update":""),Map.of("actor",actor),UUID.class).isEmpty())throw fail(NOT_FOUND);
 }
 private OffsetDateTime now(){return jdbc.queryForObject("select clock_timestamp()",Map.of(),OffsetDateTime.class);}
 private static FriendshipFailure fail(FriendshipFailure.Reason r){return new FriendshipFailure(r);}
 private static UUID low(UUID a,UUID b){return a.toString().compareTo(b.toString())<0?a:b;}
 private static UUID high(UUID a,UUID b){return low(a,b).equals(a)?b:a;}
 private Pair mapPair(ResultSet r,int i)throws SQLException{
   return new Pair(r.getObject("id",UUID.class),r.getObject("low_id",UUID.class),r.getObject("high_id",UUID.class),
     r.getString("state"),r.getObject("requested_by",UUID.class),r.getObject("requested_at",OffsetDateTime.class),
     r.getObject("retry_after",OffsetDateTime.class),r.getBoolean("low_blocked"),r.getBoolean("high_blocked"),
     r.getString("last_action"),r.getObject("last_actor",UUID.class));
 }
 private Optional<Pair> pair(UUID actor,UUID target,boolean lock){
   return jdbc.query("select * from friendship_pair where low_id=:low and high_id=:high"+(lock?" for update":""),
     Map.of("low",low(actor,target),"high",high(actor,target)),this::mapPair).stream().findFirst();
 }
 private Pair scoped(UUID actor,UUID id){
   return jdbc.query("select * from friendship_pair p where id=:id and "+PARTY+" for update",Map.of("actor",actor,"id",id),this::mapPair)
     .stream().findFirst().orElseThrow(()->fail(NOT_FOUND));
 }
 private MapSqlParameterSource paging(UUID actor,UUID after,int limit){
   return new MapSqlParameterSource().addValue("actor",actor).addValue("after",after).addValue("size",limit+1).addValue("tvEnabled",tvEnabled);
 }
 private Identity identity(ResultSet r,boolean photoAllowed)throws SQLException {
   String name=r.getString("display_name");
   var badge=DisplayProgressionBadge.project(name,r.getBigDecimal("badge_xp"),r.getBoolean("badge_legacy"));
   if(badge==null||name.codePoints().anyMatch(Character::isISOControl))return new Identity("MovieMux",null);
   return new Identity(name,badge,photoAllowed&&avatarEnabled.enabled()?AvatarPath.of(r.getObject("avatar_version",UUID.class),name):null);
 }
 @Transactional(readOnly=true)
 public Page<Candidate> candidates(UUID actor,UUID after,int limit){
   enabled(actor,false);
   var rows=jdbc.query(ELIGIBLE+"""
     , available as (
       select e.* from eligible e where not exists(
         select 1 from friendship_pair p
         where p.low_id=least(:actor,e.user_id) and p.high_id=greatest(:actor,e.user_id)
         and (p.low_blocked or p.high_blocked or p.state='ACCEPTED'
           or (p.state='PENDING' and p.requested_at>clock_timestamp()-interval '37 days')
           or p.retry_after>clock_timestamp()))
     ), dedup as(select distinct on(user_id) user_id,membership_id from available order by user_id,membership_id)
     select d.membership_id,
     """+IDENTITY+"""
     from dedup d join "user" u on u.id=d.user_id
     """+BADGES+"""
     where (cast(:after as uuid) is null or d.membership_id>cast(:after as uuid))
     order by d.membership_id limit :size
     """,paging(actor,after,limit),(r,i)->new Candidate(r.getObject("membership_id",UUID.class),identity(r,true)));
   return new Page<>(rows.stream().limit(limit).toList(),rows.size()>limit?rows.get(limit-1).recipientId():null);
 }
 @Transactional(readOnly=true)
 public Page<Friend> list(UUID actor,View view,UUID after,int limit){
   enabled(actor,false);
   String condition=switch(view){
     case FRIENDS->ACTIVE_PAIR;
     case INCOMING->LIVE_PENDING+" and "+UNBLOCKED+" and p.requested_by<>:actor";
     case OUTGOING->LIVE_PENDING+" and "+UNBLOCKED+" and p.requested_by=:actor";
     case BLOCKED->"((p.low_id=:actor and p.low_blocked) or (p.high_id=:actor and p.high_blocked))";
   };
   var rows=jdbc.query("select p.id,p.state_at,"+IDENTITY+" from friendship_pair p join \"user\" u on u.id="+PEER+
     " join user_statistics stats on stats.user_id=u.id and stats.consecutive_failed_login_attempts<10 "+BADGES+
     " where "+PARTY+" and "+condition+" and (cast(:after as uuid) is null or p.id>cast(:after as uuid)) order by p.id limit :size",
     paging(actor,after,limit),(r,i)->new Friend(r.getObject("id",UUID.class),identity(r,view==View.FRIENDS),r.getObject("state_at",OffsetDateTime.class)));
   return new Page<>(rows.stream().limit(limit).toList(),rows.size()>limit?rows.get(limit-1).friendshipId():null);
 }
 private List<Scope> scopes(UUID actor,UUID handle){
   return jdbc.query(ELIGIBLE+" select * from eligible where membership_id=:handle limit 2",
     Map.of("actor",actor,"handle",handle,"tvEnabled",tvEnabled),
     (r,i)->new Scope(r.getObject("user_id",UUID.class),r.getObject("membership_id",UUID.class),r.getObject("scope_id",UUID.class),r.getBoolean("tv")));
 }
 public Requested request(UUID actor,UUID handle){
   var rows=scopes(actor,handle);if(rows.size()!=1)throw fail(NOT_FOUND);
   var scope=rows.getFirst();
   // Collection locks precede account/pair locks, consistent with existing membership mutations.
   if(jdbc.queryForList("select id from "+(scope.tv()?"tv_collection":"ranking")+" where id=:scope for share",
       Map.of("scope",scope.collection()),UUID.class).isEmpty())throw fail(NOT_FOUND);
   if(scopes(actor,handle).stream().noneMatch(scope::equals))throw fail(NOT_FOUND);
   return requestAccount(actor,scope.target());
 }
 // Internal target-account path; never directly exposed as an HTTP account-ID input.
 public Requested requestAccount(UUID actor,UUID target){
   if(actor.equals(target))throw fail(NOT_FOUND);
   enabled(actor,true);enabled(target,false);
   var pair=pair(actor,target,true);
   if(pair.isEmpty()){
     jdbc.update("""
       insert into friendship_pair(id,low_id,high_id,state,state_at) values(:id,:low,:high,'NONE',clock_timestamp())
       on conflict(low_id,high_id) do nothing
       """,Map.of("id",UUID.randomUUID(),"low",low(actor,target),"high",high(actor,target)));
   }
   var current=pair(actor,target,true).orElseThrow(()->fail(NOT_FOUND));
   if(current.blocked())throw fail(NOT_FOUND);
   var now=now();
   if(current.state().equals("ACCEPTED"))throw fail(INVALID_TRANSITION);
   if(current.state().equals("PENDING")&&current.requestedAt().plusDays(30).isAfter(now)){
     if(current.requestedBy().equals(actor))return new Requested(current.id(),false);
     throw fail(INCOMING_PENDING);
   }
   if((current.retryAfter()!=null&&current.retryAfter().isAfter(now))||
      (current.state().equals("PENDING")&&current.requestedAt().plusDays(37).isAfter(now)))throw fail(COOLDOWN);
   long day=jdbc.queryForObject("""
     select count(*) from friendship_request_event where requester_id=:actor
       and requested_at>=date_trunc('day',clock_timestamp() at time zone 'UTC') at time zone 'UTC'
     """,Map.of("actor",actor),Long.class);
   if(day>=10)throw fail(RATE_LIMIT);
   long pending=jdbc.queryForObject("select count(*) from friendship_pair p where p.requested_by=:actor and "+LIVE_PENDING,
     Map.of("actor",actor),Long.class);
   if(pending>=20)throw fail(PENDING_LIMIT);
   var args=Map.of("id",current.id(),"actor",actor,"event",UUID.randomUUID(),"now",now);
   jdbc.update("""
     update friendship_pair set state='PENDING',requested_by=:actor,requested_at=:now,state_at=:now,
       retry_after=null,last_action=null,last_actor=null where id=:id
     """,args);
   jdbc.update("insert into friendship_request_event(id,pair_id,requester_id,requested_at) values(:event,:id,:actor,:now)",args);
   return new Requested(current.id(),true);
 }
 public void act(UUID actor,UUID id,Action action){
   enabled(actor,false);var p=scoped(actor,id);
   if(action==Action.BLOCK){
     if(p.ownBlock(actor))return;
     var field=p.low().equals(actor)?"low_blocked":"high_blocked";
     jdbc.update("update friendship_pair set "+field+"=true,state='NONE',requested_by=null,requested_at=null,state_at=clock_timestamp(),retry_after=null,last_action='BLOCK',last_actor=:actor where id=:id",
       Map.of("id",id,"actor",actor));return;
   }
   if(action==Action.UNBLOCK){
     if(!p.ownBlock(actor)){if(p.replay(actor,action))return;throw fail(NOT_FOUND);}
     var field=p.low().equals(actor)?"low_blocked":"high_blocked";
     jdbc.update("update friendship_pair set "+field+"=false,state_at=clock_timestamp(),retry_after=clock_timestamp()+interval '7 days',last_action='UNBLOCK',last_actor=:actor where id=:id",
       Map.of("id",id,"actor",actor));return;
   }
   if(p.blocked())throw fail(NOT_FOUND);
   if(p.replay(actor,action))return;
   boolean pending=p.state().equals("PENDING")&&p.requestedAt().plusDays(30).isAfter(now());
   boolean byRequester=actor.equals(p.requestedBy());
   boolean valid=switch(action){
     case ACCEPT,DECLINE->pending&&!byRequester;
     case REMOVE->p.state().equals("ACCEPTED")||(pending&&byRequester);
     default->false;
   };
   if(!valid)throw fail(INVALID_TRANSITION);
   if(action==Action.ACCEPT){
     enabled(p.other(actor),false);
     jdbc.update("update friendship_pair set state='ACCEPTED',state_at=clock_timestamp(),retry_after=null,last_action='ACCEPT',last_actor=:actor where id=:id",Map.of("id",id,"actor",actor));
   }else{
     jdbc.update("""
       update friendship_pair set state='NONE',requested_by=null,requested_at=null,state_at=clock_timestamp(),
       retry_after=clock_timestamp()+interval '7 days',last_action=:action,last_actor=:actor where id=:id
       """,Map.of("id",id,"actor",actor,"action",action.name()));
   }
 }
 /** Existing accepted friend identity, shared with recommendations. Lock blocks/removals through its transaction. */
 public UUID acceptedTarget(UUID actor,UUID selector,boolean byFriendshipId,boolean send){
   enabled(actor,send);
   Pair p=byFriendshipId?scoped(actor,selector):pair(actor,selector,true).orElseThrow(()->fail(NOT_FOUND));
   if(!p.participant(actor)||p.blocked()||!p.state().equals("ACCEPTED"))throw fail(NOT_FOUND);
   UUID target=p.other(actor);enabled(target,false);return target;
 }
}
