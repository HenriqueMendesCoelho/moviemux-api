package com.moviemux.ranking.adapter.repository.postgres;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import javax.sql.DataSource;

/** Explicit, offline, operator-only adoption after the existing cutover reconciles. */
final class LegacyDiscordIntegrationImport {
  private final JdbcTemplate jdbc;
  private final TransactionTemplate transaction;
  LegacyDiscordIntegrationImport(DataSource source) {
    jdbc = new JdbcTemplate(source);
    transaction = new TransactionTemplate(new DataSourceTransactionManager(source));
  }
  int execute(UUID owner, UUID collection, String key, String webhook) {
    UUID revision = UUID.randomUUID();
    byte[] encrypted = new CollectionIntegrationSecret(key).encryptDiscord(collection,revision,webhook);
    return transaction.execute(status -> {
      // Lock the immutable cutover binding first; no other ranking may adopt the old global webhook.
      var phase = jdbc.query("select phase,owner_user_id,ranking_id from legacy_board_cutover where singleton for update",
          (rs,n) -> "ACTIVE".equals(rs.getString(1)) && owner.equals(rs.getObject(2,UUID.class))
              && collection.equals(rs.getObject(3,UUID.class)));
      if (phase.isEmpty() || !phase.getFirst()) throw new IllegalStateException("cutover.discord_binding_mismatch");
      var destination = jdbc.query("select owner_user_id,visibility,archived_at from ranking where id=? for update",
          (rs,n) -> owner.equals(rs.getObject(1,UUID.class)) && "PRIVATE".equals(rs.getString(2))
              && rs.getObject(3) == null,collection);
      if (destination.isEmpty() || !destination.getFirst()) throw new IllegalStateException("cutover.discord_binding_mismatch");
      if (Boolean.TRUE.equals(jdbc.queryForObject(
          "select exists(select 1 from collection_integration where ranking_id=? and provider='DISCORD')",
          Boolean.class,collection))) throw new IllegalStateException("cutover.discord_already_configured");
      // Fail rather than silently ignore an unexpected legacy ID.
      if (Boolean.TRUE.equals(jdbc.queryForObject("""
          select exists(select 1 from movie_discord d join legacy_ranking_movie_map m on m.legacy_movie_id=d.movie_id
            where m.ranking_id=? and d.message_id is not null and d.message_id !~ '^[0-9]{17,20}$')
          """,Boolean.class,collection))) throw new IllegalStateException("cutover.discord_invalid_legacy_message");
      jdbc.update("insert into collection_integration(ranking_id,provider,revision,encrypted_secret) values (?,'DISCORD',?,?)",
          collection,revision,encrypted);
      return jdbc.update("""
          insert into collection_integration_message(ranking_id,provider,revision,round_id,remote_message_id)
          select m.ranking_id,'DISCORD',?,m.live_round_id,d.message_id
          from legacy_ranking_movie_map m join movie_discord d on d.movie_id=m.legacy_movie_id
          where m.ranking_id=? and m.purged_at is null and d.message_id is not null
          """,revision,collection);
    });
  }
}
