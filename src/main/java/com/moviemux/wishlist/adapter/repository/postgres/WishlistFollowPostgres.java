package com.moviemux.wishlist.adapter.repository.postgres;

import com.moviemux.wishlist.domain.model.FollowedWishlist;
import com.moviemux.avatar.domain.AvatarAvailability;
import com.moviemux.avatar.domain.AvatarPath;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class WishlistFollowPostgres {
  private static final String VISIBLE = """
      with visible as (
        select w.id,coalesce(nullif(btrim(regexp_replace(w.name,'[[:cntrl:]]',' ','g')),''),'MovieMux') name,
          coalesce(nullif(btrim(regexp_replace(u.name,'[[:cntrl:]]',' ','g')),''),'MovieMux') owner_name,
          f.muted,f.created_at followed_at,w.updated_at
        from user_wishlist_follow f join user_wishlist w on w.id=f.wishlist_id
        join "user" u on u.id=w.user_id
        where f.follower_id=:actor and w.shareable and w.user_id<>:actor
      )
      """;
  private final NamedParameterJdbcTemplate jdbc;

  private final AvatarAvailability avatars;
  public WishlistFollowPostgres(NamedParameterJdbcTemplate jdbc, AvatarAvailability avatars) {
    this.jdbc = jdbc;
    this.avatars = avatars;
  }

  @Transactional(readOnly = true)
  public FollowedWishlist.FollowerPage followers(UUID actor, UUID listId, UUID after, int limit) {
    if (limit < 1 || limit > 50) throw new IllegalArgumentException("Invalid page size");
    var params = new MapSqlParameterSource().addValue("actor", actor).addValue("id", listId)
        .addValue("after", after).addValue("size", limit + 1);
    var result = jdbc.query("""
      select member.id, member.name, member.version
      from user_wishlist w
      join user_statistics owner on owner.user_id=w.user_id and owner.consecutive_failed_login_attempts<10
      left join lateral (
        select u.id,left(coalesce(nullif(btrim(regexp_replace(u.name,'[[:cntrl:]]',' ','g')),''),'MovieMux'),150) name,
          case when not exists(select 1 from friendship_pair p
            where p.low_id=least(:actor,u.id) and p.high_id=greatest(:actor,u.id)
              and (p.low_blocked or p.high_blocked)) and position('@' in u.name)=0
            and u.name !~ '[[:cntrl:]]' then av.version end version
        from user_wishlist_follow f join "user" u on u.id=f.follower_id
        join user_statistics s on s.user_id=u.id and s.consecutive_failed_login_attempts<10
        left join user_profile_avatar av on av.account_id=u.id
        where w.shareable and f.wishlist_id=w.id and u.id<>:actor
          and (cast(:after as uuid) is null or u.id>cast(:after as uuid))
        order by u.id limit :size
      ) member on true
      where w.id=:id and w.user_id=:actor
      order by member.id
      """, params, (rs, row) -> {
        var id = rs.getObject("id", UUID.class);
        if (id == null) return new FollowedWishlist.Follower(null,null,null);
        var name = rs.getString("name");
        return new FollowedWishlist.Follower(id, name,
          avatars.enabled() ? AvatarPath.of(rs.getObject("version", UUID.class), name) : null);
      });
    if (result.isEmpty()) return null;
    List<FollowedWishlist.Follower> items = result.stream().filter(row -> row.id()!=null).limit(limit).toList();
    return new FollowedWishlist.FollowerPage(items, result.size()>limit ? items.getLast().id() : null);
  }

  @Transactional(readOnly = true)
  public FollowedWishlist.Page list(UUID actor, UUID after, int limit) {
    if (limit < 1 || limit > 50) throw new IllegalArgumentException("Invalid page size");
    var params = new MapSqlParameterSource().addValue("actor", actor)
        .addValue("after", after).addValue("size", limit + 1);
    var result = jdbc.query(VISIBLE + """
      select v.*, (select count(*) from movie_wishlist_user_wishlist m where m.wishlist_id=v.id) movie_count
      from visible v where cast(:after as uuid) is null or (v.followed_at,v.id)<(
        select followed_at,id from visible where id=cast(:after as uuid))
      order by v.followed_at desc,v.id desc limit :size
      """, params, (rs, row) -> new FollowedWishlist.Summary(
        rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("owner_name"),
        rs.getLong("movie_count"), rs.getBoolean("muted"),
        rs.getObject("followed_at", OffsetDateTime.class),
        rs.getObject("updated_at", OffsetDateTime.class)));
    List<FollowedWishlist.Summary> items = result.stream().limit(limit).toList();
    return new FollowedWishlist.Page(items, result.size() > limit ? items.getLast().id() : null);
  }

  @Transactional(readOnly = true)
  public FollowedWishlist.Status status(UUID actor, UUID listId) {
    var rows = jdbc.query("""
      select f.follower_id is not null following, coalesce(f.muted,false) muted
      from user_wishlist w left join user_wishlist_follow f on f.wishlist_id=w.id and f.follower_id=:actor
      where w.id=:id and w.shareable and w.user_id<>:actor
      """, Map.of("actor", actor, "id", listId),
      (rs, row) -> new FollowedWishlist.Status(rs.getBoolean("following"), rs.getBoolean("muted")));
    return rows.isEmpty() ? null : rows.getFirst();
  }

  public FollowedWishlist.Status follow(UUID actor, UUID listId, Boolean muted) {
    // Synchronize with existing owner edits, sharing revocation and deletion.
    if (!lockSharedList(actor, listId)) return null;
    var params = new MapSqlParameterSource().addValue("actor", actor)
        .addValue("id", listId).addValue("muted", muted, java.sql.Types.BOOLEAN);
    return jdbc.queryForObject("""
      insert into user_wishlist_follow(wishlist_id,follower_id,muted)
      values (:id,:actor,coalesce(:muted,false))
      on conflict(wishlist_id,follower_id) do update
      set muted=coalesce(:muted,user_wishlist_follow.muted)
      returning muted
      """, params, (rs, row) -> new FollowedWishlist.Status(true, rs.getBoolean("muted")));
  }

  public void unfollow(UUID actor, UUID listId) {
    // Lock in the same order as membership inserts and follow creation.
    jdbc.query("""
      select w.id from user_wishlist w where w.id=:id
        and exists(select 1 from user_wishlist_follow f where f.wishlist_id=w.id and f.follower_id=:actor)
      for update
      """, Map.of("id", listId, "actor", actor), (rs, row) -> rs.getObject("id", UUID.class));
    jdbc.update("delete from user_wishlist_follow where wishlist_id=:id and follower_id=:actor",
        Map.of("id", listId, "actor", actor));
  }

  private boolean lockSharedList(UUID actor, UUID listId) {
    var rows = jdbc.query("""
      select shareable,user_id from user_wishlist where id=:id and shareable and user_id<>:actor for update
      """, Map.of("id", listId, "actor", actor),
        (rs, row) -> rs.getBoolean("shareable")
            && rs.getObject("user_id", UUID.class) != null
            && !actor.equals(rs.getObject("user_id", UUID.class)));
    return !rows.isEmpty() && rows.getFirst();
  }
}
