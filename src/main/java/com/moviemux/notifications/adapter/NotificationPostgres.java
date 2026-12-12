package com.moviemux.notifications.adapter;

import com.moviemux.notifications.domain.NotificationView;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class NotificationPostgres {
    private final NamedParameterJdbcTemplate jdbc;
    public NotificationPostgres(NamedParameterJdbcTemplate jdbc) { this.jdbc=jdbc; }

    // The stored event reference is not an entitlement. Project only currently eligible records.
    static final String VISIBLE = """
        with recent as (
            select n.* from account_notification n join user_statistics s on s.user_id=n.account_id
            where n.account_id=:actor and s.consecutive_failed_login_attempts<10
              and n.created_at>statement_timestamp()-interval '30 days'
        ), visible as (
            select n.id,n.kind,n.created_at,n.read_at,n.scope_id,n.target_id,
                   coalesce(nullif(btrim(regexp_replace(m.portuguese_title,'[[:cntrl:]]',' ','g')),''),
                            nullif(btrim(regexp_replace(m.english_title,'[[:cntrl:]]',' ','g')),''),'MovieMux') title,
                   nullif(btrim(regexp_replace(r.name,'[[:cntrl:]]',' ','g')),'') collection_name, null::varchar watchlist_owner_name
            from recent n join ranking r on r.id=n.scope_id and r.archived_at is null
            join ranking_membership member on member.ranking_id=r.id and member.user_id=:actor and member.active
            join ranking_movie_entry e on e.ranking_id=r.id and e.entry_id=n.target_id and e.removed_at is null
            join movie m on m.id=e.movie_id
            where n.kind='COLLECTION_MOVIE_ADDED'
              and (r.owner_user_id=:actor or exists(select 1 from ranking_membership_grant g
                  where g.ranking_id=r.id and g.user_id=:actor and g.capability='READ'))
            union all
            select n.id,n.kind,n.created_at,n.read_at,n.scope_id,n.target_id,coalesce(nullif(btrim(regexp_replace(m.title,'[[:cntrl:]]',' ','g')),''),'MovieMux') title,null::varchar collection_name, null::varchar watchlist_owner_name
            from recent n join recommendation_message m on m.id=n.target_id and m.recipient_id=:actor
            where n.kind='RECOMMENDATION_RECEIVED'
            union all
            select n.id,n.kind,n.created_at,n.read_at,n.scope_id,n.target_id,coalesce(nullif(btrim(regexp_replace(u.name,'[[:cntrl:]]',' ','g')),''),'MovieMux') title,null::varchar collection_name, null::varchar watchlist_owner_name
            from recent n join friendship_request_event f on f.id=n.event_id
            join friendship_pair p on p.id=f.pair_id and p.id=n.target_id
            join "user" u on u.id=f.requester_id
            join user_statistics s on s.user_id=u.id and s.consecutive_failed_login_attempts<10
            where n.kind='FRIENDSHIP_REQUESTED' and :actor in(p.low_id,p.high_id)
              and f.requester_id<>:actor and p.state='PENDING'
              and p.requested_by=f.requester_id and p.requested_at=f.requested_at
              and p.requested_at>statement_timestamp()-interval '30 days'
              and not p.low_blocked and not p.high_blocked
            union all
            select n.id,n.kind,n.created_at,n.read_at,n.scope_id,n.target_id,
                   coalesce(nullif(btrim(regexp_replace(m.title,'[[:cntrl:]]',' ','g')),''),
                            nullif(btrim(regexp_replace(m.title_english,'[[:cntrl:]]',' ','g')),''),'MovieMux') title,
                   nullif(btrim(regexp_replace(w.name,'[[:cntrl:]]',' ','g')),'') collection_name,
                   left(nullif(btrim(regexp_replace(owner.name,'[[:cntrl:]]',' ','g')),''),150) watchlist_owner_name
            from recent n join user_wishlist w on w.id=n.scope_id and w.shareable and w.user_id<>:actor
            left join "user" owner on owner.id=w.user_id
            join user_wishlist_follow f on f.wishlist_id=w.id and f.follower_id=:actor
            join movie_wishlist_user_wishlist member on member.wishlist_id=w.id and member.movie_id=n.media_id
            join movie_wishlist m on m.tmdb_id=member.movie_id
            where n.kind='WATCHLIST_MOVIE_ADDED' and n.target_id=w.id
            union all
            select n.id,n.kind,n.created_at,n.read_at,n.scope_id,n.target_id,
                   left(coalesce(nullif(btrim(regexp_replace(u.name,'[[:cntrl:]]',' ','g')),''),'MovieMux'),150) title,
                   nullif(btrim(regexp_replace(w.name,'[[:cntrl:]]',' ','g')),'') collection_name, null::varchar watchlist_owner_name
            from recent n join user_wishlist w on w.id=n.scope_id and w.shareable and w.user_id=:actor
            join user_wishlist_follow f on f.wishlist_id=w.id and f.follower_id=n.event_id
            join "user" u on u.id=f.follower_id
            join user_statistics s on s.user_id=u.id and s.consecutive_failed_login_attempts<10
            where n.kind='WATCHLIST_FOLLOWED' and n.target_id=w.id
              and f.follower_id<>:actor
        )
        """;

    @Transactional(readOnly=true)
    public NotificationView.Page list(UUID actor, UUID after, int limit) {
        if (limit < 1 || limit > 50) throw new IllegalArgumentException("Invalid page size");
        var params=new MapSqlParameterSource().addValue("actor",actor).addValue("after",after)
            .addValue("size",limit+1);
        var rows=jdbc.query(VISIBLE+"""
            select * from visible
            where cast(:after as uuid) is null or (created_at,id)<(
                select created_at,id from visible where id=cast(:after as uuid))
            order by created_at desc,id desc limit :size
            """,params,(rs,i)->new NotificationView.Item(
                rs.getObject("id",UUID.class),NotificationView.Kind.valueOf(rs.getString("kind")),
                rs.getObject("created_at",java.time.OffsetDateTime.class),rs.getObject("read_at") == null,
                rs.getString("title"),rs.getString("collection_name"),rs.getObject("scope_id",UUID.class),
                rs.getObject("target_id",UUID.class),rs.getString("watchlist_owner_name")));
        List<NotificationView.Item> items=rows.stream().limit(limit).toList();
        return new NotificationView.Page(items,rows.size()>limit?items.getLast().notificationId():null);
    }

    @Transactional(readOnly=true)
    public long unread(UUID actor) {
        return jdbc.queryForObject(VISIBLE+"select count(*) from visible where read_at is null",
            Map.of("actor",actor),Long.class);
    }

    public boolean markRead(UUID actor,UUID id) {
        return jdbc.update(VISIBLE+"""
            update account_notification n set read_at=coalesce(n.read_at,statement_timestamp())
            where n.account_id=:actor and n.id=:id and exists(select 1 from visible v where v.id=n.id)
            """,Map.of("actor",actor,"id",id))==1;
    }

    public void markAllRead(UUID actor) {
        jdbc.update(VISIBLE+"""
            update account_notification n set read_at=statement_timestamp()
            where n.account_id=:actor and n.read_at is null
              and exists(select 1 from visible v where v.id=n.id)
            """,Map.of("actor",actor));
    }

    public int deleteExpired() {
        return jdbc.update("""
            delete from account_notification where id in(
                select id from account_notification
                where created_at<=statement_timestamp()-interval '30 days'
                order by created_at,id limit 1000 for update skip locked)
            """,Map.of());
    }
}
