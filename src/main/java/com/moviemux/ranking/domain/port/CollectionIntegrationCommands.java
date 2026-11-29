package com.moviemux.ranking.domain.port;
import com.moviemux.ranking.domain.model.CollectionIntegrationStatus;
import java.util.UUID;
public interface CollectionIntegrationCommands {
  CollectionIntegrationStatus status(UUID ranking, UUID owner);
  CollectionIntegrationStatus configureDiscord(UUID ranking, UUID owner, String webhook);
  CollectionIntegrationStatus disconnectDiscord(UUID ranking, UUID owner);
}
