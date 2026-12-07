package com.moviemux.ranking.domain.usecase.impl;
import com.moviemux.ranking.domain.exception.RankingAccessDeniedException;
import com.moviemux.ranking.domain.exception.CollectionIntegrationException;
import com.moviemux.ranking.domain.model.*;
import com.moviemux.ranking.domain.port.CollectionIntegrationCommands;
import com.moviemux.ranking.domain.usecase.CollectionIntegrationsUseCase;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class CollectionIntegrationsUseCaseImpl implements CollectionIntegrationsUseCase {
  private final CollectionIntegrationCommands commands;
  public CollectionIntegrationsUseCaseImpl(CollectionIntegrationCommands commands) { this.commands = commands; }
  private UUID currentActor(RankingActor actor, UUID ranking) {
    if (actor == null || !actor.accountEnabled() || ranking == null) throw new RankingAccessDeniedException();
    return actor.userId();
  }
  public CollectionIntegrationDiagnostics diagnostics(RankingActor actor,UUID ranking){
    return commands.diagnostics(ranking,currentActor(actor,ranking));
  }
  public CollectionDiscordBackfill.Page previewDiscordBackfill(RankingActor actor, UUID ranking,
      int limit, UUID after, UUID entryId) {
    UUID owner = currentActor(actor, ranking);
    if (limit < 1 || limit > 50) throw invalidBackfill();
    return commands.previewDiscordBackfill(ranking, owner, limit, after, entryId);
  }
  public CollectionDiscordBackfill.Result queueDiscordBackfill(RankingActor actor, UUID ranking,
      UUID revision, List<UUID> roundIds, CollectionDiscordBackfill.Mode mode) {
    UUID owner = currentActor(actor, ranking);
    if (revision == null || mode == null || roundIds == null || roundIds.isEmpty()
        || roundIds.size() > 50 || roundIds.stream().anyMatch(Objects::isNull)
        || new HashSet<>(roundIds).size() != roundIds.size()) throw invalidBackfill();
    return commands.queueDiscordBackfill(ranking, owner, revision, List.copyOf(roundIds), mode);
  }
  private static CollectionIntegrationException invalidBackfill() {
    return new CollectionIntegrationException(CollectionIntegrationException.Reason.INVALID_BACKFILL);
  }
  public CollectionDiscordPresentation presentation(RankingActor actor, UUID ranking) {
    return commands.presentation(ranking, currentActor(actor, ranking));
  }
  public CollectionDiscordPresentation configurePresentation(RankingActor actor, UUID ranking,
      CollectionDiscordPresentation presentation) {
    UUID owner=currentActor(actor,ranking);
    if (presentation == null)
      throw new CollectionIntegrationException(CollectionIntegrationException.Reason.INVALID_PRESENTATION);
    return commands.configurePresentation(ranking, owner, presentation);
  }
  public CollectionIntegrationStatus status(RankingActor actor, UUID ranking) {
    return commands.status(ranking, currentActor(actor, ranking));
  }
  public CollectionIntegrationStatus configureDiscord(RankingActor actor, UUID ranking, String webhook) {
    return commands.configureDiscord(ranking, currentActor(actor, ranking), webhook);
  }
  public CollectionIntegrationStatus disconnectDiscord(RankingActor actor, UUID ranking) {
    return commands.disconnectDiscord(ranking, currentActor(actor, ranking));
  }
}
