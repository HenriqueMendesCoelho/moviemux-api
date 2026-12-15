package com.moviemux.rankingcontent.adapter.repository.postgres;

import com.moviemux.rankingcontent.adapter.realtime.CollectionRealtimeInvalidations;
import com.moviemux.ranking.domain.repository.RankingAuthorIdentities;
import com.moviemux.progression.domain.repository.ProgressionEarning;
import com.moviemux.rankingcontent.domain.exception.*;
import com.moviemux.rankingcontent.domain.model.OwnRoundRating;
import com.moviemux.rankingcontent.domain.model.OwnRatingRecovery;
import java.time.OffsetDateTime;
import com.moviemux.rankingcontent.domain.port.WriteOwnRoundRating;
import java.util.HashMap;
import java.util.Map;
import com.moviemux.rankingcontent.domain.model.RatingComment;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Writes only the authenticated author's contextual rating; never changes revelation. */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class WriteOwnRoundRatingPostgresAdapter implements WriteOwnRoundRating {
  private final NamedParameterJdbcTemplate jdbc;
  private final RankingAuthorIdentities authors;
  private final ProgressionEarning xp;
  private final CollectionRealtimeInvalidations realtime;

  public WriteOwnRoundRatingPostgresAdapter(NamedParameterJdbcTemplate jdbc, RankingAuthorIdentities authors,
      ProgressionEarning xp, CollectionRealtimeInvalidations realtime) {
    this.jdbc=Objects.requireNonNull(jdbc);
    this.authors=Objects.requireNonNull(authors);
    this.xp=Objects.requireNonNull(xp);
    this.realtime=Objects.requireNonNull(realtime);
  }

  @Override
  public OwnRoundRating create(UUID rankingId, UUID roundId, UUID actorUserId, int score) {
    return write(rankingId, roundId, actorUserId, score, true, RatingComment.omitted());
  }

  @Override
  public OwnRoundRating update(UUID rankingId, UUID roundId, UUID actorUserId, int score) {
    return write(rankingId, roundId, actorUserId, score, false, RatingComment.omitted());
  }

  @Override public OwnRoundRating create(UUID rankingId,UUID roundId,UUID actorUserId,int score,RatingComment comment){return write(rankingId,roundId,actorUserId,score,true,comment);}
  @Override public OwnRoundRating update(UUID rankingId,UUID roundId,UUID actorUserId,int score,RatingComment comment){return write(rankingId,roundId,actorUserId,score,false,comment);}

  @Override
  public OwnRatingRecovery.Removal remove(UUID rankingId, UUID roundId, UUID actorUserId) {
    var params = recoveryScope(rankingId,roundId,actorUserId);
    var expiry = jdbc.query("""
        with removed as (
          delete from ranking_movie_rating where ranking_id=:ranking and round_id=:round and author_id=:author
          returning ranking_id,round_id,author_id,score,comment,created_at,updated_at
        )
        insert into ranking_movie_rating_recovery(ranking_id,round_id,author_id,score,comment,created_at,updated_at,removed_at)
        select ranking_id,round_id,author_id,score,comment,created_at,updated_at,clock_timestamp() from removed
        on conflict(ranking_id,round_id,author_id) do update set score=excluded.score,comment=excluded.comment,
          created_at=excluded.created_at,updated_at=excluded.updated_at,removed_at=excluded.removed_at
        returning removed_at+interval '24 hours' expiry
        """, params, (row,n)->row.getObject("expiry",OffsetDateTime.class));
    if (!expiry.isEmpty())realtime.participation(rankingId,roundId);
    if (expiry.isEmpty()) {
      // A retry after a successful response was lost returns the same deadline, never extends it.
      expiry = jdbc.query("""
          select removed_at+interval '24 hours' expiry from ranking_movie_rating_recovery
          where ranking_id=:ranking and round_id=:round and author_id=:author
            and removed_at>clock_timestamp()-interval '24 hours'
          """,params,(row,n)->row.getObject("expiry",OffsetDateTime.class));
    }
    if (expiry.isEmpty()) throw new RankingEntriesDeniedException();
    return new OwnRatingRecovery.Removal(roundId,expiry.getFirst());
  }

  @Override
  public OwnRatingRecovery.Restoration restore(UUID rankingId, UUID roundId, UUID actorUserId) {
    var params = recoveryScope(rankingId,roundId,actorUserId);
    var restored = jdbc.query("""
        insert into ranking_movie_rating(ranking_id,round_id,author_id,score,comment,created_at,updated_at)
        select ranking_id,round_id,author_id,score,comment,created_at,updated_at from ranking_movie_rating_recovery
        where ranking_id=:ranking and round_id=:round and author_id=:author
          and removed_at>clock_timestamp()-interval '24 hours' for update
        on conflict do nothing returning score,comment
        """,params,(row,n)->new OwnRatingRecovery.Restoration(roundId,row.getObject("score",Integer.class),row.getString("comment")));
    if (restored.isEmpty()) throw new RankingEntriesDeniedException();
    realtime.participation(rankingId,roundId);
    return restored.getFirst();
  }

  private HashMap<String,Object> recoveryScope(UUID rankingId,UUID roundId,UUID actorUserId){
    var params=new HashMap<String,Object>();
    params.put("ranking",Objects.requireNonNull(rankingId));
    params.put("round",Objects.requireNonNull(roundId));
    params.put("actor",Objects.requireNonNull(actorUserId));
    params.put("revealed",lockAuthorizedRound(params,actorUserId));
    var authors=jdbc.query("""
        select author_id from ranking_author_identity where ranking_id=:ranking and account_id=:actor
        """,params,(row,n)->row.getObject("author_id",UUID.class));
    if(authors.isEmpty())throw new RankingEntriesDeniedException();
    params.put("author",authors.getFirst());
    return params;
  }

  private boolean lockAuthorizedRound(HashMap<String,Object> params,UUID actorUserId){
    // Same lock order as membership/grant changes: authorization is re-read after waiting.
    var ranks = jdbc.query("select owner_user_id, archived_at from ranking where id=:ranking for update", params,
        (row, n) -> new LockedRanking(row.getObject("owner_user_id", UUID.class), row.getObject("archived_at") != null));
    if (ranks.isEmpty()) throw new RankingEntriesDeniedException();
    var members = jdbc.query("select active from ranking_membership where ranking_id=:ranking and user_id=:actor for update", params,
        (row, n) -> row.getBoolean("active"));
    if (members.isEmpty() || !members.get(0)) throw new RankingEntriesDeniedException();
    if (!Boolean.TRUE.equals(jdbc.queryForObject(
        "select exists(select 1 from user_statistics where user_id=:actor and consecutive_failed_login_attempts<10)",
        params, Boolean.class))) throw new RankingEntriesDeniedException();
    var rank = ranks.get(0);
    if (!rank.owner().equals(actorUserId) && !Boolean.TRUE.equals(jdbc.queryForObject("""
        select exists(select 1 from ranking_membership_grant
        where ranking_id=:ranking and user_id=:actor and capability='RATE_OWN')
        """, params, Boolean.class))) throw new RankingEntriesDeniedException();
    if (rank.archived()) throw new ArchivedOwnRoundRatingException();
    var rounds = jdbc.query("""
        select r.revealed from ranking_movie_round r
        join ranking_movie_entry e on e.ranking_id=r.ranking_id and e.entry_id=r.entry_id
        where r.ranking_id=:ranking and r.round_id=:round and e.removed_at is null for update of e,r
        """, params, (row, n) -> row.getObject("revealed", Boolean.class));
    if (rounds.isEmpty()) throw new RankingEntriesDeniedException();
    return Boolean.TRUE.equals(rounds.getFirst());
  }

  private record LockedRanking(UUID owner, boolean archived) {}

  private OwnRoundRating write(UUID rankingId, UUID roundId, UUID actorUserId, int score, boolean creating, RatingComment comment) {
    if (score < 0 || score > 10) throw new InvalidOwnRoundRatingException();
    var params = new HashMap<String, Object>();
    params.put("ranking", Objects.requireNonNull(rankingId));
    params.put("round", Objects.requireNonNull(roundId));
    params.put("actor", Objects.requireNonNull(actorUserId));
    params.put("score", score);
    params.put("comment",Objects.requireNonNull(comment).value());
    params.put("commentSupplied",comment.supplied());
    boolean revealed=lockAuthorizedRound(params, actorUserId);
    // Editing a missing rating must not allocate a new contextual identity.
    UUID authorId;
    if (creating) {
      var author = authors.getOrCreate(rankingId, actorUserId);
      if (!rankingId.equals(author.rankingId()) || !actorUserId.equals(author.accountId()))
        throw new RankingEntriesDeniedException();
      authorId = author.authorId();
    } else {
      var ids = jdbc.query("""
          select author_id from ranking_author_identity where ranking_id=:ranking and account_id=:actor
          """, params, (row, n) -> row.getObject("author_id", UUID.class));
      if (ids.isEmpty()) throw new RankingEntriesDeniedException();
      authorId = ids.get(0);
    }
    params.put("author", authorId);
    if (creating) {
      int inserted = jdbc.update("""
          insert into ranking_movie_rating(ranking_id,round_id,author_id,score,comment,created_at)
          values(:ranking,:round,:author,:score,:comment,clock_timestamp()) on conflict do nothing
          """, params);
      if (inserted != 1) throw new DuplicateOwnRoundRatingException();
      xp.movieRated(actorUserId,canonicalMovie(params),comment.value()!=null);
      realtime.participation(rankingId,roundId);
    } else {
      // Same-value retries do not alter updated_at. Historical null/outliers are only changed
      // when this author explicitly edits this exact rating, never normalized in bulk.
      boolean changed = revealed && realtime.enabled() && Boolean.TRUE.equals(jdbc.queryForObject("""
          select exists(select 1 from ranking_movie_rating where ranking_id=:ranking and round_id=:round
            and author_id=:author and (score is distinct from :score
              or (:commentSupplied and comment is distinct from cast(:comment as text))))
          """,params,Boolean.class));
      var updated = jdbc.query("""
          update ranking_movie_rating set
          updated_at=case when score is distinct from :score or (:commentSupplied and comment is distinct from cast(:comment as text))
          then clock_timestamp() else updated_at end,
          score=:score, comment=case when :commentSupplied then cast(:comment as text) else comment end
          where ranking_id=:ranking and round_id=:round and author_id=:author returning comment
          """, params,(row,n)->new OwnRoundRating(roundId,score,row.getString("comment")));
      if (updated.size()!=1) throw new RankingEntriesDeniedException();
      if (comment.supplied() && comment.value()!=null) xp.movieCommented(actorUserId,canonicalMovie(params));
      if(changed)realtime.visible(rankingId);
      return updated.getFirst();
    }
    return new OwnRoundRating(roundId, score,comment.value());
  }

  private UUID canonicalMovie(Map<String,Object> params) {
    return jdbc.queryForObject("""
        select e.movie_id from ranking_movie_round r join ranking_movie_entry e
          on e.ranking_id=r.ranking_id and e.entry_id=r.entry_id
        where r.ranking_id=:ranking and r.round_id=:round
        """,params,UUID.class);
  }
}
