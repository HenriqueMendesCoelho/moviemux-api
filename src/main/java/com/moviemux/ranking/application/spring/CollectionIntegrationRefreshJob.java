package com.moviemux.ranking.application.spring;
import com.moviemux.ranking.domain.port.DispatchCollectionIntegrationRefresh;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name="moviemux.collection-discord.enabled",havingValue="true")
public class CollectionIntegrationRefreshJob {
  private final DispatchCollectionIntegrationRefresh refresh;
  public CollectionIntegrationRefreshJob(DispatchCollectionIntegrationRefresh refresh) { this.refresh = refresh; }
  @Scheduled(initialDelay=10000,fixedDelayString="PT15S")
  public void dispatch() { refresh.dispatchBatch(); }
}
