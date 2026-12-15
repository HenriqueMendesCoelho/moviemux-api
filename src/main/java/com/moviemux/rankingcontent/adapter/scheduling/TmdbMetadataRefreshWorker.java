package com.moviemux.rankingcontent.adapter.scheduling;

import com.moviemux.rankingcontent.adapter.repository.postgres.TmdbMetadataRefreshPostgresAdapter;
import com.moviemux.rankingcontent.domain.exception.TmdbProviderFailureException;
import com.moviemux.rankingcontent.domain.port.TmdbMovieDetailsProvider;
import com.moviemux.rankingcontent.domain.usecase.impl.ImportTmdbCatalogEntryUseCaseImpl;
import java.time.Duration;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Opt-in low-volume metadata maintenance; never fans out or runs at migration/startup. */
@Component
@ConditionalOnProperty(name="moviemux.tmdb-refresh.enabled",havingValue="true",matchIfMissing=false)
public class TmdbMetadataRefreshWorker {
  private static final Logger log=LoggerFactory.getLogger(TmdbMetadataRefreshWorker.class);
  private final TmdbMetadataRefreshPostgresAdapter store;
  private final TmdbMovieDetailsProvider provider;
  private final int dailyLimit;
  private final int refreshDays;

  public TmdbMetadataRefreshWorker(TmdbMetadataRefreshPostgresAdapter store,TmdbMovieDetailsProvider provider,
      @Value("${moviemux.tmdb-refresh.daily-limit:24}") int dailyLimit,
      @Value("${moviemux.tmdb-refresh.interval-days:60}") int refreshDays) {
    this.store=store;
    this.provider=provider;
    this.dailyLimit=dailyLimit;
    this.refreshDays=refreshDays;
  }

  @Scheduled(fixedDelay=60_000,initialDelay=60_000)
  public void tick() {
    var claimed=store.claim(dailyLimit);
    if(claimed.isEmpty()) return;
    var claim=claimed.get();
    try {
      var candidate=provider.fetch(claim.tmdbId());
      ImportTmdbCatalogEntryUseCaseImpl.validate(claim.tmdbId(),candidate);
      store.succeed(claim,candidate,refreshDays);
    } catch(TmdbProviderFailureException failure) {
      long retry = Math.min(Duration.ofDays(2).toSeconds(),
          Duration.ofHours(1L<<Math.min(claim.previousFailures(),5)).toSeconds());
      long pause=Duration.ofMinutes(10).toSeconds();
      if (Objects.equals(failure.status(),429)) {
        retry=Math.max(retry,Math.max(Duration.ofHours(1).toSeconds(), seconds(failure.retryAfter())));
        pause=retry;
      } else if (Objects.equals(failure.status(),404)) {
        retry=Duration.ofDays(60).toSeconds();
        pause=0;
      } else if (failure.retryAfter()!=null) {
        pause=Math.max(pause,seconds(failure.retryAfter()));
        retry=Math.max(retry,pause);
      }
      store.fail(claim,retry,pause);
      log.warn("TMDB catalog maintenance deferred ({})",failure.kind());
    } catch(RuntimeException failure) {
      // Persist failed-claim cooldown where possible, never log payloads or credentials.
      store.fail(claim,Duration.ofHours(12).toSeconds(),Duration.ofMinutes(10).toSeconds());
      log.warn("TMDB catalog maintenance postponed");
    }
  }

  private static long seconds(Duration value) {
    if (value==null||value.isNegative()) return 0;
    // Bound only at the longest safely parseable delay, never shorten a valid
    // numeric Retry-After header to a normal retry interval.
    return Math.min(Integer.MAX_VALUE, value.toSeconds()+ (value.getNano()>0?1:0));
  }
}
