package com.moviemux.media.cover;

import com.moviemux.avatar.domain.AvatarFailure;
import static com.moviemux.avatar.domain.AvatarFailure.Reason.*;
import com.moviemux.ranking.domain.model.RankingShareToken;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class CoverJournal {
 private final NamedParameterJdbcTemplate jdbc;
 public CoverJournal(NamedParameterJdbcTemplate jdbc){this.jdbc=jdbc;}
 public record Access(UUID version,boolean editable){}
 private String table(CoverKind kind){return kind==CoverKind.COLLECTION?"collection_cover":"watchlist_cover";}
 private String key(CoverKind kind){return kind==CoverKind.COLLECTION?"ranking_id":"wishlist_id";}
 private Map<String,?> scope(UUID actor,UUID resource){return Map.of("actor",actor,"resource",resource);}
 private void lockResource(CoverKind kind,UUID resource){
  String table=kind==CoverKind.COLLECTION?"ranking":"user_wishlist";
  if(jdbc.queryForList("select id from "+table+" where id=:resource for update",Map.of("resource",resource),UUID.class).isEmpty())
   throw new AvatarFailure(NOT_FOUND);
 }
 private Access accountAccess(CoverKind kind,UUID actor,UUID resource,boolean lock){
  if(lock)lockResource(kind,resource);
  String sql=kind==CoverKind.COLLECTION?"""
   select c.version, (r.archived_at is null and (r.owner_user_id=:actor or
    exists(select 1 from ranking_membership_grant g where g.ranking_id=r.id and g.user_id=:actor and g.capability='EDIT_COVER'))) as editable
   from ranking r join ranking_membership m on m.ranking_id=r.id and m.user_id=:actor and m.active
   join user_statistics st on st.user_id=:actor and st.consecutive_failed_login_attempts<10
   left join collection_cover c on c.ranking_id=r.id
   where r.id=:resource and (r.owner_user_id=:actor or exists(select 1 from ranking_membership_grant g
      where g.ranking_id=r.id and g.user_id=:actor and g.capability='READ'))
   """:"""
   select c.version,(w.user_id=:actor) as editable from user_wishlist w
    join user_statistics st on st.user_id=:actor and st.consecutive_failed_login_attempts<10
    left join watchlist_cover c on c.wishlist_id=w.id
    where w.id=:resource and (w.user_id=:actor or w.shareable)
   """;
  return jdbc.query(sql,scope(actor,resource),(r,i)->new Access(r.getObject("version",UUID.class),r.getBoolean("editable")))
   .stream().findFirst().orElseThrow(()->new AvatarFailure(NOT_FOUND));
 }
 @Transactional(readOnly=true)
 public Access access(CoverKind kind,UUID actor,UUID resource){return accountAccess(kind,actor,resource,false);}
 @Transactional(readOnly=true)
 public Access publicAccess(UUID resource,String token){
  if(token==null){
   return jdbc.query("""
    select c.version,false as editable from ranking r left join collection_cover c on c.ranking_id=r.id
    where r.id=:resource and r.visibility='PUBLIC' and r.archived_at is null
    """,Map.of("resource",resource),(r,i)->new Access(r.getObject("version",UUID.class),false))
     .stream().findFirst().orElseThrow(()->new AvatarFailure(NOT_FOUND));
  }
  if(!RankingShareToken.valid(token))throw new AvatarFailure(NOT_FOUND);
  return jdbc.query("""
   select c.version,false as editable from ranking r join ranking_share_token t on t.ranking_id=r.id
    left join collection_cover c on c.ranking_id=r.id
   where t.token_digest=:digest and r.visibility='UNLISTED' and r.archived_at is null
   """,Map.of("digest",RankingShareToken.digest(token)),(r,i)->new Access(r.getObject("version",UUID.class),false))
    .stream().findFirst().orElseThrow(()->new AvatarFailure(NOT_FOUND));
 }
 private void editable(CoverKind kind,UUID actor,UUID resource,boolean lock){
  if(!accountAccess(kind,actor,resource,lock).editable())throw new AvatarFailure(NOT_FOUND);
 }
 @Transactional
 public void consume(CoverKind kind,UUID actor,UUID resource){
  editable(kind,actor,resource,false);
  if(jdbc.queryForList("""
    insert into resource_cover_upload_day(account_id,upload_day,attempts)
     values(:actor,(clock_timestamp() at time zone 'UTC')::date,1)
    on conflict(account_id) do update set upload_day=excluded.upload_day,
    attempts=case when resource_cover_upload_day.upload_day=excluded.upload_day then resource_cover_upload_day.attempts+1 else 1 end
    where resource_cover_upload_day.upload_day<>excluded.upload_day or resource_cover_upload_day.attempts<10 returning attempts
    """,Map.of("actor",actor),Integer.class).isEmpty())throw new AvatarFailure(RATE_LIMIT);
 }
 @Transactional
 public UUID stage(CoverKind kind,UUID actor,UUID resource){
  editable(kind,actor,resource,false);UUID version=UUID.randomUUID();
  jdbc.update("""
   insert into resource_cover_object(version,resource_kind,resource_id,actor_id,staged_at,next_attempt_at)
    values(:version,:kind,:resource,:actor,clock_timestamp(),clock_timestamp()+interval '15 minutes')
   """,Map.of("version",version,"kind",kind.name(),"resource",resource,"actor",actor));return version;
 }
 @Transactional
 public void activate(CoverKind kind,UUID actor,UUID resource,UUID version){
  editable(kind,actor,resource,true);
  var p=Map.of("version",version,"kind",kind.name(),"resource",resource,"actor",actor);
  if(jdbc.queryForList("""
   select version from resource_cover_object where version=:version and resource_kind=:kind and resource_id=:resource and actor_id=:actor
   and staged_at>clock_timestamp()-interval '15 minutes' for update
   """,p,UUID.class).isEmpty())throw new AvatarFailure(UNAVAILABLE);
  jdbc.update("insert into "+table(kind)+"("+key(kind)+",version,updated_at) values(:resource,:version,clock_timestamp())"+
   " on conflict("+key(kind)+") do update set version=excluded.version,updated_at=excluded.updated_at",p);
 }
 @Transactional
 public void remove(CoverKind kind,UUID actor,UUID resource){
  editable(kind,actor,resource,true);
  jdbc.update("delete from "+table(kind)+" where "+key(kind)+"=:resource",Map.of("resource",resource));
 }
 private record Orphan(CoverKind kind,UUID version){}
 @Transactional
 public boolean cleanupOne(CoverStorage storage){
  var candidates=jdbc.query("""
   select o.resource_kind,o.version from resource_cover_object o
   where o.next_attempt_at<=clock_timestamp() and o.staged_at<=clock_timestamp()-interval '15 minutes'
    and not exists(select 1 from collection_cover p where p.version=o.version)
    and not exists(select 1 from watchlist_cover p where p.version=o.version)
   order by o.next_attempt_at,o.staged_at,o.version limit 1 for update of o skip locked
   """,Map.of(),(r,i)->new Orphan(CoverKind.valueOf(r.getString("resource_kind")),r.getObject("version",UUID.class)));
  if(candidates.isEmpty())return false;var orphan=candidates.getFirst();
  try{storage.delete(orphan.kind(),orphan.version());
   jdbc.update("delete from resource_cover_object where version=:version",Map.of("version",orphan.version()));}
  catch(AvatarFailure e){jdbc.update("update resource_cover_object set next_attempt_at=clock_timestamp()+interval '5 minutes' where version=:version",Map.of("version",orphan.version()));}
  return true;
 }
}
