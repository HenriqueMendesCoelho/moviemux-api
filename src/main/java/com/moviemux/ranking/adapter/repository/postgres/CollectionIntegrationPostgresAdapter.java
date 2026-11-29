package com.moviemux.ranking.adapter.repository.postgres;

import com.moviemux.ranking.domain.exception.*;
import com.moviemux.ranking.domain.model.CollectionIntegrationStatus;
import com.moviemux.ranking.domain.model.CollectionIntegrationDiagnostics;
import com.moviemux.ranking.domain.port.CollectionIntegrationCommands;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class CollectionIntegrationPostgresAdapter implements CollectionIntegrationCommands {
  private final JdbcTemplate jdbc;
  private final String key;
  private final boolean dispatchEnabled;
  public CollectionIntegrationPostgresAdapter(JdbcTemplate jdbc,
      @Value("${MOVIEMUX_COLLECTION_INTEGRATION_KEY:}") String key,
      @Value("${moviemux.collection-discord.enabled:false}") boolean dispatchEnabled) {
    this.jdbc = jdbc; this.key = key; this.dispatchEnabled=dispatchEnabled;
  }
  private record Owner(UUID user, boolean archived) {}
  private Owner requireOwner(UUID ranking, UUID actor, boolean mutation) {
    var owners = jdbc.query("select owner_user_id,archived_at from ranking where id=? for update",
        (rs, n) -> new Owner(rs.getObject(1, UUID.class), rs.getObject(2) != null), ranking);
    if (owners.isEmpty() || !actor.equals(owners.getFirst().user())) throw new RankingAccessDeniedException();
    var membership = jdbc.query("select active from ranking_membership where ranking_id=? and user_id=? for update",
        (rs,n) -> rs.getBoolean(1), ranking, actor);
    if (membership.isEmpty() || !membership.getFirst()) throw new RankingAccessDeniedException();
    if (!Boolean.TRUE.equals(jdbc.queryForObject(
        "select exists(select 1 from user_statistics where user_id=? and consecutive_failed_login_attempts<10)",Boolean.class,actor)))
      throw new RankingAccessDeniedException();
    if (mutation && owners.getFirst().archived()) throw new RankingArchivedReadOnlyException();
    return owners.getFirst();
  }
  @Override
  public CollectionIntegrationDiagnostics diagnostics(UUID ranking,UUID owner) {
    var current=requireOwner(ranking,owner,false);
    boolean configured=Boolean.TRUE.equals(jdbc.queryForObject(
        "select exists(select 1 from collection_integration where ranking_id=? and provider='DISCORD')",
        Boolean.class,ranking));
    return jdbc.queryForObject("""
        select count(*) filter(where q.attempts<8 and q.creation_claim is null) pending,
          count(*) filter(where q.attempts>=8 and q.creation_claim is null) exhausted,
          count(*) filter(where q.creation_claim is not null) reserved
        from collection_integration_refresh q join collection_integration c
          on c.ranking_id=q.ranking_id and c.provider=q.provider and c.revision=q.revision
        join ranking_movie_round t on t.ranking_id=q.ranking_id and t.round_id=q.round_id and t.revealed is true
        where q.ranking_id=? and q.provider='DISCORD'
        """,(rs,n)->new CollectionIntegrationDiagnostics(configured,dispatchEnabled&&!current.archived(),
          rs.getLong("pending"),rs.getLong("exhausted"),rs.getLong("reserved")),ranking);
  }
  public CollectionIntegrationStatus status(UUID ranking, UUID owner) {
    requireOwner(ranking, owner, false);
    boolean configured = Boolean.TRUE.equals(jdbc.queryForObject(
        "select exists(select 1 from collection_integration where ranking_id=? and provider='DISCORD')",
        Boolean.class, ranking));
    return new CollectionIntegrationStatus("DISCORD", configured);
  }
  public CollectionIntegrationStatus configureDiscord(UUID ranking, UUID owner, String webhook) {
    requireOwner(ranking, owner, true);
    UUID revision = UUID.randomUUID();
    byte[] encrypted;
    try { encrypted = new CollectionIntegrationSecret(key).encryptDiscord(ranking, revision, webhook); }
    catch (IllegalArgumentException invalid) {
      throw new CollectionIntegrationException(CollectionIntegrationException.Reason.INVALID_WEBHOOK);
    } catch (IllegalStateException unavailable) {
      throw new CollectionIntegrationException(CollectionIntegrationException.Reason.KEY_UNAVAILABLE);
    }
    // Same ranking lock serializes configuration, rotation and ownership changes.
    jdbc.update("delete from collection_integration where ranking_id=? and provider='DISCORD'", ranking);
    jdbc.update("insert into collection_integration(ranking_id,provider,revision,encrypted_secret) values (?,'DISCORD',?,?)",
        ranking, revision, encrypted);
    return new CollectionIntegrationStatus("DISCORD", true);
  }
  public CollectionIntegrationStatus disconnectDiscord(UUID ranking, UUID owner) {
    requireOwner(ranking, owner, true);
    jdbc.update("delete from collection_integration where ranking_id=? and provider='DISCORD'", ranking);
    return new CollectionIntegrationStatus("DISCORD", false);
  }
}
