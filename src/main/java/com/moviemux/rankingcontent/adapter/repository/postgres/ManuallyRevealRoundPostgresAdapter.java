package com.moviemux.rankingcontent.adapter.repository.postgres;
import com.moviemux.rankingcontent.adapter.realtime.CollectionRealtimeInvalidations;
import com.moviemux.rankingcontent.domain.exception.ArchivedCatalogEntryException;
import com.moviemux.rankingcontent.domain.exception.RankingEntriesDeniedException;
import com.moviemux.rankingcontent.domain.exception.RoundRevealUnavailableException;
import com.moviemux.rankingcontent.domain.model.RoundRevealView;
import com.moviemux.rankingcontent.domain.port.ManuallyRevealRound;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
@Repository
public class ManuallyRevealRoundPostgresAdapter implements ManuallyRevealRound {
  private final NamedParameterJdbcTemplate jdbc;
  private final CollectionRealtimeInvalidations realtime;
  public ManuallyRevealRoundPostgresAdapter(NamedParameterJdbcTemplate jdbc,CollectionRealtimeInvalidations realtime){this.jdbc=jdbc;this.realtime=realtime;}
  // r, e and a are authoritative scoped ranking, entry and author aliases.
  static final String ENTITLEMENT = """
    (r.owner_user_id=:actor
      or exists(select 1 from ranking_membership_grant g where g.ranking_id=r.id and g.user_id=:actor and g.capability='REVEAL_ENTRY')
      or (a.account_id=:actor and exists(select 1 from ranking_membership_grant g
        where g.ranking_id=r.id and g.user_id=:actor and g.capability='REVEAL_OWN_ENTRY')))
    """;
  @Override @Transactional(propagation=Propagation.MANDATORY)
  public RoundRevealView reveal(UUID rank,UUID entry,UUID round,UUID actor){
    var p=Map.of("rank",rank,"entry",entry,"round",round,"actor",actor);
    // Same lock order as automatic detail and entry writes; no ranking lock for outsider.
    var ranks=jdbc.query("""
        select r.archived_at is not null archived from ranking r where r.id=:rank and exists(
          select 1 from ranking_membership m where m.ranking_id=r.id and m.user_id=:actor and m.active
            and (r.owner_user_id=:actor or exists(select 1 from ranking_membership_grant g
              where g.ranking_id=r.id and g.user_id=:actor and g.capability='READ')))
        for update of r
        """,p,(rs,n)->rs.getBoolean("archived"));
    if(ranks.isEmpty())throw new RankingEntriesDeniedException();
    if(jdbc.queryForList("""
        select m.user_id from ranking_membership m join ranking r on r.id=m.ranking_id
        join user_statistics s on s.user_id=m.user_id and s.consecutive_failed_login_attempts<10
        where m.ranking_id=:rank and m.user_id=:actor and m.active
          and (r.owner_user_id=:actor or exists(select 1 from ranking_membership_grant g
            where g.ranking_id=:rank and g.user_id=:actor and g.capability='READ'))
        for update of m for share of s
        """,p,UUID.class).isEmpty())throw new RankingEntriesDeniedException();
    var found=jdbc.query("""
        select t.round_id,t.round_number,t.revealed
        from ranking_movie_round t join ranking_movie_entry e on e.ranking_id=t.ranking_id and e.entry_id=t.entry_id
        join ranking r on r.id=e.ranking_id
        left join ranking_author_identity a on a.ranking_id=e.ranking_id and a.author_id=e.added_by_author_id
        where t.ranking_id=:rank and t.entry_id=:entry and t.round_id=:round and e.removed_at is null
          and
        """+ENTITLEMENT+" for update of e,t",p,(rs,n)->new RoundRevealView(
          rs.getObject("round_id",UUID.class),rs.getLong("round_number"),rs.getObject("revealed",Boolean.class)));
    if(found.isEmpty())throw new RankingEntriesDeniedException();
    if(ranks.getFirst())throw new ArchivedCatalogEntryException();
    var current=found.getFirst();
    if(current.revealed()==null)throw new RoundRevealUnavailableException();
    if(Boolean.TRUE.equals(current.revealed()))return current;
    if(jdbc.update("""
        update ranking_movie_round set revealed=true
        where ranking_id=:rank and entry_id=:entry and round_id=:round and revealed=false
        """,p)!=1)throw new RankingEntriesDeniedException();
    realtime.visible(rank);
    return new RoundRevealView(current.roundId(),current.roundNumber(),true);
  }
}
