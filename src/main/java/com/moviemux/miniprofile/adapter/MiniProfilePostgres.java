package com.moviemux.miniprofile.adapter;

import com.moviemux.avatar.domain.AvatarAvailability;
import com.moviemux.avatar.domain.AvatarPath;
import com.moviemux.miniprofile.domain.MiniProfile;
import com.moviemux.progression.domain.model.DisplayProgressionBadge;
import com.moviemux.progression.domain.model.InitialXpPolicy;
import com.moviemux.progression.domain.model.LevelProgressCalculator;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class MiniProfilePostgres {
  private static final LevelProgressCalculator LEVELS = new LevelProgressCalculator(new InitialXpPolicy());
  private static final String MOVIE_REVIEW = """
      select peer.user_id
      from ranking_movie_round round_row
      join ranking_movie_entry entry on entry.ranking_id=round_row.ranking_id
        and entry.entry_id=round_row.entry_id and entry.removed_at is null
      join ranking collection on collection.id=round_row.ranking_id and collection.archived_at is null
      join ranking_membership viewer on viewer.ranking_id=collection.id
        and viewer.user_id=:viewer and viewer.active
      join ranking_membership peer on peer.ranking_id=collection.id
        and peer.membership_id=:reference and peer.active
      join ranking_author_identity author on author.ranking_id=collection.id
        and author.account_id=peer.user_id
      join ranking_movie_rating rating on rating.ranking_id=collection.id
        and rating.round_id=round_row.round_id and rating.author_id=author.author_id
      where collection.id=:collection and entry.entry_id=:entry and round_row.round_id=:round
        and round_row.revealed is not null
        and (collection.owner_user_id=:viewer or exists(
          select 1 from ranking_membership_grant grant_row
          where grant_row.ranking_id=collection.id and grant_row.user_id=:viewer
            and grant_row.capability='READ'))
      """;
  private static final String FRIEND = """
      select case when p.low_id=:viewer then p.high_id else p.low_id end user_id
      from friendship_pair p
      where p.id=:reference and :viewer in (p.low_id,p.high_id)
        and p.state='ACCEPTED' and not p.low_blocked and not p.high_blocked
      """;
  private static final String RECOMMENDATION = """
      select case when m.sender_id=:viewer then m.recipient_id else m.sender_id end user_id
      from recommendation_message m
      where m.id=:reference and :viewer in (m.sender_id,m.recipient_id)
      """;
  private static final String WATCHLIST_FOLLOWER = """
      select f.follower_id user_id
      from user_wishlist w join user_wishlist_follow f on f.wishlist_id=w.id
      where w.id=:list and w.user_id=:viewer and w.shareable
        and f.follower_id=:reference and f.follower_id<>:viewer
      """;
  // The resolved user ID is internal. All callers use static, context-specific queries.
  private static final String PROJECTION = """
      , visible as (
        select subject.id, subject.name, subject.created_at, xp.xp_units,
               coalesce(legacy.granted,false) legacy, avatar.version avatar_version
        from eligible
        join "user" subject on subject.id=eligible.user_id
          and position('@' in subject.name)=0
          and subject.name ~ '[^[:space:]]' and subject.name !~ '[[:cntrl:]]'
        join user_statistics subject_state on subject_state.user_id=subject.id
          and subject_state.consecutive_failed_login_attempts<10
        join user_statistics viewer_state on viewer_state.user_id=:viewer
          and viewer_state.consecutive_failed_login_attempts<10
        left join progression_account xp on xp.account_id=subject.id
        left join progression_legacy_badge legacy on legacy.account_id=subject.id
        left join user_profile_avatar avatar on avatar.account_id=subject.id
        where not exists(select 1 from friendship_pair blocked
          where blocked.low_id=least(:viewer,subject.id) and blocked.high_id=greatest(:viewer,subject.id)
            and (blocked.low_blocked or blocked.high_blocked))
      )
      select visible.name, visible.created_at, visible.xp_units, visible.legacy, visible.avatar_version,
             case when :includeFollowers then (
               select count(distinct f.follower_id)
               from user_wishlist w join user_wishlist_follow f on f.wishlist_id=w.id
               join user_statistics active_follower on active_follower.user_id=f.follower_id
                 and active_follower.consecutive_failed_login_attempts<10
               where w.user_id=visible.id and w.shareable and f.follower_id<>visible.id
             ) end watchlist_follower_count,
             public_list.id list_id, public_list.name list_name
      from visible
      left join lateral (
        select w.id,btrim(regexp_replace(w.name,'[[:cntrl:]]',' ','g')) name
        from user_wishlist w
        where w.user_id=visible.id and w.shareable and w.name ~ '[^[:space:][:cntrl:]]'
        order by lower(w.name),w.id limit 30
      ) public_list on true
      order by lower(public_list.name),public_list.id
      """;

  private final NamedParameterJdbcTemplate jdbc;
  private final AvatarAvailability avatars;
  public MiniProfilePostgres(NamedParameterJdbcTemplate jdbc, AvatarAvailability avatars) {
    this.jdbc = jdbc;
    this.avatars = avatars;
  }

  @Transactional(readOnly = true)
  public Optional<MiniProfile> movieReview(UUID viewer, UUID collection, UUID entry, UUID round, UUID reference) {
    return movieReview(viewer, collection, entry, round, reference, false);
  }

  @Transactional(readOnly = true)
  public Optional<MiniProfile> movieReview(UUID viewer, UUID collection, UUID entry, UUID round, UUID reference, boolean includeFollowers) {
    return read(MOVIE_REVIEW, Map.of("viewer",viewer,"collection",collection,"entry",entry,
        "round",round,"reference",reference,"includeFollowers",includeFollowers));
  }

  @Transactional(readOnly = true)
  public Optional<MiniProfile> friend(UUID viewer, UUID reference) {
    return friend(viewer, reference, false);
  }

  @Transactional(readOnly = true)
  public Optional<MiniProfile> friend(UUID viewer, UUID reference, boolean includeFollowers) {
    return read(FRIEND, Map.of("viewer", viewer, "reference", reference, "includeFollowers", includeFollowers));
  }

  @Transactional(readOnly = true)
  public Optional<MiniProfile> recommendation(UUID viewer, UUID reference) {
    return recommendation(viewer, reference, false);
  }

  @Transactional(readOnly = true)
  public Optional<MiniProfile> recommendation(UUID viewer, UUID reference, boolean includeFollowers) {
    return read(RECOMMENDATION, Map.of("viewer", viewer, "reference", reference, "includeFollowers", includeFollowers));
  }

  @Transactional(readOnly = true)
  public Optional<MiniProfile> watchlistFollower(UUID viewer, UUID list, UUID reference, boolean includeFollowers) {
    return read(WATCHLIST_FOLLOWER, Map.of("viewer", viewer, "list", list, "reference", reference,
        "includeFollowers", includeFollowers));
  }

  private Optional<MiniProfile> read(String selector, Map<String, ?> parameters) {
    return jdbc.query("with eligible as (" + selector + ")" + PROJECTION, parameters, rs -> {
      if (!rs.next()) return Optional.empty();
      String name = rs.getString("name").strip();
      BigDecimal units = rs.getBigDecimal("xp_units");
      var progress = LEVELS.calculate(units == null ? BigInteger.ZERO : units.toBigIntegerExact());
      int percentage = progress.xpIntoLevel().multiply(BigInteger.valueOf(100))
          .divide(progress.xpIntoLevel().add(progress.xpToNextLevel())).intValueExact();
      var badge = DisplayProgressionBadge.project(name, units, rs.getBoolean("legacy"));
      if (badge == null) return Optional.empty();
      String avatar = avatars.enabled() ? AvatarPath.of(rs.getObject("avatar_version",UUID.class),name) : null;
      var since = YearMonth.from(rs.getObject("created_at",OffsetDateTime.class).withOffsetSameInstant(ZoneOffset.UTC));
      Long followerCount = rs.getObject("watchlist_follower_count", Long.class);
      var lists = new ArrayList<MiniProfile.PublicWatchlist>();
      do {
        UUID id = rs.getObject("list_id",UUID.class);
        if (id != null) lists.add(new MiniProfile.PublicWatchlist(id,rs.getString("list_name")));
      } while (rs.next());
      return Optional.of(new MiniProfile(name, avatar, since.toString(), progress.level(), percentage,
          badge, java.util.List.copyOf(lists), followerCount));
    });
  }
}
