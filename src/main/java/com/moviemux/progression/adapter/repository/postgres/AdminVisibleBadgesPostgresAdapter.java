package com.moviemux.progression.adapter.repository.postgres;

import com.moviemux.progression.domain.model.DisplayProgressionBadge;
import com.moviemux.progression.domain.repository.AdminVisibleBadges;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class AdminVisibleBadgesPostgresAdapter implements AdminVisibleBadges {
  private final NamedParameterJdbcTemplate jdbc;
  public AdminVisibleBadgesPostgresAdapter(NamedParameterJdbcTemplate jdbc) {this.jdbc=jdbc;}
  @Override @Transactional(readOnly=true)
  public Map<UUID,DisplayProgressionBadge> read(List<UUID> authorizedSubjects) {
    var ids=authorizedSubjects.stream().distinct().toList();
    var result=new HashMap<UUID,DisplayProgressionBadge>();
    for(int offset=0;offset<ids.size();offset+=500) {
      var batch=ids.subList(offset,Math.min(offset+500,ids.size()));
      jdbc.query("""
          select u.id,u.name,xp.xp_units,coalesce(lb.granted,false) legacy
          from "user" u
          left join progression_account xp on xp.account_id=u.id
          left join progression_legacy_badge lb on lb.account_id=u.id
          where u.id in (:ids)
          """,Map.of("ids",batch),rows->{
            var badge=DisplayProgressionBadge.project(rows.getString("name"),rows.getBigDecimal("xp_units"),rows.getBoolean("legacy"));
            if(badge!=null)result.put(rows.getObject("id",UUID.class),badge);
          });
    }
    return Map.copyOf(result);
  }
}
