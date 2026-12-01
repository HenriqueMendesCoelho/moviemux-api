package com.moviemux.recommendations.adapter.repository.postgres;

import com.moviemux.progression.domain.model.DisplayProgressionBadge;
import com.moviemux.recommendations.adapter.realtime.RecommendationRealtimeInvalidations;
import com.moviemux.recommendations.domain.exception.RecommendationFailure;
import static com.moviemux.recommendations.domain.exception.RecommendationFailure.Reason.*;
import com.moviemux.recommendations.domain.model.RecommendationView.*;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class RecommendationPostgres {
 private final NamedParameterJdbcTemplate jdbc;
 private final RecommendationRealtimeInvalidations realtime;
 public RecommendationPostgres(NamedParameterJdbcTemplate jdbc,RecommendationRealtimeInvalidations realtime){this.jdbc=jdbc;this.realtime=realtime;}
 // Only existing active READ relationships. No ranking names, entries or votes ever queried.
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
   where (r.owner_user_id=:actor or exists(select 1 from tv_collection_grant g where g.collection_id=r.id and g.user_id=:actor and g.capability='READ'))
   and (r.owner_user_id=peer.user_id or exists(select 1 from tv_collection_grant g where g.collection_id=r.id and g.user_id=peer.user_id and g.capability='READ'))
 )
 """;
 private static final String IDENTITY="u.name display_name,xp.xp_units badge_xp,coalesce(lb.granted,false) badge_legacy ";
 private static final String BADGE_JOINS="""
 left join progression_account xp on xp.account_id=u.id
 left join progression_legacy_badge lb on lb.account_id=u.id
 """;
 private static final String ITEMS="""
 select m.*,case when m.recipient_id=:actor then 'INCOMING' else 'OUTGOING' end direction,
 case when m.recipient_id=:actor then m.recipient_read_at is null
      else m.response is not null and m.sender_read_at is null end unread,
 """+IDENTITY+"""
 from recommendation_message m join "user" u on u.id=case when m.recipient_id=:actor then m.sender_id else m.recipient_id end
 """+BADGE_JOINS;
 private void enabled(UUID actor,boolean lock){
   if(jdbc.queryForList("select user_id from user_statistics where user_id=:actor and consecutive_failed_login_attempts<10"+
       (lock?" for update":""),Map.of("actor",actor),UUID.class).isEmpty())throw new RecommendationFailure(NOT_FOUND);
 }
 private record Scope(UUID user,UUID membership,UUID collection,boolean tv){}
 private List<Scope> scopes(UUID actor,UUID selector,boolean byHandle){
   return jdbc.query(ELIGIBLE+" select * from eligible where "+(byHandle?"membership_id":"user_id")+"=:selector order by membership_id,tv limit 2",
       Map.of("actor",actor,"selector",selector),(r,n)->new Scope(r.getObject("user_id",UUID.class),
       r.getObject("membership_id",UUID.class),r.getObject("scope_id",UUID.class),r.getBoolean("tv")));
 }
 private Scope lockScope(UUID actor,UUID selector,boolean byHandle,boolean send){
   var candidates=scopes(actor,selector,byHandle);
   if(candidates.isEmpty() || byHandle&&candidates.size()!=1)throw new RecommendationFailure(NOT_FOUND);
   var scope=candidates.getFirst();
   // Existing film/TV grant and participation mutations lock the collection before account state.
   if(jdbc.queryForList("select id from "+(scope.tv()?"tv_collection":"ranking")+" where id=:scope for share",
      Map.of("scope",scope.collection()),UUID.class).isEmpty())throw new RecommendationFailure(NOT_FOUND);
   enabled(actor,send);
   if(scopes(actor,scope.membership(),true).stream().noneMatch(scope::equals))
       throw new RecommendationFailure(NOT_FOUND);
   return scope;
 }
 @Transactional(readOnly=true)
 public Page<Recipient> recipients(UUID actor,UUID after,int limit){
   enabled(actor,false);
   var p=new MapSqlParameterSource().addValue("actor",actor).addValue("after",after).addValue("size",limit+1);
   var values=jdbc.query(ELIGIBLE+"""
     , dedup as (select distinct on(user_id) user_id,membership_id,tv from eligible order by user_id,membership_id,tv)
     select d.membership_id,
     """+IDENTITY+"""
     from dedup d join "user" u on u.id=d.user_id
     """+BADGE_JOINS+"""
     where (cast(:after as uuid) is null or d.membership_id>cast(:after as uuid))
     order by d.membership_id limit :size
     """,p,(rs,n)->new Recipient(rs.getObject("membership_id",UUID.class),identity(rs)));
   return new Page<>(values.subList(0,Math.min(limit,values.size())),values.size()>limit?values.get(limit-1).recipientId():null);
 }
 @Transactional(readOnly=true)
 public Page<Item> list(UUID actor,Direction direction,UUID after,int limit){
   enabled(actor,false);
   String participant=direction==Direction.INCOMING?"recipient_id":"sender_id";
   var p=new MapSqlParameterSource().addValue("actor",actor).addValue("after",after).addValue("size",limit+1);
   var values=jdbc.query(ITEMS+" where m."+participant+"=:actor and (cast(:after as uuid) is null or "+
     "(m.created_at,m.id)<(select created_at,id from recommendation_message where "+participant+"=:actor and id=cast(:after as uuid)))"+
     " order by m.created_at desc,m.id desc limit :size",p,(r,n)->item(r));
   return new Page<>(values.subList(0,Math.min(limit,values.size())),values.size()>limit?values.get(limit-1).recommendationId():null);
 }
 @Transactional(readOnly=true)
 public long unread(UUID actor){
   enabled(actor,false);
   return jdbc.queryForObject("""
     select count(*) from recommendation_message
     where (recipient_id=:actor and recipient_read_at is null)
        or (sender_id=:actor and response is not null and sender_read_at is null)
     """,Map.of("actor",actor),Long.class);
 }
 public Item send(UUID actor,UUID recipient,Card card){
   var target=lockScope(actor,recipient,true,true).user();
   var args=Map.of("actor",actor,"target",target);
   var counts=jdbc.queryForMap("""
     select count(*) total,count(*) filter(where recipient_id=:target) per_recipient
     from recommendation_message where sender_id=:actor
     and created_at>=date_trunc('day',clock_timestamp() at time zone 'UTC') at time zone 'UTC'
     """,args);
   if(((Number)counts.get("total")).longValue()>=20 || ((Number)counts.get("per_recipient")).longValue()>=5)
     throw new RecommendationFailure(RATE_LIMIT);
   UUID id=UUID.randomUUID();
   jdbc.update("""
     insert into recommendation_message(id,sender_id,recipient_id,media_type,tmdb_id,title,poster_path,message)
     values(:id,:actor,:target,:media,:tmdb,:title,:poster,:message)
     """,new MapSqlParameterSource().addValue("id",id).addValue("actor",actor).addValue("target",target)
       .addValue("media",card.mediaType().name()).addValue("tmdb",card.tmdbId()).addValue("title",card.title())
       .addValue("poster",card.posterPath()).addValue("message",card.message()));
   var result=find(actor,id);
   realtime.changed(actor,target);
   return result;
 }
 public void read(UUID actor,UUID id){
   enabled(actor,false);
   int changed=jdbc.update("""
     update recommendation_message set
       recipient_read_at=case when recipient_id=:actor then coalesce(recipient_read_at,clock_timestamp()) else recipient_read_at end,
       sender_read_at=case when sender_id=:actor and response is not null then coalesce(sender_read_at,clock_timestamp()) else sender_read_at end
     where id=:id and ((recipient_id=:actor and recipient_read_at is null) or
       (sender_id=:actor and response is not null and sender_read_at is null))
     """,Map.of("actor",actor,"id",id));
   if(changed==1){realtime.changed(actor);return;}
   // Preserve successful idempotent read of an existing own item, not an unauthorized/missing one.
   if(!Boolean.TRUE.equals(jdbc.queryForObject("""
     select exists(select 1 from recommendation_message where id=:id and (sender_id=:actor or recipient_id=:actor))
     """,Map.of("actor",actor,"id",id),Boolean.class)))throw new RecommendationFailure(NOT_FOUND);
 }
 public Item respond(UUID actor,UUID id,String response){
   enabled(actor,false);
   var p=Map.of("actor",actor,"id",id);
   record Existing(UUID sender,String response){}
   var row=jdbc.query("""
     select sender_id,response from recommendation_message where id=:id and recipient_id=:actor for update
     """,p,(rs,n)->new Existing(rs.getObject("sender_id",UUID.class),rs.getString("response")))
     .stream().findFirst().orElseThrow(()->new RecommendationFailure(NOT_FOUND));
   if(row.response()!=null){
     if(!row.response().equals(response))throw new RecommendationFailure(ALREADY_RESPONDED);
     return find(actor,id);
   }
   lockScope(actor,row.sender(),false,false);
   if(jdbc.update("""
     update recommendation_message set response=:response,responded_at=clock_timestamp(),
       recipient_read_at=coalesce(recipient_read_at,clock_timestamp()) where id=:id and recipient_id=:actor
     """,Map.of("actor",actor,"id",id,"response",response))!=1)throw new RecommendationFailure(NOT_FOUND);
   var result=find(actor,id);
   realtime.changed(actor,row.sender());
   return result;
 }
 private Item find(UUID actor,UUID id){
   return jdbc.query(ITEMS+" where m.id=:id and (m.sender_id=:actor or m.recipient_id=:actor)",
       Map.of("actor",actor,"id",id),(r,n)->item(r)).stream().findFirst().orElseThrow(()->new RecommendationFailure(NOT_FOUND));
 }
 private static Identity identity(ResultSet r)throws SQLException{
   String name=r.getString("display_name");
   var badge=DisplayProgressionBadge.project(name,r.getBigDecimal("badge_xp"),r.getBoolean("badge_legacy"));
   if(badge==null || name.codePoints().anyMatch(Character::isISOControl))return new Identity("MovieMux",null);
   return new Identity(name,badge);
 }
 private static Item item(ResultSet r)throws SQLException{
   return new Item(r.getObject("id",UUID.class),Direction.valueOf(r.getString("direction")),identity(r),
     new Card(MediaType.valueOf(r.getString("media_type")),r.getInt("tmdb_id"),r.getString("title"),r.getString("poster_path"),r.getString("message")),
     r.getObject("created_at",OffsetDateTime.class),r.getBoolean("unread"),r.getString("response"),r.getObject("responded_at",OffsetDateTime.class));
 }
}
