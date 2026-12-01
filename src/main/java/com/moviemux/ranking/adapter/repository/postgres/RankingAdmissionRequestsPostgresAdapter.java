package com.moviemux.ranking.adapter.repository.postgres;
import com.moviemux.progression.domain.model.DisplayProgressionBadge;
import com.moviemux.avatar.domain.AvatarPath;
import com.moviemux.avatar.domain.AvatarAvailability;

import com.moviemux.ranking.domain.exception.RankingAccessDeniedException;
import com.moviemux.ranking.domain.model.RankingAdmission;
import com.moviemux.ranking.domain.port.RankingAdmissionRequests;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class RankingAdmissionRequestsPostgresAdapter implements RankingAdmissionRequests {
  private static final int MAX_PENDING=50;
  private final NamedParameterJdbcTemplate jdbc;
  private final AvatarAvailability avatarEnabled;
  public RankingAdmissionRequestsPostgresAdapter(NamedParameterJdbcTemplate jdbc,AvatarAvailability avatarEnabled) { this.jdbc=jdbc;this.avatarEnabled=avatarEnabled; }

  private record LockedRank(UUID owner,RankingAdmission admission,boolean unlisted) {}
  private LockedRank lock(UUID rank) {
    return jdbc.query("""
        select owner_user_id,admission,visibility='UNLISTED' as unlisted from ranking where id=:rank and archived_at is null for update
        """,Map.of("rank",rank),(r,i)->new LockedRank(r.getObject("owner_user_id",UUID.class),
        RankingAdmission.valueOf(r.getString("admission")),r.getBoolean("unlisted"))).stream().findFirst()
        .orElseThrow(RankingAccessDeniedException::new);
  }

  private void enabled(UUID actor) {
    if (jdbc.queryForList("""
        select u.id from "user" u join user_statistics s on s.user_id=u.id
        where u.id=:actor and s.consecutive_failed_login_attempts<10
        for key share of u for share of s
        """,Map.of("actor",actor),UUID.class).isEmpty()) throw new RankingAccessDeniedException();
  }

  private LockedRank owner(UUID rank,UUID actor) {
    var locked=lock(rank);
    if (!locked.owner().equals(actor)) throw new RankingAccessDeniedException();
    enabled(actor);
    if (!membership(rank,actor).contains(true)) throw new RankingAccessDeniedException();
    return locked;
  }

  private List<Boolean> membership(UUID rank,UUID actor) {
    return jdbc.queryForList("""
        select active from ranking_membership where ranking_id=:rank and user_id=:actor
        """,Map.of("rank",rank,"actor",actor),Boolean.class);
  }

  private int count(UUID rank) {
    return jdbc.queryForObject("select count(*) from ranking_admission_request where ranking_id=:rank",
        Map.of("rank",rank),Integer.class);
  }

  private boolean pending(UUID rank,UUID actor) {
    return Boolean.TRUE.equals(jdbc.queryForObject("""
        select exists(select 1 from ranking_admission_request where ranking_id=:rank and applicant_user_id=:actor)
        """,Map.of("rank",rank,"actor",actor),Boolean.class));
  }

  @Override public Settings settings(UUID rank,UUID actor) {
    return new Settings(owner(rank,actor).admission(),count(rank));
  }

  @Override public Settings set(UUID rank,UUID actor,RankingAdmission admission) {
    var current=owner(rank,actor);
    if (current.admission()!=admission) jdbc.update("update ranking set admission=:admission where id=:rank",
        Map.of("rank",rank,"admission",admission.name()));
    return new Settings(admission,count(rank));
  }

  @Override public Discovery discover(UUID rank,UUID actor) { return discover(rank,actor,false); }
  Discovery discover(UUID rank,UUID actor,boolean shared) {
    var current=lock(rank);
    enabled(actor);
    var memberships=membership(rank,actor);
    State state=memberships.contains(true)?State.MEMBER:pending(rank,actor)?State.PENDING:State.NONE;
    if (current.unlisted() && !shared && state!=State.MEMBER) throw new RankingAccessDeniedException();
    if (!shared && current.admission()==RankingAdmission.INVITATION && state==State.NONE)
      throw new RankingAccessDeniedException();
    if (!memberships.isEmpty() && !memberships.contains(true)) throw new RankingAccessDeniedException();
    return new Discovery(current.admission(),state);
  }

  @Override public boolean request(UUID rank,UUID actor) { return request(rank,actor,false); }
  boolean request(UUID rank,UUID actor,boolean shared) {
    var current=lock(rank);
    enabled(actor);
    if ((current.unlisted() && !shared) || current.admission()!=RankingAdmission.APPROVAL || !membership(rank,actor).isEmpty())
      throw new RankingAccessDeniedException();
    if (pending(rank,actor)) return true;
    if (count(rank)>=MAX_PENDING) return false;
    jdbc.update("""
        insert into ranking_admission_request(ranking_id,request_id,applicant_user_id,requested_at)
        values (:rank,:request,:actor,clock_timestamp())
        """,Map.of("rank",rank,"request",UUID.randomUUID(),"actor",actor));
    return true;
  }

  @Override public List<Request> list(UUID rank,UUID actor) {
    owner(rank,actor);
    return jdbc.query("""
        select q.request_id,case when position('@' in u.name)=0 then u.name else 'MovieMux' end as display_name,
               q.requested_at,u.name badge_name,xp.xp_units badge_xp,coalesce(lb.granted,false) badge_legacy,av.version avatar_version
        from ranking_admission_request q join "user" u on u.id=q.applicant_user_id
        left join progression_account xp on xp.account_id=u.id
        left join progression_legacy_badge lb on lb.account_id=u.id
        left join user_profile_avatar av on av.account_id=u.id
      and exists(select 1 from user_statistics avatar_status where avatar_status.user_id=u.id and avatar_status.consecutive_failed_login_attempts<10)
      and not exists(select 1 from friendship_pair blocked where blocked.low_id=least(:actor,u.id)
        and blocked.high_id=greatest(:actor,u.id) and (blocked.low_blocked or blocked.high_blocked))
        where q.ranking_id=:rank order by q.requested_at,q.request_id limit 50
        """,Map.of("rank",rank,"actor",actor),(r,i)->new Request(r.getObject("request_id",UUID.class),
        r.getString("display_name"),r.getObject("requested_at",OffsetDateTime.class),
        DisplayProgressionBadge.project(r.getString("badge_name"),r.getBigDecimal("badge_xp"),r.getBoolean("badge_legacy")),avatarEnabled.enabled()?AvatarPath.of(r.getObject("avatar_version",UUID.class),r.getString("badge_name")):null));
  }

  @Override public void decide(UUID rank,UUID actor,UUID request,boolean approve) {
    var current=owner(rank,actor);
    var scope=Map.of("rank",rank,"request",request);
    if (approve) {
      if (current.admission()!=RankingAdmission.APPROVAL) throw new RankingAccessDeniedException();
      UUID applicant=jdbc.queryForList("""
          select applicant_user_id from ranking_admission_request where ranking_id=:rank and request_id=:request
          """,scope,UUID.class).stream().findFirst().orElseThrow(RankingAccessDeniedException::new);
      enabled(applicant);
      if (!membership(rank,applicant).isEmpty()) throw new RankingAccessDeniedException();
      RankingParticipationQuota.lock(jdbc,applicant);
      if (!RankingParticipationQuota.currentGlobalAdmin(jdbc,applicant))
        RankingParticipationQuota.checkAvailable(jdbc,applicant);
      jdbc.update("""
          with created as (
            insert into ranking_membership(ranking_id,user_id,active,created_at)
            values (:rank,:applicant,true,clock_timestamp()) returning ranking_id,user_id
          )
          insert into ranking_membership_grant(ranking_id,user_id,capability)
          select ranking_id,user_id,capability from created
          cross join (values ('READ'),('RATE_OWN')) as grants(capability)
          """,Map.of("rank",rank,"applicant",applicant));
    }
    if (jdbc.update("delete from ranking_admission_request where ranking_id=:rank and request_id=:request",scope)!=1)
      throw new RankingAccessDeniedException();
  }
}
