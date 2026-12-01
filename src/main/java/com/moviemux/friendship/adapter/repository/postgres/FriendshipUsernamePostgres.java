package com.moviemux.friendship.adapter.repository.postgres;

import com.moviemux.friendship.domain.FriendshipFailure;
import static com.moviemux.friendship.domain.FriendshipFailure.Reason.*;
import com.moviemux.friendship.domain.FriendshipUsername;
import com.moviemux.friendship.domain.FriendshipView.*;
import com.moviemux.progression.domain.model.DisplayProgressionBadge;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Repository
public class FriendshipUsernamePostgres {
 private final NamedParameterJdbcTemplate jdbc;
 private final FriendshipUsernameLookupQuota quota;
 private final FriendshipPostgres friendships;
 private final TransactionTemplate transaction;
 public FriendshipUsernamePostgres(NamedParameterJdbcTemplate jdbc,FriendshipUsernameLookupQuota quota,FriendshipPostgres friendships,PlatformTransactionManager tx){
   this.jdbc=jdbc;this.quota=quota;this.friendships=friendships;this.transaction=new TransactionTemplate(tx);
 }
 public record Self(String username,OffsetDateTime canChangeAt){}
 public record Lookup(String username,Identity identity){}
 private record Target(UUID account,String username,Identity identity){}
 private void enabled(UUID actor,boolean lock){
   if(jdbc.queryForList("select user_id from user_statistics where user_id=:actor and consecutive_failed_login_attempts<10"+
      (lock?" for update":""),Map.of("actor",actor),UUID.class).isEmpty())throw fail(NOT_FOUND);
 }
 private static FriendshipFailure fail(FriendshipFailure.Reason reason){return new FriendshipFailure(reason);}
 private OffsetDateTime now(){return jdbc.queryForObject("select clock_timestamp()",Map.of(),OffsetDateTime.class);}
 private Self current(UUID actor){
   return jdbc.query("""
     select username,selected_at+interval '30 days' as can_change_at from friendship_username
     where account_id=:actor and current_handle
     """,Map.of("actor",actor),(r,i)->new Self(r.getString("username"),r.getObject("can_change_at",OffsetDateTime.class)))
     .stream().findFirst().orElse(new Self(null,null));
 }
 @Transactional(readOnly=true)
 public Self self(UUID actor){enabled(actor,false);return current(actor);}
 @Transactional
 public Self set(UUID actor,String raw){
   String username=FriendshipUsername.normalize(raw);enabled(actor,true);
   var old=current(actor);var now=now();
   if(username.equals(old.username()))return old;
   if(old.canChangeAt()!=null&&old.canChangeAt().isAfter(now))throw fail(USERNAME_COOLDOWN);
   // Old current row is only retired inside this transaction; failed collision rolls back the retirement.
   if(old.username()!=null)jdbc.update("""
     update friendship_username set current_handle=false,reserved_until=:expiry
     where account_id=:actor and current_handle
     """,Map.of("actor",actor,"expiry",now.plusDays(30)));
   var claimed=jdbc.queryForList("""
     insert into friendship_username(username,account_id,current_handle,selected_at,reserved_until)
     values(:username,:actor,true,:now,null)
     on conflict(username) do update set account_id=excluded.account_id,current_handle=true,selected_at=excluded.selected_at,reserved_until=null
     where not friendship_username.current_handle and friendship_username.reserved_until<=:now
     returning username
     """,Map.of("username",username,"actor",actor,"now",now),String.class);
   if(claimed.isEmpty())throw fail(USERNAME_UNAVAILABLE);
   return current(actor);
 }
 private static Identity identity(ResultSet r)throws SQLException{
   String name=r.getString("display_name");
   var badge=DisplayProgressionBadge.project(name,r.getBigDecimal("badge_xp"),r.getBoolean("badge_legacy"));
   if(badge==null||name.codePoints().anyMatch(Character::isISOControl))return new Identity("MovieMux",null);
   return new Identity(name,badge);
 }
 private Target target(UUID actor,String username,boolean lock){
   return jdbc.query("""
     select h.account_id,h.username,u.name display_name,xp.xp_units badge_xp,coalesce(lb.granted,false) badge_legacy
     from friendship_username h join "user" u on u.id=h.account_id
     join user_statistics stats on stats.user_id=u.id and stats.consecutive_failed_login_attempts<10
     left join progression_account xp on xp.account_id=u.id
     left join progression_legacy_badge lb on lb.account_id=u.id
     where h.username=:username and h.current_handle and h.account_id<>:actor
       and not exists(select 1 from friendship_pair p
         where p.low_id=least(:actor,h.account_id) and p.high_id=greatest(:actor,h.account_id)
           and (p.low_blocked or p.high_blocked))
     """+(lock?" for share of h":""),Map.of("actor",actor,"username",username),
     (r,i)->new Target(r.getObject("account_id",UUID.class),r.getString("username"),identity(r)))
     .stream().findFirst().orElseThrow(()->fail(NOT_FOUND));
 }
 public Lookup lookup(UUID actor,String raw){
   String username=FriendshipUsername.normalize(raw);quota.consume(actor);
   var target=target(actor,username,false);return new Lookup(target.username(),target.identity());
 }
 public Requested request(UUID actor,String raw){
   String username=FriendshipUsername.normalize(raw);quota.consume(actor);
   // Lock the requesting account before the destination reservation to keep ordering with friendship requests.
   return Objects.requireNonNull(transaction.execute(status->{
     enabled(actor,true);
     var target=target(actor,username,true);
     return friendships.requestAccount(actor,target.account());
   }));
 }
}
