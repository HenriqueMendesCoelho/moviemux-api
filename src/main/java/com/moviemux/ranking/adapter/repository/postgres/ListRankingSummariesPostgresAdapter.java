package com.moviemux.ranking.adapter.repository.postgres;

import com.moviemux.ranking.domain.model.*;
import com.moviemux.ranking.domain.port.ListRankingSummaries;
import java.util.ArrayList;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ListRankingSummariesPostgresAdapter implements ListRankingSummaries {
  private final NamedParameterJdbcTemplate jdbc;

  public ListRankingSummariesPostgresAdapter(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override public List<RankingSummary> find(UUID actor, UUID after, int maxRows) {
    Objects.requireNonNull(actor);
    if (maxRows < 1 || maxRows > 101) throw new IllegalArgumentException("Invalid query bound");
    return jdbc.query("""
        with accessible as (
          select r.id,r.name,r.visibility,r.admission,r.archived_at is not null as archived,
            r.owner_user_id=:actor as owned,r.created_at,r.archived_at
          from ranking r
          join ranking_membership m on m.ranking_id=r.id and m.user_id=:actor and m.active
          join user_statistics us on us.user_id=m.user_id and us.consecutive_failed_login_attempts<10
          where (cast(:after as uuid) is null or r.id>cast(:after as uuid))
            and (r.owner_user_id=:actor or exists (
               select 1 from ranking_membership_grant permitted
               where permitted.ranking_id=r.id and permitted.user_id=:actor and permitted.capability='READ'))
          order by r.id limit :maxRows
        )
        select a.*, g.capability, film_summary.movie_count, member_summary.member_count,
          poster_summary.cover_images,
          greatest(a.created_at,a.archived_at,film_summary.entry_activity,visible_rating.activity) last_activity
        from accessible a
        cross join lateral (
          select count(*) movie_count,max(greatest(e.created_at,e.updated_at)) entry_activity
          from ranking_movie_entry e where e.ranking_id=a.id and e.removed_at is null
        ) film_summary
        cross join lateral (
          select max(greatest(n.created_at,n.updated_at)) activity
          from ranking_movie_round t
          join ranking_movie_entry e on e.ranking_id=t.ranking_id and e.entry_id=t.entry_id
          join ranking_movie_rating n on n.ranking_id=t.ranking_id and n.round_id=t.round_id
          where t.ranking_id=a.id and t.revealed is true and e.removed_at is null
        ) visible_rating
        cross join lateral (
          select count(*) member_count from ranking_membership member
          where member.ranking_id=a.id and member.active
        ) member_summary
        cross join lateral (
          select coalesce(array_agg(p.url_image order by p.latest desc,p.url_image),array[]::text[]) cover_images
          from (
            select movie.url_image,max(e.created_at) latest
            from ranking_movie_entry e join movie on movie.id=e.movie_id
            where e.ranking_id=a.id and e.removed_at is null and movie.url_image is not null
              and btrim(movie.url_image)<>''
            group by movie.url_image order by latest desc,movie.url_image limit 4
          ) p
        ) poster_summary
        left join ranking_membership_grant g on g.ranking_id=a.id and g.user_id=:actor
        order by a.id, g.capability
        """, new MapSqlParameterSource().addValue("actor", actor).addValue("after", after)
        .addValue("maxRows", maxRows), rows -> {
      var result = new ArrayList<RankingSummary>();
      boolean more = rows.next();
      while (more) {
        UUID id = rows.getObject("id", UUID.class);
        String name = rows.getString("name");
        var visibility = RankingVisibility.valueOf(rows.getString("visibility"));
        var admission = RankingAdmission.valueOf(rows.getString("admission"));
        boolean archived = rows.getBoolean("archived");
        boolean owned = rows.getBoolean("owned");
        long movieCount=rows.getLong("movie_count");
        long memberCount=rows.getLong("member_count");
        var covers=Arrays.asList((String[]) rows.getArray("cover_images").getArray());
        var lastActivity=rows.getObject("last_activity",OffsetDateTime.class);
        var createdAt=rows.getObject("created_at",OffsetDateTime.class);
        var grants = EnumSet.noneOf(RankingCapability.class);
        do {
          String grant = rows.getString("capability");
          if (grant != null) grants.add(RankingCapability.valueOf(grant));
          more = rows.next();
        } while (more && id.equals(rows.getObject("id", UUID.class)));
        result.add(new RankingSummary(id, name, visibility, admission,
            archived ? EnumSet.of(RankingCapability.READ)
                : owned ? EnumSet.allOf(RankingCapability.class) : grants,
            owned,archived,movieCount,memberCount,covers,lastActivity,createdAt));
      }
      return List.copyOf(result);
    });
  }
}
