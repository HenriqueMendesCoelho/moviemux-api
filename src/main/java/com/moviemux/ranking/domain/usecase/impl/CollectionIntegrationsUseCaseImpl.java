package com.moviemux.ranking.domain.usecase.impl;
import com.moviemux.ranking.domain.exception.RankingAccessDeniedException;
import com.moviemux.ranking.domain.model.*;
import com.moviemux.ranking.domain.port.CollectionIntegrationCommands;
import com.moviemux.ranking.domain.usecase.CollectionIntegrationsUseCase;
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
