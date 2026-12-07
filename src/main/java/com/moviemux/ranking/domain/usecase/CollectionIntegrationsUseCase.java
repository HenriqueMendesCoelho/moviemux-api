package com.moviemux.ranking.domain.usecase;
import com.moviemux.ranking.domain.model.*;
import java.util.List;
import java.util.UUID;
public interface CollectionIntegrationsUseCase {
  CollectionIntegrationDiagnostics diagnostics(RankingActor actor,UUID ranking);
  CollectionDiscordBackfill.Page previewDiscordBackfill(RankingActor actor, UUID ranking, int limit, UUID after, UUID entryId);
  CollectionDiscordBackfill.Result queueDiscordBackfill(RankingActor actor, UUID ranking, UUID revision,
      List<UUID> roundIds, CollectionDiscordBackfill.Mode mode);
  CollectionDiscordPresentation presentation(RankingActor actor, UUID ranking);
  CollectionDiscordPresentation configurePresentation(RankingActor actor, UUID ranking, CollectionDiscordPresentation presentation);
  CollectionIntegrationStatus status(RankingActor actor, UUID ranking);
  CollectionIntegrationStatus configureDiscord(RankingActor actor, UUID ranking, String webhook);
  CollectionIntegrationStatus disconnectDiscord(RankingActor actor, UUID ranking);
}
