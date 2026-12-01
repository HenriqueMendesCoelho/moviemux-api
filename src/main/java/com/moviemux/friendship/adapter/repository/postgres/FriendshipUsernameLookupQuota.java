package com.moviemux.friendship.adapter.repository.postgres;

import com.moviemux.friendship.domain.FriendshipFailure;
import static com.moviemux.friendship.domain.FriendshipFailure.Reason.*;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Commit the authenticated attempt even if the subsequent exact lookup is unknown or blocked. */
@Component
public class FriendshipUsernameLookupQuota {
 private final NamedParameterJdbcTemplate jdbc;
 public FriendshipUsernameLookupQuota(NamedParameterJdbcTemplate jdbc){this.jdbc=jdbc;}
 @Transactional(propagation=Propagation.REQUIRES_NEW)
 public void consume(UUID actor){
   if(jdbc.queryForList("select user_id from user_statistics where user_id=:actor and consecutive_failed_login_attempts<10",
      Map.of("actor",actor),UUID.class).isEmpty())throw new FriendshipFailure(NOT_FOUND);
   var attempt=jdbc.queryForList("""
     insert into friendship_username_lookup_day(account_id,lookup_day,attempts)
     values(:actor,(clock_timestamp() at time zone 'UTC')::date,1)
     on conflict(account_id) do update set lookup_day=excluded.lookup_day,
       attempts=case when friendship_username_lookup_day.lookup_day=excluded.lookup_day
         then friendship_username_lookup_day.attempts+1 else 1 end
     where friendship_username_lookup_day.lookup_day<>excluded.lookup_day or friendship_username_lookup_day.attempts<30
     returning attempts
     """,Map.of("actor",actor),Integer.class);
   if(attempt.isEmpty())throw new FriendshipFailure(LOOKUP_LIMIT);
 }
}
