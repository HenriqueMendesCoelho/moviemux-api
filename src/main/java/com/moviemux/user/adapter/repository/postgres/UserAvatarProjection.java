package com.moviemux.user.adapter.repository.postgres;

import com.moviemux.avatar.domain.AvatarAvailability;
import com.moviemux.avatar.domain.AvatarPath;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Only identity subjects already authorized by the user response mapper. Rechecks live actor and role. */
@Component
public class UserAvatarProjection {
  private final NamedParameterJdbcTemplate jdbc;
  private final AvatarAvailability availability;
  public UserAvatarProjection(NamedParameterJdbcTemplate jdbc,AvatarAvailability availability) {
    this.jdbc=jdbc;this.availability=availability;
  }
  @Transactional(readOnly=true)
  public Map<UUID,String> read(List<UUID> subjects,boolean restrictedAdminResponse) {
    if(!availability.enabled()||subjects.isEmpty())return Map.of();
    var auth=SecurityContextHolder.getContext().getAuthentication();
    if(auth==null||!auth.isAuthenticated()||!(auth.getPrincipal() instanceof UserDetails actor)
        ||!actor.isEnabled()||!actor.isAccountNonLocked()||!actor.isAccountNonExpired()||!actor.isCredentialsNonExpired())
      return Map.of();
    boolean admin=restrictedAdminResponse&&auth.getAuthorities().stream().anyMatch(a->"ROLE_ADM".equals(a.getAuthority()));
    var ids=subjects.stream().distinct().toList();
    var result=new HashMap<UUID,String>();
    for(int offset=0;offset<ids.size();offset+=500){
      var batch=ids.subList(offset,Math.min(offset+500,ids.size()));
      jdbc.query("""
        select u.id,u.name,av.version
        from "user" me
        join user_statistics actor_stats on actor_stats.user_id=me.id and actor_stats.consecutive_failed_login_attempts<10
        join "user" u on u.id in (:ids)
        join user_statistics subject_stats on subject_stats.user_id=u.id and subject_stats.consecutive_failed_login_attempts<10
        join user_profile_avatar av on av.account_id=u.id
        where me.email=:email and (me.id=u.id or
          (:admin and exists(select 1 from user_roles roles where roles.user_id=me.id and roles.roles=1)))
          and not exists(select 1 from friendship_pair blocked where blocked.low_id=least(me.id,u.id)
            and blocked.high_id=greatest(me.id,u.id) and (blocked.low_blocked or blocked.high_blocked))
        """,Map.of("ids",batch,"email",actor.getUsername(),"admin",admin),r->{
          String path=AvatarPath.of(r.getObject("version",UUID.class),r.getString("name"));
          if(path!=null)result.put(r.getObject("id",UUID.class),path);
        });
    }
    return Map.copyOf(result);
  }
}
