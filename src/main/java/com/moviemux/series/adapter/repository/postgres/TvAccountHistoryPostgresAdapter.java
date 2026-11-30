package com.moviemux.series.adapter.repository.postgres;
import com.moviemux.series.domain.repository.TvAccountHistory;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class TvAccountHistoryPostgresAdapter implements TvAccountHistory {
  private final NamedParameterJdbcTemplate jdbc;
  public TvAccountHistoryPostgresAdapter(NamedParameterJdbcTemplate jdbc){this.jdbc=jdbc;}
  @Override public boolean hasProtectedHistory(UUID userId) {
    return Boolean.TRUE.equals(jdbc.queryForObject("""
      select exists(select 1 from tv_collection where owner_user_id=:user)
        or exists(select 1 from tv_collection_membership where user_id=:user)
      """,Map.of("user",userId),Boolean.class));
  }
}
