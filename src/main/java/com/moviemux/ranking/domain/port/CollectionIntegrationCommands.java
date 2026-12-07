package com.moviemux.ranking.domain.port;
import com.moviemux.ranking.domain.model.CollectionIntegrationStatus;
import com.moviemux.ranking.domain.model.CollectionDiscordPresentation;
import com.moviemux.ranking.domain.model.CollectionIntegrationDiagnostics;
import com.moviemux.ranking.domain.model.CollectionDiscordBackfill;
import java.util.List;
import java.util.UUID;
public interface CollectionIntegrationCommands {
  CollectionIntegrationDiagnostics diagnostics(UUID ranking,UUID owner);
  CollectionDiscordBackfill.Page previewDiscordBackfill(UUID ranking, UUID owner, int limit, UUID after, UUID entryId);
  CollectionDiscordBackfill.Result queueDiscordBackfill(UUID ranking, UUID owner, UUID revision,
      List<UUID> roundIds, CollectionDiscordBackfill.Mode mode);
  CollectionDiscordPresentation presentation(UUID ranking, UUID owner);
  CollectionDiscordPresentation configurePresentation(UUID ranking, UUID owner, CollectionDiscordPresentation presentation);
  CollectionIntegrationStatus status(UUID ranking, UUID owner);
  CollectionIntegrationStatus configureDiscord(UUID ranking, UUID owner, String webhook);
  CollectionIntegrationStatus disconnectDiscord(UUID ranking, UUID owner);
}
