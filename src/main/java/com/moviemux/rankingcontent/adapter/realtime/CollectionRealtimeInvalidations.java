package com.moviemux.rankingcontent.adapter.realtime;

import com.moviemux.adapter.core.effects.AfterCommitEffects;
import jakarta.annotation.PreDestroy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Best-effort hints for actual committed visible state. Never accept content/actor metadata. */
@Component
public class CollectionRealtimeInvalidations {
  private final AfterCommitEffects effects;
  private final NamedParameterJdbcTemplate jdbc;
  private final URI base;
  private final String key;
  private final boolean enabled;
  private final HttpClient client;
  private final ThreadPoolExecutor delivery;

  public CollectionRealtimeInvalidations(AfterCommitEffects effects,NamedParameterJdbcTemplate jdbc,
      @Value("${moviemux.collection-realtime.enabled:false}") boolean flag,
      @Value("${socket.io.api.url:}") String configuredBase,
      @Value("${socket.io.api.key:}") String key) {
    this.effects=effects;
    this.jdbc=jdbc;
    this.base=baseUri(configuredBase);
    this.key=key;
    this.enabled=flag && base!=null && key!=null && key.startsWith("Kb.") && key.length()>3
        && key.length()<=4096 && key.chars().noneMatch(value->value<=32||value==127);
    this.client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
        .followRedirects(HttpClient.Redirect.NEVER).build();
    this.delivery=new ThreadPoolExecutor(1,1,0L,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(128),
        task->{var thread=new Thread(task,"collection-realtime");thread.setDaemon(true);return thread;},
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

  /** Must be invoked under the existing transaction's authoritative ranking lock. */
  public void visible(UUID rankingId){
    if(!enabled||rankingId==null||!TransactionSynchronizationManager.isActualTransactionActive()
        ||!TransactionSynchronizationManager.isSynchronizationActive()) return;
    var pending=TransactionSynchronizationManager.getSynchronizations().stream()
        .filter(DispatchMarker.class::isInstance).map(DispatchMarker.class::cast)
        .findFirst().orElse(null);
    if(pending==null){
      pending=new DispatchMarker();
      TransactionSynchronizationManager.registerSynchronization(pending);
      var snapshot=pending;
      effects.submit("collection realtime invalidation",()->snapshot.ranks.forEach(rank->delivery.execute(()->send(rank))));
    }
    if(pending.ranks.size()<128)pending.ranks.add(rankingId);
  }

  /** For a rating-copy destination, rank locks serialize all disclosure changes. */
  public void revealedRating(UUID rankingId,UUID roundId){
    if(!enabled||!TransactionSynchronizationManager.isActualTransactionActive()
        ||!TransactionSynchronizationManager.isSynchronizationActive())return;
    boolean revealed=Boolean.TRUE.equals(jdbc.queryForObject("""
      select exists(select 1 from ranking_movie_round t
        join ranking_movie_entry e on e.ranking_id=t.ranking_id and e.entry_id=t.entry_id
        where t.ranking_id=:rank and t.round_id=:round and t.revealed is true and e.removed_at is null)
      """,Map.of("rank",rankingId,"round",roundId),Boolean.class));
    if(revealed)visible(rankingId);
  }

  /** No score/comment metadata is sent; only actual participation changes in known rounds. */
  public void participation(UUID rankingId,UUID roundId){
    if(!enabled||!TransactionSynchronizationManager.isActualTransactionActive()
        ||!TransactionSynchronizationManager.isSynchronizationActive())return;
    boolean known=Boolean.TRUE.equals(jdbc.queryForObject("""
      select exists(select 1 from ranking_movie_round t
        join ranking_movie_entry e on e.ranking_id=t.ranking_id and e.entry_id=t.entry_id
        where t.ranking_id=:rank and t.round_id=:round and t.revealed is not null and e.removed_at is null)
      """,Map.of("rank",rankingId,"round",roundId),Boolean.class));
    if(known)visible(rankingId);
  }

  private void send(UUID rankingId){
    try {
      URI target=base.resolve("api/v1/collections/"+rankingId+"/invalidate");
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
    private final Set<UUID> ranks=new LinkedHashSet<>();
  }

  @PreDestroy public void stop(){delivery.shutdownNow();client.shutdownNow();}
}
