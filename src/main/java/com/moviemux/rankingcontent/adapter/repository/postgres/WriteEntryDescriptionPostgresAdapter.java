package com.moviemux.rankingcontent.adapter.repository.postgres;
import com.moviemux.rankingcontent.adapter.realtime.CollectionRealtimeInvalidations;
import com.moviemux.rankingcontent.domain.exception.RankingEntriesDeniedException;
import com.moviemux.rankingcontent.domain.exception.ArchivedCatalogEntryException;
import com.moviemux.rankingcontent.domain.port.WriteEntryDescription;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
@Repository
public class WriteEntryDescriptionPostgresAdapter implements WriteEntryDescription {
  private final NamedParameterJdbcTemplate jdbc;
  private final AddExistingCatalogEntryPostgresAdapter entries;
  private final CollectionRealtimeInvalidations realtime;
  public WriteEntryDescriptionPostgresAdapter(NamedParameterJdbcTemplate jdbc, AddExistingCatalogEntryPostgresAdapter entries,CollectionRealtimeInvalidations realtime){
    this.jdbc=jdbc;this.entries=entries;this.realtime=realtime;
  }
  @Override public void write(UUID rankingId,UUID entryId,UUID actorId,String description){
    // Same ranking/member lock order as add/remove. Require current owner or ADD_ENTRY;
    // the additional author and READ predicates below narrow non-owner edit authority.
    boolean archived=entries.requireAddState(rankingId,actorId);
    var params=new MapSqlParameterSource().addValue("ranking",rankingId).addValue("entry",entryId)
        .addValue("actor",actorId).addValue("description",description);
    var allowed=jdbc.query("""
        select e.entry_description
        from ranking_movie_entry e join ranking r on r.id=e.ranking_id
        left join ranking_author_identity a on a.ranking_id=e.ranking_id and a.author_id=e.added_by_author_id
        where e.ranking_id=:ranking and e.entry_id=:entry and e.removed_at is null
          and (r.owner_user_id=:actor or (a.account_id=:actor and exists(
            select 1 from ranking_membership_grant g where g.ranking_id=:ranking
              and g.user_id=:actor and g.capability='READ')))
        for update of e
        """,params,(row,n)->row.getString("entry_description"));
    if(allowed.isEmpty())throw new RankingEntriesDeniedException();
    if(archived)throw new ArchivedCatalogEntryException();
    if(jdbc.update("""
        update ranking_movie_entry set entry_description=:description
        where ranking_id=:ranking and entry_id=:entry and removed_at is null
        """,params)!=1)throw new RankingEntriesDeniedException();
    if(!java.util.Objects.equals(allowed.getFirst(),description))realtime.visible(rankingId);
  }
}
