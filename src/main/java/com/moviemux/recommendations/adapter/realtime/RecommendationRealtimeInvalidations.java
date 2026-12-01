package com.moviemux.recommendations.adapter.realtime;

import com.moviemux.adapter.core.effects.AfterCommitEffects;
import jakarta.annotation.PreDestroy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Best-effort generic own-account hints after committed recommendation mutations. */
@Component
public class RecommendationRealtimeInvalidations {
  private final AfterCommitEffects effects;
  private final URI base;
  private final String key;
  private final boolean enabled;
  private final HttpClient client;
  private final ThreadPoolExecutor delivery;

  public RecommendationRealtimeInvalidations(AfterCommitEffects effects,
      @Value("${moviemux.recommendations.realtime.enabled:false}") boolean flag,
      @Value("${socket.io.api.url:}") String configuredBase,
      @Value("${socket.io.api.key:}") String key) {
    this.effects=effects;
    this.base=baseUri(configuredBase);
    this.key=key;
    this.enabled=flag && base!=null && key!=null && key.startsWith("Kb.") && key.length()>3
        && key.length()<=4096 && key.chars().noneMatch(value->value<=32||value==127);
    this.client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
        .followRedirects(HttpClient.Redirect.NEVER).build();
    this.delivery=new ThreadPoolExecutor(1,1,0L,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(128),
        task->{var thread=new Thread(task,"recommendation-realtime");thread.setDaemon(true);return thread;},
        new ThreadPoolExecutor.DiscardPolicy());
  }

  private static URI baseUri(String configured) {
    try {
      var candidate=URI.create(configured);
      if(!("http".equals(candidate.getScheme())||"https".equals(candidate.getScheme()))
          ||candidate.getHost()==null||candidate.getUserInfo()!=null||candidate.getQuery()!=null
          ||candidate.getFragment()!=null) return null;
      return URI.create(candidate.toString().replaceAll("/+$","")+"/");
    } catch(RuntimeException invalid){return null;}
  }

  public boolean enabled(){return enabled;}

  /** Invoke only after an actual authorized change in the current transaction. */
  public void changed(UUID... accounts){
    if(!enabled||accounts==null||!TransactionSynchronizationManager.isActualTransactionActive()
        ||!TransactionSynchronizationManager.isSynchronizationActive()) return;
    var pending=TransactionSynchronizationManager.getSynchronizations().stream()
        .filter(DispatchMarker.class::isInstance).map(DispatchMarker.class::cast)
        .findFirst().orElse(null);
    if(pending==null){
      pending=new DispatchMarker();
      TransactionSynchronizationManager.registerSynchronization(pending);
      var snapshot=pending;
      effects.submit("recommendation realtime invalidation",()->snapshot.accounts.forEach(account->delivery.execute(()->send(account))));
    }
    for(UUID account:accounts)if(account!=null&&pending.accounts.size()<128)pending.accounts.add(account);
  }

  private void send(UUID accountId){
    try {
      URI target=base.resolve("api/v1/recommendations/accounts/"+accountId+"/invalidate");
      var request=HttpRequest.newBuilder(target).timeout(Duration.ofSeconds(2))
          .header("Authorization","Bearer "+key).header("Content-Type","application/json")
          .header("Accept","application/json").POST(HttpRequest.BodyPublishers.ofString("{}")).build();
      // Do not consume or log response content; no replay/retry on failure.
      var response=client.send(request,HttpResponse.BodyHandlers.ofInputStream());
      try(var body=response.body()) { /* intentionally discard */ }
    } catch(InterruptedException interrupted){Thread.currentThread().interrupt();}
      catch(Exception unavailable){/* REST polling remains authoritative. */}
  }

  /** Transaction-local marker: one set per active synchronization context (including batch commands). */
  private static final class DispatchMarker implements TransactionSynchronization {
    private final Set<UUID> accounts=new LinkedHashSet<>();
  }

  @PreDestroy public void stop(){delivery.shutdownNow();client.shutdownNow();}
}
