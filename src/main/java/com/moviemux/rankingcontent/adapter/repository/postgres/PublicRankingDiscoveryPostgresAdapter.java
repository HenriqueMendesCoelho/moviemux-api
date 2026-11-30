package com.moviemux.rankingcontent.adapter.repository.postgres;

import com.moviemux.rankingcontent.domain.model.PublicRankingSummary;
import com.moviemux.rankingcontent.domain.port.PublicRankingDiscovery;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PublicRankingDiscoveryPostgresAdapter implements PublicRankingDiscovery {
  private final NamedParameterJdbcTemplate jdbc;
  public PublicRankingDiscoveryPostgresAdapter(NamedParameterJdbcTemplate jdbc){this.jdbc=jdbc;}
  @Override public List<PublicRankingSummary> browse(UUID after,int maxRows,String query) {
    if(maxRows<1||maxRows>51) throw new IllegalArgumentException("Invalid collection directory page");
    return jdbc.query("""
        select id,name from ranking where visibility='PUBLIC' and archived_at is null
          and (cast(:after as uuid) is null or id>cast(:after as uuid))
          and (cast(:query as text) is null or strpos(lower(name),lower(cast(:query as text)))>0)
        order by id limit :maxRows
        """,new MapSqlParameterSource().addValue("after",after).addValue("query",query).addValue("maxRows",maxRows),
        (r,i)->new PublicRankingSummary(r.getObject("id",UUID.class),r.getString("name")));
  }
}
