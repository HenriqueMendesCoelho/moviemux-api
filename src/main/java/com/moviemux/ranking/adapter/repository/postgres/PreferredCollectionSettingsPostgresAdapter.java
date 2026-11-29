package com.moviemux.ranking.adapter.repository.postgres;
import com.moviemux.ranking.domain.port.PreferredCollectionSettings;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
@Repository
@Transactional(propagation=Propagation.MANDATORY)
public class PreferredCollectionSettingsPostgresAdapter implements PreferredCollectionSettings {
 private final NamedParameterJdbcTemplate jdbc;
 public PreferredCollectionSettingsPostgresAdapter(NamedParameterJdbcTemplate jdbc){this.jdbc=jdbc;}
 private static final String ACCESS="""
   join ranking_membership m on m.ranking_id=r.id and m.user_id=:actor and m.active
   join user_statistics s on s.user_id=m.user_id and s.consecutive_failed_login_attempts<10
   """;
 private static final String READ="""
   (r.owner_user_id=:actor or exists(select 1 from ranking_membership_grant g
     where g.ranking_id=r.id and g.user_id=:actor and g.capability='READ'))
   """;
 @Override public Optional<UUID> current(UUID actor){
  return jdbc.queryForList("select r.id from user_preferred_movie_collection p join ranking r on r.id=p.ranking_id "+ACCESS+" where p.user_id=:actor and "+READ,Map.of("actor",actor),UUID.class).stream().findFirst();
 }
 @Override public Optional<UUID> set(UUID actor,UUID ranking){
  var params=Map.of("actor",actor,"ranking",ranking);
  // Read permission and current account/membership are checked while holding the shared rank/membership locks.
  if(jdbc.queryForList("select r.id from ranking r "+ACCESS+" where r.id=:ranking and "+READ+" for share of r,m,s",params,UUID.class).isEmpty())return Optional.empty();
  jdbc.update("insert into user_preferred_movie_collection(user_id,ranking_id) values (:actor,:ranking) on conflict(user_id) do update set ranking_id=excluded.ranking_id",params);
  return Optional.of(ranking);
 }
 @Override public void clear(UUID actor){jdbc.update("delete from user_preferred_movie_collection where user_id=:actor",Map.of("actor",actor));}
}
