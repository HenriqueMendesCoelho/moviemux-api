package com.moviemux.avatar.adapter.repository.postgres;

import com.moviemux.avatar.domain.AvatarFailure;
import static com.moviemux.avatar.domain.AvatarFailure.Reason.*;
import com.moviemux.avatar.domain.AvatarStorage;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class AvatarJournal {
 private final NamedParameterJdbcTemplate jdbc;
 private final boolean tvEnabled;
 public AvatarJournal(NamedParameterJdbcTemplate jdbc,@Value("${tv.enabled:false}") boolean tvEnabled){this.jdbc=jdbc;this.tvEnabled=tvEnabled;}
 private static AvatarFailure fail(AvatarFailure.Reason r){return new AvatarFailure(r);}
 private void enabled(UUID actor,boolean lock){
   if(jdbc.queryForList("select user_id from user_statistics where user_id=:actor and consecutive_failed_login_attempts<10"+
       (lock?" for update":""),Map.of("actor",actor),UUID.class).isEmpty())throw fail(NOT_FOUND);
 }
 @Transactional(readOnly=true)
 public UUID current(UUID actor){
   enabled(actor,false);
   return jdbc.queryForList("select version from user_profile_avatar where account_id=:actor",Map.of("actor",actor),UUID.class)
       .stream().findFirst().orElse(null);
 }
 @Transactional
 public void consume(UUID actor){
   enabled(actor,false);
   var attempts=jdbc.queryForList("""
     insert into profile_avatar_upload_day(account_id,upload_day,attempts)
     values(:actor,(clock_timestamp() at time zone 'UTC')::date,1)
     on conflict(account_id) do update set upload_day=excluded.upload_day,
       attempts=case when profile_avatar_upload_day.upload_day=excluded.upload_day then profile_avatar_upload_day.attempts+1 else 1 end
     where profile_avatar_upload_day.upload_day<>excluded.upload_day or profile_avatar_upload_day.attempts<10
     returning attempts
     """,Map.of("actor",actor),Integer.class);
   if(attempts.isEmpty())throw fail(RATE_LIMIT);
 }
 @Transactional
 public UUID stage(UUID actor){
   enabled(actor,false);
   UUID version=UUID.randomUUID();
   jdbc.update("""
     insert into profile_avatar_object(version,owner_id,staged_at,next_attempt_at)
     values(:version,:actor,clock_timestamp(),clock_timestamp()+interval '15 minutes')
     """,Map.of("actor",actor,"version",version));
   return version;
 }
 @Transactional
 public UUID activate(UUID actor,UUID version){
   enabled(actor,true);
   var p=Map.of("actor",actor,"version",version);
   if(jdbc.queryForList("""
     select version from profile_avatar_object where version=:version and owner_id=:actor and not active
       and staged_at>clock_timestamp()-interval '15 minutes' for update
     """,p,UUID.class).isEmpty())throw fail(UNAVAILABLE);
   // No object is removed on this path: the previous pointer remains until commit.
   jdbc.update("""
     insert into user_profile_avatar(account_id,version,updated_at) values(:actor,:version,clock_timestamp())
     on conflict(account_id) do update set version=excluded.version,updated_at=excluded.updated_at
     """,p);
   jdbc.update("update profile_avatar_object set active=true where version=:version",p);
   return version;
 }
 @Transactional
 public void remove(UUID actor){
   enabled(actor,true);
   jdbc.update("delete from user_profile_avatar where account_id=:actor",Map.of("actor",actor));
 }
 @Transactional(readOnly=true)
 public boolean visible(UUID actor,UUID version){
   return Boolean.TRUE.equals(jdbc.queryForObject("""
     with target as (
       select a.account_id,u.name from user_profile_avatar a
       join "user" u on u.id=a.account_id
       join user_statistics target_stats on target_stats.user_id=a.account_id and target_stats.consecutive_failed_login_attempts<10
       where a.version=:version
     ), film_scope as (
       select r.id,r.owner_user_id,r.archived_at from ranking r
       join ranking_membership m on m.ranking_id=r.id and m.user_id=:actor and m.active
       where r.owner_user_id=:actor or exists(select 1 from ranking_membership_grant g
          where g.ranking_id=r.id and g.user_id=:actor and g.capability='READ')
     ), tv_scope as (
       select r.id,r.owner_user_id from tv_collection r
       join tv_collection_membership m on m.collection_id=r.id and m.user_id=:actor and m.active
       where :tvEnabled and (r.owner_user_id=:actor or exists(select 1 from tv_collection_grant g
          where g.collection_id=r.id and g.user_id=:actor and g.capability='READ'))
     )
     select exists(select 1 from target t
       join user_statistics actor_stats on actor_stats.user_id=:actor and actor_stats.consecutive_failed_login_attempts<10
       where t.account_id=:actor or (
         position('@' in t.name)=0 and btrim(t.name)<>'' and t.name !~ '[[:cntrl:]]'
         and not exists(select 1 from friendship_pair p
           where p.low_id=least(:actor,t.account_id) and p.high_id=greatest(:actor,t.account_id)
             and (p.low_blocked or p.high_blocked))
         and (
           exists(select 1 from user_roles ar where ar.user_id=:actor and ar.roles=1)
           or exists(select 1 from friendship_pair p where p.low_id=least(:actor,t.account_id)
                 and p.high_id=greatest(:actor,t.account_id) and p.state='ACCEPTED')
           or exists(select 1 from user_wishlist w join user_wishlist_follow f on f.wishlist_id=w.id
                 where w.user_id=:actor and w.shareable and f.follower_id=t.account_id)
           or exists(select 1 from recommendation_message msg where
                 (msg.sender_id=:actor and msg.recipient_id=t.account_id) or (msg.recipient_id=:actor and msg.sender_id=t.account_id))
           or exists(select 1 from film_scope r join ranking_membership peer
                 on peer.ranking_id=r.id and peer.user_id=t.account_id and peer.active
                 where r.archived_at is null and (r.owner_user_id=:actor or r.owner_user_id=t.account_id
                   or exists(select 1 from ranking_membership_grant g where g.ranking_id=r.id and g.user_id=t.account_id and g.capability='READ')))
           or exists(select 1 from film_scope r join ranking_author_identity ai on ai.ranking_id=r.id and ai.account_id=t.account_id
                 join ranking_movie_entry e on e.ranking_id=r.id and e.added_by_author_id=ai.author_id and e.removed_at is null)
           or exists(select 1 from film_scope r join ranking_author_identity ai on ai.ranking_id=r.id and ai.account_id=t.account_id
                 join ranking_movie_rating n on n.ranking_id=r.id and n.author_id=ai.author_id
                 join ranking_movie_round rd on rd.ranking_id=r.id and rd.round_id=n.round_id and rd.revealed is true
                 join ranking_movie_entry e on e.ranking_id=r.id and e.entry_id=rd.entry_id and e.removed_at is null)
           or exists(select 1 from film_scope r join ranking_admission_request a on a.ranking_id=r.id and a.applicant_user_id=t.account_id
                 where r.owner_user_id=:actor and r.archived_at is null)
           or exists(select 1 from tv_scope r join tv_collection_membership peer
                 on peer.collection_id=r.id and peer.user_id=t.account_id and peer.active
                 where r.owner_user_id=:actor or r.owner_user_id=t.account_id or exists(
                   select 1 from tv_collection_grant g where g.collection_id=r.id and g.user_id=t.account_id and g.capability='READ'))
           or exists(select 1 from tv_scope r join tv_collection_entry e on e.collection_id=r.id and e.creator_user_id=t.account_id)
           or exists(select 1 from tv_scope r join tv_episode_rating n on n.collection_id=r.id and n.user_id=t.account_id
                 join tv_episode_disclosure d on d.collection_id=r.id and d.entry_id=n.entry_id and d.episode_id=n.episode_id and d.revealed)
           or exists(select 1 from tv_scope r join tv_season_rating n on n.collection_id=r.id and n.user_id=t.account_id
                 join tv_season_disclosure d on d.collection_id=r.id and d.entry_id=n.entry_id and d.season_id=n.season_id and d.revealed)
           or exists(select 1 from tv_scope r join tv_series_rating n on n.collection_id=r.id and n.user_id=t.account_id
                 join tv_series_disclosure d on d.collection_id=r.id and d.entry_id=n.entry_id and d.revealed)
         )
       )
     )
     """,Map.of("actor",actor,"version",version,"tvEnabled",tvEnabled),Boolean.class));
 }
 /** One bounded orphan attempt; row lock prevents concurrent cleanup/activation races. */
 @Transactional
 public boolean cleanupOne(AvatarStorage storage){
   var candidates=jdbc.queryForList("""
     select o.version from profile_avatar_object o
     where o.next_attempt_at<=clock_timestamp() and o.staged_at<=clock_timestamp()-interval '15 minutes'
       and not exists(select 1 from user_profile_avatar p where p.version=o.version)
     order by o.next_attempt_at,o.staged_at,o.version limit 1 for update of o skip locked
     """,Map.of(),UUID.class);
   if(candidates.isEmpty())return false;
   UUID version=candidates.getFirst();
   try{storage.delete(version);jdbc.update("delete from profile_avatar_object where version=:version",Map.of("version",version));}
   catch(AvatarFailure unavailable){
     jdbc.update("update profile_avatar_object set next_attempt_at=clock_timestamp()+interval '5 minutes' where version=:version",Map.of("version",version));
   }
   return true;
 }
}
