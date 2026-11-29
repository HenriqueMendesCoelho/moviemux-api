package com.moviemux.ranking.domain.usecase;
import com.moviemux.ranking.domain.model.*;
import java.util.UUID;
public interface CollectionIntegrationsUseCase {
  CollectionIntegrationDiagnostics diagnostics(RankingActor actor,UUID ranking);
  CollectionIntegrationStatus status(RankingActor actor, UUID ranking);
  CollectionIntegrationStatus configureDiscord(RankingActor actor, UUID ranking, String webhook);
  CollectionIntegrationStatus disconnectDiscord(RankingActor actor, UUID ranking);
}
