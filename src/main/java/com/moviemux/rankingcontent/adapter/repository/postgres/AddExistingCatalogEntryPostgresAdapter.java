package com.moviemux.rankingcontent.adapter.repository.postgres;

import com.moviemux.rankingcontent.adapter.realtime.CollectionRealtimeInvalidations;
import com.moviemux.ranking.domain.repository.RankingAuthorIdentities;
import com.moviemux.progression.domain.repository.ProgressionEarning;
import com.moviemux.rankingcontent.domain.exception.ArchivedCatalogEntryException;
import com.moviemux.rankingcontent.domain.exception.ExpiredEntryRecoveryException;
import com.moviemux.rankingcontent.domain.exception.EntryRecoveryRequiredException;
import com.moviemux.rankingcontent.domain.exception.RankingEntriesDeniedException;
import com.moviemux.rankingcontent.domain.model.AddedCatalogEntry;
import com.moviemux.rankingcontent.domain.port.AddExistingCatalogEntry;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class AddExistingCatalogEntryPostgresAdapter implements AddExistingCatalogEntry {
  private final NamedParameterJdbcTemplate jdbc;
  private final RankingAuthorIdentities authors;
  private final ProgressionEarning xp;
  private final CollectionRealtimeInvalidations realtime;
  public AddExistingCatalogEntryPostgresAdapter(NamedParameterJdbcTemplate jdbc, RankingAuthorIdentities authors,
      ProgressionEarning xp, CollectionRealtimeInvalidations realtime) {
    this.jdbc=Objects.requireNonNull(jdbc);this.authors=Objects.requireNonNull(authors);
    this.xp=Objects.requireNonNull(xp);this.realtime=Objects.requireNonNull(realtime);
  }
  private record LockedRanking(UUID owner,boolean archived) {}
  private record ExistingEntry(UUID id, boolean removed, UUID token, boolean recoverable) {}
  @Override @Transactional(propagation=Propagation.MANDATORY)
  public AddedCatalogEntry write(UUID rankingId,UUID actorUserId,UUID movieId, String entryDescription) {
    requireAdd(rankingId, actorUserId);
    return linkLocked(rankingId, actorUserId, movieId, entryDescription);
  }
  @Override @Transactional(propagation=Propagation.MANDATORY)
  public AddedCatalogEntry recover(UUID rankingId,UUID actorUserId,UUID movieId,UUID token){
    requireAdd(rankingId,actorUserId);
    var params=new MapSqlParameterSource().addValue("ranking",rankingId).addValue("movie",movieId).addValue("token",token);
    var restored=jdbc.query("""
        update ranking_movie_entry set removed_at=null,removal_token=null,lifecycle_version=lifecycle_version+1
        where ranking_id=:ranking and movie_id=:movie and removal_token=:token
          and removed_at is not null and clock_timestamp()<removed_at+interval '24 hours'
        returning entry_id
        """,params,(row,n)->row.getObject(1,UUID.class));
    if(restored.size()!=1)throw new ExpiredEntryRecoveryException();
    realtime.visible(rankingId);
    return new AddedCatalogEntry(restored.getFirst(),false);
  }
  void requireAdd(UUID rankingId, UUID actorUserId) {
    if(requireAddState(rankingId,actorUserId))throw new ArchivedCatalogEntryException();
  }
  boolean requireAddState(UUID rankingId, UUID actorUserId) {
    var params=Map.of("ranking",Objects.requireNonNull(rankingId),"actor",Objects.requireNonNull(actorUserId));
    var ranks=jdbc.query("select owner_user_id,archived_at from ranking where id=:ranking for update",params,
        (row,n)->new LockedRanking(row.getObject("owner_user_id",UUID.class),row.getObject("archived_at")!=null));
    if(ranks.isEmpty())throw new RankingEntriesDeniedException();
    var members=jdbc.query("""
        select m.active from ranking_membership m
        join user_statistics s on s.user_id=m.user_id and s.consecutive_failed_login_attempts<10
        where m.ranking_id=:ranking and m.user_id=:actor
        for update of m for share of s
        """,params,(row,n)->row.getBoolean("active"));
    if(members.isEmpty() || !members.get(0))throw new RankingEntriesDeniedException();
    var rank=ranks.get(0);
    if(!rank.owner().equals(actorUserId) && !Boolean.TRUE.equals(jdbc.queryForObject("""
        select exists(select 1 from ranking_membership_grant where ranking_id=:ranking and user_id=:actor and capability='ADD_ENTRY')
        """,params,Boolean.class)))throw new RankingEntriesDeniedException();
    return rank.archived();
  }
  AddedCatalogEntry linkLocked(UUID rankingId, UUID actorUserId, UUID movieId, String entryDescription) {
    var params=Map.of("ranking",rankingId,"actor",actorUserId,"movie",Objects.requireNonNull(movieId));
    // No provider call, catalog insert/update, legacy creation usecase, or global notification.
    var movies=jdbc.query("select id from movie where id=:movie for key share",params,(row,n)->row.getObject("id",UUID.class));
    if(movies.isEmpty())throw new RankingEntriesDeniedException();
    var existing=jdbc.query("""
        select entry_id,removed_at,removal_token,clock_timestamp()<removed_at+interval '24 hours' as recoverable
        from ranking_movie_entry where ranking_id=:ranking and movie_id=:movie for update
        """,params,(row,n)->new ExistingEntry(row.getObject("entry_id",UUID.class),
        row.getObject("removed_at")!=null,row.getObject("removal_token",UUID.class),row.getBoolean("recoverable")));
    if(!existing.isEmpty()) {
      var entry=existing.getFirst();
      if(!entry.removed())return new AddedCatalogEntry(entry.id(),false);
      if(entry.recoverable())throw new EntryRecoveryRequiredException(entry.id(),movieId,entry.token());
      if(!Boolean.TRUE.equals(jdbc.queryForObject("select expire_collection_entry_if_due(:ranking,:entry)",
          Map.of("ranking",rankingId,"entry",entry.id()),Boolean.class)))throw new ExpiredEntryRecoveryException();
    }
    var author=authors.getOrCreate(rankingId,actorUserId);
    if(!rankingId.equals(author.rankingId()) || !actorUserId.equals(author.accountId()))throw new RankingEntriesDeniedException();
    UUID entry=UUID.randomUUID(),round=UUID.randomUUID();
    // Start the contextual clock at insertion, not at transaction start before a possible lock wait.
    // One statement shares the exact timestamp between entry and first round.
    jdbc.update("""
        with inserted as (
          insert into ranking_movie_entry(ranking_id,entry_id,movie_id,added_by_author_id,created_at,entry_description)
          values (:ranking,:entry,:movie,:author,clock_timestamp(),:description)
          returning ranking_id,entry_id,created_at
        )
        insert into ranking_movie_round(ranking_id,entry_id,round_id,round_number,description,created_at,revealed)
        select ranking_id,entry_id,:round,1,null,created_at,false from inserted
        """,new MapSqlParameterSource().addValue("ranking",rankingId).addValue("entry",entry)
        .addValue("movie",movieId).addValue("author",author.authorId()).addValue("round",round).addValue("description",entryDescription));
    xp.movieIncluded(actorUserId,movieId);
    realtime.visible(rankingId);
    return new AddedCatalogEntry(entry,true);
  }
}
