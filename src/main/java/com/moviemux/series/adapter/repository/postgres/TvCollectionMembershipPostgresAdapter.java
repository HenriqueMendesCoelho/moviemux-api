package com.moviemux.series.adapter.repository.postgres;
import com.moviemux.progression.domain.model.DisplayProgressionBadge;
import com.moviemux.avatar.domain.AvatarPath;
import com.moviemux.avatar.domain.AvatarAvailability;

import com.moviemux.ranking.domain.repository.CollectionParticipationQuota;
import com.moviemux.series.domain.exception.TvCollectionDeniedException;
import com.moviemux.series.domain.model.TvCollections.*;
import com.moviemux.series.domain.repository.TvCollectionMembership;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class TvCollectionMembershipPostgresAdapter implements TvCollectionMembership {
  private final NamedParameterJdbcTemplate jdbc;
  private final AvatarAvailability avatarEnabled;
  private final TvCollectionAccess access;
  private final CollectionParticipationQuota quota;
  public TvCollectionMembershipPostgresAdapter(NamedParameterJdbcTemplate jdbc,TvCollectionAccess access,CollectionParticipationQuota quota,AvatarAvailability avatarEnabled){
    this.jdbc=jdbc;this.access=access;this.quota=quota;this.avatarEnabled=avatarEnabled;
  }
  @Override public Summary create(UUID actor,String name,Admission admission){
    access.enabled(actor);quota.requireCreate(actor);
    UUID collection=UUID.randomUUID();
    jdbc.update("""
      insert into tv_collection(id,owner_user_id,name,admission,created_at)
      values (:id,:actor,:name,:admission,clock_timestamp())
      """,Map.of("id",collection,"actor",actor,"name",name,"admission",admission.name()));
    addMembership(collection,actor,false);
    return summary(access.lock(collection),actor);
  }
  @Override public Page<Summary> list(UUID actor,UUID after,int limit){
    access.enabled(actor);
    var p=new MapSqlParameterSource().addValue("actor",actor).addValue("after",after).addValue("limit",limit+1);
    var rows=jdbc.query("""
      select c.id,c.owner_user_id,c.name,c.admission from tv_collection c
      join tv_collection_membership m on m.collection_id=c.id and m.user_id=:actor and m.active
      where (c.owner_user_id=:actor or exists(select 1 from tv_collection_grant g
        where g.collection_id=c.id and g.user_id=:actor and g.capability='READ'))
        and (cast(:after as uuid) is null or c.id>cast(:after as uuid))
      order by c.id limit :limit
      """,p,(r,i)->new TvCollectionAccess.Scope(r.getObject("id",UUID.class),r.getObject("owner_user_id",UUID.class),
        r.getString("name"),Admission.valueOf(r.getString("admission"))));
    // Reauthorize each bounded result against current row under lock; never trust a stale prior list.
    var items=rows.stream().limit(limit).map(s->summary(access.require(s.collection(),actor,Capability.READ),actor)).toList();
    return new Page<>(items,rows.size()>limit?items.getLast().collectionId():null);
  }
  @Override public Summary detail(UUID collection,UUID actor){
    return summary(access.require(collection,actor,Capability.READ),actor);
  }
  @Override public Summary setAdmission(UUID collection,UUID actor,Admission admission){
    var scope=access.owner(collection,actor);
    if(scope.admission()!=admission)jdbc.update("update tv_collection set admission=:admission where id=:collection",
      Map.of("admission",admission.name(),"collection",collection));
    return summary(access.lock(collection),actor);
  }
  @Override public AdmissionState admission(UUID collection,UUID actor){
    var scope=access.lock(collection);access.enabled(actor);
    var membership=access.membership(collection,actor);
    boolean active=membership.contains(true);
    if((!active&&scope.admission()!=Admission.OPEN)||(!membership.isEmpty()&&!active))throw new TvCollectionDeniedException();
    return new AdmissionState(scope.admission(),active?State.MEMBER:State.NONE);
  }
  @Override public void join(UUID collection,UUID actor){
    var scope=access.lock(collection);access.enabled(actor);
    if(scope.admission()!=Admission.OPEN)throw new TvCollectionDeniedException();
    var existing=access.membership(collection,actor);
    if(existing.contains(true))return;
    if(!existing.isEmpty())throw new TvCollectionDeniedException();
    quota.requireJoin(actor);addMembership(collection,actor,true);
  }
  @Override public void inviteEmail(UUID collection,UUID actor,String normalizedEmail){
    var scope=access.require(collection,actor,Capability.INVITE_MEMBER);
    if(scope.admission()!=Admission.INVITATION)throw new TvCollectionDeniedException();
    var candidates=jdbc.queryForList("select id from \"user\" where lower(email)=:email limit 2",Map.of("email",normalizedEmail),UUID.class);
    if(candidates.size()!=1)return;
    UUID target=candidates.getFirst();
    if(target.equals(actor)||!access.activeAccount(target)||!access.membership(collection,target).isEmpty())return;
    var current=jdbc.queryForList("select id from \"user\" where lower(email)=:email limit 2",Map.of("email",normalizedEmail),UUID.class);
    if(current.size()!=1||!target.equals(current.getFirst()))return;
    var scopeParams=Map.of("collection",collection,"target",target);
    jdbc.update("""
      update tv_collection_invitation set revoked_at=clock_timestamp()
      where collection_id=:collection and invitee_user_id=:target
        and consumed_at is null and revoked_at is null and expires_at<=clock_timestamp()
      """,scopeParams);
    jdbc.update("""
      insert into tv_collection_invitation(invitation_id,collection_id,issuer_user_id,invitee_user_id,issued_at,expires_at)
      select :id,:collection,:actor,:target,t,t+interval '168 hours' from (select clock_timestamp() t) x
      where not exists(select 1 from tv_collection_invitation where collection_id=:collection and invitee_user_id=:target
        and consumed_at is null and revoked_at is null)
      """,Map.of("id",UUID.randomUUID(),"collection",collection,"actor",actor,"target",target));
  }
  @Override public List<Invitation> incoming(UUID actor){
    access.enabled(actor);
    return jdbc.query("""
      select i.invitation_id,c.id,c.name,i.expires_at from tv_collection_invitation i
      join tv_collection c on c.id=i.collection_id and c.admission='INVITATION'
      join tv_collection_membership m on m.collection_id=c.id and m.user_id=i.issuer_user_id and m.active
      join user_statistics s on s.user_id=m.user_id and s.consecutive_failed_login_attempts<10
      where i.invitee_user_id=:actor and i.consumed_at is null and i.revoked_at is null and i.expires_at>clock_timestamp()
        and (c.owner_user_id=m.user_id or exists(select 1 from tv_collection_grant g where g.collection_id=c.id
          and g.user_id=m.user_id and g.capability='INVITE_MEMBER'))
        and not exists(select 1 from tv_collection_membership x where x.collection_id=c.id and x.user_id=:actor)
      order by i.expires_at,i.invitation_id limit 50
      """,Map.of("actor",actor),(r,i)->new Invitation(r.getObject("invitation_id",UUID.class),r.getObject("id",UUID.class),
      r.getString("name"),r.getObject("expires_at",OffsetDateTime.class)));
  }
  private record LockedInvite(UUID issuer,boolean consumed,boolean valid){}
  @Override public void accept(UUID collection,UUID invite,UUID actor){
    var scope=access.lock(collection);access.enabled(actor);
    var p=Map.of("collection",collection,"invite",invite,"actor",actor);
    var invitation=jdbc.query("""
      select issuer_user_id,consumed_at is not null as consumed,
        revoked_at is null and expires_at>clock_timestamp() as valid
      from tv_collection_invitation where collection_id=:collection and invitation_id=:invite and invitee_user_id=:actor for update
      """,p,(r,i)->new LockedInvite(r.getObject("issuer_user_id",UUID.class),r.getBoolean("consumed"),r.getBoolean("valid")))
      .stream().findFirst().orElseThrow(TvCollectionDeniedException::new);
    var existing=access.membership(collection,actor);
    if(invitation.consumed()&&existing.contains(true))return;
    if(scope.admission()!=Admission.INVITATION||invitation.consumed()||!invitation.valid()||!existing.isEmpty()
      ||!access.activeAccount(invitation.issuer())||!access.allowed(scope,invitation.issuer(),Capability.INVITE_MEMBER))throw new TvCollectionDeniedException();
    quota.requireJoin(actor);
    if(jdbc.update("""
      update tv_collection_invitation set consumed_at=clock_timestamp() where collection_id=:collection and invitation_id=:invite
      and invitee_user_id=:actor and consumed_at is null and revoked_at is null and expires_at>clock_timestamp()
      """,p)!=1)throw new TvCollectionDeniedException();
    addMembership(collection,actor,true);
  }
  @Override public List<Member> members(UUID collection,UUID actor){
    var scope=access.owner(collection,actor);
    return jdbc.query("""
      select m.membership_id,m.user_id,case when position('@' in u.name)=0 then u.name else 'MovieMux' end display_name,u.name badge_name,xp.xp_units badge_xp,coalesce(lb.granted,false) badge_legacy,av.version avatar_version
      from tv_collection_membership m join "user" u on u.id=m.user_id
      left join progression_account xp on xp.account_id=u.id
      left join progression_legacy_badge lb on lb.account_id=u.id
      left join user_profile_avatar av on av.account_id=u.id
      and exists(select 1 from user_statistics avatar_status where avatar_status.user_id=u.id and avatar_status.consecutive_failed_login_attempts<10)
      and not exists(select 1 from friendship_pair blocked where blocked.low_id=least(:actor,u.id)
        and blocked.high_id=greatest(:actor,u.id) and (blocked.low_blocked or blocked.high_blocked))
      where m.collection_id=:collection and m.active order by m.created_at,m.membership_id limit 300
      """,Map.of("collection",collection,"actor",actor),(r,i)->{
      UUID user=r.getObject("user_id",UUID.class);
      return new Member(r.getObject("membership_id",UUID.class),r.getString("display_name"),scope.owner().equals(user),access.grants(scope,user),DisplayProgressionBadge.project(r.getString("badge_name"),r.getBigDecimal("badge_xp"),r.getBoolean("badge_legacy")),avatarEnabled.enabled()?AvatarPath.of(r.getObject("avatar_version",UUID.class),r.getString("badge_name")):null);
    });
  }
  @Override public void replaceCapabilities(UUID collection,UUID membership,UUID actor,Set<Capability> grants){
    var scope=access.owner(collection,actor);
    UUID target=jdbc.queryForList("""
      select user_id from tv_collection_membership where collection_id=:collection and membership_id=:membership and active
      """,Map.of("collection",collection,"membership",membership),UUID.class).stream().findFirst().orElseThrow(TvCollectionDeniedException::new);
    if(scope.owner().equals(target))throw new TvCollectionDeniedException();
    var p=Map.of("collection",collection,"target",target);
    jdbc.update("delete from tv_collection_grant where collection_id=:collection and user_id=:target",p);
    for(var capability:grants)jdbc.update("insert into tv_collection_grant(collection_id,user_id,capability) values (:collection,:target,:capability)",
      Map.of("collection",collection,"target",target,"capability",capability.name()));
  }
  private void addMembership(UUID collection,UUID actor,boolean defaults){
    jdbc.update("""
      insert into tv_collection_membership(collection_id,user_id,membership_id,active,created_at)
      values (:collection,:actor,:membership,true,clock_timestamp())
      """,Map.of("collection",collection,"actor",actor,"membership",UUID.randomUUID()));
    if(defaults)jdbc.update("insert into tv_collection_grant(collection_id,user_id,capability) values (:collection,:actor,'READ'),(:collection,:actor,'RATE_OWN')",
      Map.of("collection",collection,"actor",actor));
  }
  private Summary summary(TvCollectionAccess.Scope scope,UUID actor){
    Long count=jdbc.queryForObject("select count(*) from tv_collection_membership where collection_id=:collection and active",
      Map.of("collection",scope.collection()),Long.class);
    return new Summary(scope.collection(),scope.name(),"PRIVATE",scope.admission(),scope.owner().equals(actor),access.grants(scope,actor),count);
  }
}
