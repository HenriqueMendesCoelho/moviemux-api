package com.moviemux.ranking.adapter.repository.postgres;

import com.moviemux.ranking.domain.exception.*;
import com.moviemux.ranking.domain.model.CollectionIntegrationStatus;
import com.moviemux.ranking.domain.model.CollectionDiscordPresentation;
import com.moviemux.ranking.domain.model.CollectionIntegrationDiagnostics;
import com.moviemux.ranking.domain.model.CollectionDiscordBackfill.*;
import com.moviemux.ranking.domain.port.CollectionIntegrationCommands;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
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
  @Autowired
  public CollectionIntegrationPostgresAdapter(JdbcTemplate jdbc,
      @Value("${MOVIEMUX_COLLECTION_INTEGRATION_KEY:}") String key,
      @Value("${moviemux.collection-discord.enabled:false}") boolean dispatchEnabled,
      @Value("${scheduling.enabled:false}") boolean schedulingEnabled) {
    this.jdbc = jdbc; this.key = key; this.dispatchEnabled=dispatchEnabled && schedulingEnabled;
  }
  // Explicit synthetic fixture constructor; Spring uses both live dispatch flags.
  public CollectionIntegrationPostgresAdapter(JdbcTemplate jdbc,String key,boolean dispatchEnabled) {
    this(jdbc,key,dispatchEnabled,true);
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
    boolean enabled=configured && dispatchEnabled && !current.archived() && keyAvailable()
        && "ACTIVE".equals(jdbc.queryForObject("select current_legacy_board_phase()",String.class));
    return jdbc.queryForObject("""
        select count(*) filter(where q.attempts<8 and q.creation_claim is null) pending,
          count(*) filter(where q.attempts>=8 and q.creation_claim is null) exhausted,
          count(*) filter(where q.creation_claim is not null) reserved
        from collection_integration_refresh q join collection_integration c
          on c.ranking_id=q.ranking_id and c.provider=q.provider and c.revision=q.revision
        join ranking_movie_round t on t.ranking_id=q.ranking_id and t.round_id=q.round_id and t.revealed is true
        where q.ranking_id=? and q.provider='DISCORD'
        """,(rs,n)->new CollectionIntegrationDiagnostics(configured,enabled,
          rs.getLong("pending"),rs.getLong("exhausted"),rs.getLong("reserved")),ranking);
  }
  // No rating or provider message identifier is selected. Concealed rounds return a neutral status.
  private static final String ACTIVE_ROUND_STATE = """
      select r.round_id,e.entry_id,
        coalesce(nullif(m.portuguese_title,''),nullif(m.english_title,''),'Movie') as title,
        r.round_number,coalesce(r.revealed,false) as revealed,
        (msg.remote_message_id is not null) as mapped,q.attempts,(q.creation_claim is not null) as claimed
      from ranking_movie_round r
      join ranking_movie_entry e on e.ranking_id=r.ranking_id and e.entry_id=r.entry_id
      join movie m on m.id=e.movie_id
      join collection_integration c on c.ranking_id=r.ranking_id and c.provider='DISCORD' and c.revision=?
      left join collection_integration_message msg on msg.ranking_id=c.ranking_id and msg.provider=c.provider
        and msg.revision=c.revision and msg.round_id=r.round_id
      left join collection_integration_refresh q on q.ranking_id=c.ranking_id and q.provider=c.provider
        and q.revision=c.revision and q.round_id=r.round_id
      where r.ranking_id=? and e.removed_at is null
      """;

  private record RoundState(UUID roundId, UUID entryId, String title, long number, boolean revealed,
      boolean mapped, Integer attempts, boolean claimed) {
    Status status() {
      if (!revealed) return Status.CONCEALED;
      if (claimed) return Status.UNCERTAIN;
      if (attempts != null) return attempts >= 8 ? Status.EXHAUSTED : Status.QUEUED;
      return mapped ? Status.SYNCED : Status.UNSENT;
    }
    Item item() { return new Item(roundId, entryId, title, number, status()); }
  }

  private static RoundState roundState(ResultSet rs, int n) throws SQLException {
    return new RoundState(rs.getObject("round_id", UUID.class), rs.getObject("entry_id", UUID.class),
        rs.getString("title"), rs.getLong("round_number"), rs.getBoolean("revealed"),
        rs.getBoolean("mapped"), rs.getObject("attempts", Integer.class), rs.getBoolean("claimed"));
  }

  private UUID currentRevision(UUID ranking) {
    return jdbc.query("select revision from collection_integration where ranking_id=? and provider='DISCORD'",
        (rs,n) -> rs.getObject(1, UUID.class), ranking).stream().findFirst().orElse(null);
  }

  private boolean keyAvailable() {
    try { new CollectionIntegrationSecret(key); return true; }
    catch (IllegalStateException unavailable) { return false; }
  }

  @Override
  public Page previewDiscordBackfill(UUID ranking, UUID owner, int limit, UUID after, UUID entryId) {
    Owner current = requireOwner(ranking, owner, false);
    UUID revision = currentRevision(ranking);
    if (revision == null) return new Page(null, false, List.of(), null);
    boolean enabled = !current.archived() && dispatchEnabled && keyAvailable()
        && "ACTIVE".equals(jdbc.queryForObject("select current_legacy_board_phase()", String.class));
    List<RoundState> rows = jdbc.query(ACTIVE_ROUND_STATE + """
        and (cast(? as uuid) is null or r.round_id>cast(? as uuid))
        and (cast(? as uuid) is null or e.entry_id=cast(? as uuid))
        order by r.round_id limit ?
        """, CollectionIntegrationPostgresAdapter::roundState, revision, ranking,
        after, after, entryId, entryId, limit + 1);
    int count = Math.min(limit, rows.size());
    UUID next = rows.size() > limit ? rows.get(count - 1).roundId() : null;
    return new Page(revision, enabled, rows.subList(0, count).stream().map(RoundState::item).toList(), next);
  }

  @Override
  public Result queueDiscordBackfill(UUID ranking, UUID owner, UUID revision, List<UUID> roundIds, Mode mode) {
    // Dispatcher locks phase before the ranking; use the same order for concurrent rotation/reveal.
    String phase = jdbc.queryForObject("select lock_legacy_board_phase()", String.class);
    requireOwner(ranking, owner, true);
    UUID current = currentRevision(ranking);
    if (current == null) throw failure(CollectionIntegrationException.Reason.NOT_CONFIGURED);
    if (!current.equals(revision)) throw failure(CollectionIntegrationException.Reason.STALE_REVISION);
    if (!dispatchEnabled || !"ACTIVE".equals(phase))
      throw failure(CollectionIntegrationException.Reason.DISPATCH_DISABLED);
    if (!keyAvailable()) throw failure(CollectionIntegrationException.Reason.KEY_UNAVAILABLE);

    List<Outcome> results = new ArrayList<>(roundIds.size());
    for (UUID round : roundIds) {
      var found = findRound(ranking, revision, round);
      if (found == null) {
        results.add(new Outcome(round, ResultStatus.NOT_ELIGIBLE));
        continue;
      }
      ResultStatus result = queueRound(ranking, revision, found, mode);
      // A concealed vote can trigger work. Never reveal its presence or outcome from this endpoint.
      if (!found.revealed() && mode != Mode.RETRY_FAILED) result = ResultStatus.CONCEALED_ACCEPTED;
      results.add(new Outcome(round, result));
    }
    return new Result(revision, results);
  }

  private RoundState findRound(UUID ranking, UUID revision, UUID round) {
    return jdbc.query(ACTIVE_ROUND_STATE + " and r.round_id=?",
        CollectionIntegrationPostgresAdapter::roundState, revision, ranking, round)
        .stream().findFirst().orElse(null);
  }

  private ResultStatus queueRound(UUID ranking, UUID revision, RoundState state, Mode mode) {
    if (mode == Mode.RETRY_FAILED) {
      // Concealed state is deliberately not exposed or manually retried.
      if (!state.revealed()) return ResultStatus.NOT_ELIGIBLE;
      if (state.claimed()) return ResultStatus.UNCERTAIN;
      if (state.attempts() == null) return ResultStatus.NOT_ELIGIBLE;
      if (state.attempts() < 8) return ResultStatus.ALREADY_QUEUED;
      int reset = jdbc.update("""
          update collection_integration_refresh
          set generation=generation+1,attempts=0,due_at=clock_timestamp(),mention_role_id=null
          where ranking_id=? and provider='DISCORD' and revision=? and round_id=?
            and attempts>=8 and creation_claim is null
          """, ranking, revision, state.roundId());
      return reset == 1 ? ResultStatus.QUEUED : observedOutcome(ranking, revision, state.roundId());
    }
    if (mode == Mode.REFRESH_EXISTING && !state.mapped()) return ResultStatus.NOT_ELIGIBLE;
    if (state.claimed()) return ResultStatus.UNCERTAIN;
    if (state.attempts() != null)
      return state.attempts() >= 8 ? ResultStatus.EXHAUSTED : ResultStatus.ALREADY_QUEUED;
    if (mode == Mode.SEND_MISSING && state.mapped()) return ResultStatus.ALREADY_SYNCED;

    // Do not overwrite a pending generation or a creation claim even if an automatic trigger races.
    int inserted = jdbc.update("""
        insert into collection_integration_refresh(ranking_id,provider,revision,round_id)
        values (?,'DISCORD',?,?)
        on conflict(ranking_id,provider,revision,round_id) do nothing
        """, ranking, revision, state.roundId());
    return inserted == 1 ? ResultStatus.QUEUED : observedOutcome(ranking, revision, state.roundId());
  }

  private ResultStatus observedOutcome(UUID ranking, UUID revision, UUID round) {
    RoundState state = findRound(ranking, revision, round);
    if (state == null) return ResultStatus.NOT_ELIGIBLE;
    if (state.claimed()) return ResultStatus.UNCERTAIN;
    if (state.attempts() != null)
      return state.attempts() >= 8 ? ResultStatus.EXHAUSTED : ResultStatus.ALREADY_QUEUED;
    return state.mapped() ? ResultStatus.ALREADY_SYNCED : ResultStatus.NOT_ELIGIBLE;
  }

  private static CollectionIntegrationException failure(CollectionIntegrationException.Reason reason) {
    return new CollectionIntegrationException(reason);
  }

  @Override
  public CollectionDiscordPresentation presentation(UUID ranking, UUID owner) {
    requireOwner(ranking, owner, false);
    return readPresentation(ranking);
  }
  private CollectionDiscordPresentation readPresentation(UUID ranking) {
    return jdbc.query("select role_id,bot_name from collection_integration where ranking_id=? and provider='DISCORD'",
        (rs,n)->new CollectionDiscordPresentation(rs.getString(1),rs.getString(2)),ranking)
        .stream().findFirst().orElseThrow(()->failure(CollectionIntegrationException.Reason.NOT_CONFIGURED));
  }
  @Override
  public CollectionDiscordPresentation configurePresentation(UUID ranking,UUID owner,CollectionDiscordPresentation presentation) {
    requireOwner(ranking,owner,true);
    var previous=readPresentation(ranking);
    int updated=jdbc.update("""
        update collection_integration set role_id=?,bot_name=?
        where ranking_id=? and provider='DISCORD'
        """,presentation.roleId(),presentation.botName(),ranking);
    if(updated!=1)throw failure(CollectionIntegrationException.Reason.NOT_CONFIGURED);
    // Any role change invalidates older announcement eligibility (including clear/re-add).
    // Never create jobs, retry sends or modify known message mappings for a settings change.
    if(!java.util.Objects.equals(previous.roleId(),presentation.roleId()))
      jdbc.update("""
          update collection_integration_refresh set mention_role_id=null
          where ranking_id=? and provider='DISCORD' and mention_role_id is not null
          """,ranking);
    return readPresentation(ranking);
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
