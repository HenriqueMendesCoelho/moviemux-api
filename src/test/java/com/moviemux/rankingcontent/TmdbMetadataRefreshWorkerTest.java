package com.moviemux.rankingcontent;

import static org.mockito.Mockito.*;
import com.moviemux.rankingcontent.adapter.repository.postgres.TmdbMetadataRefreshPostgresAdapter;
import com.moviemux.rankingcontent.adapter.repository.postgres.TmdbMetadataRefreshPostgresAdapter.Claim;
import com.moviemux.rankingcontent.adapter.scheduling.TmdbMetadataRefreshWorker;
import com.moviemux.rankingcontent.domain.exception.TmdbProviderFailureException;
import com.moviemux.rankingcontent.domain.model.TmdbMovieCandidate;
import com.moviemux.rankingcontent.domain.port.TmdbMovieDetailsProvider;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TmdbMetadataRefreshWorkerTest {
  private final TmdbMetadataRefreshPostgresAdapter store=mock(TmdbMetadataRefreshPostgresAdapter.class);
  private final TmdbMovieDetailsProvider provider=mock(TmdbMovieDetailsProvider.class);
  private final TmdbMetadataRefreshWorker worker=new TmdbMetadataRefreshWorker(store,provider,24,60);
  private final Claim claim=new Claim(UUID.randomUUID(),123,UUID.randomUUID(),0);

  @Test void noClaimNeverCallsProvider() {
    when(store.claim(24)).thenReturn(Optional.empty());
    worker.tick();
    verifyNoInteractions(provider);
  }

  @Test void throttlingPersistsGlobalRetryAfterWithoutInlineRetry() {
    when(store.claim(24)).thenReturn(Optional.of(claim));
    when(provider.fetch(123)).thenThrow(TmdbProviderFailureException.remoteStatus(429,Duration.ofHours(4)));
    worker.tick();
    verify(provider,times(1)).fetch(123);
    verify(store).fail(claim,14_400,14_400);
    verify(store,never()).succeed(any(),any(),anyInt());
  }

  @Test void throttleWithNoHeaderStillPausesForOneHour() {
    when(store.claim(24)).thenReturn(Optional.of(claim));
    when(provider.fetch(123)).thenThrow(TmdbProviderFailureException.remoteStatus(429));
    worker.tick();
    verify(store).fail(claim,3600,3600);
    verify(provider,times(1)).fetch(123);
  }

  @Test void unavailableProviderWithRetryAfterAlsoPauses() {
    when(store.claim(24)).thenReturn(Optional.of(claim));
    when(provider.fetch(123)).thenThrow(TmdbProviderFailureException.remoteStatus(503,Duration.ofHours(3)));
    worker.tick();
    verify(store).fail(claim,10800,10800);
    verify(provider,times(1)).fetch(123);
  }

  @Test void successProcessesOneCanonicalMovieWithoutFanout() {
    when(store.claim(24)).thenReturn(Optional.of(claim));
    var candidate=new TmdbMovieCandidate(123,null,"PT","EN",null,null,null,null,null,"PT",
        null,null,"PT","EN");
    when(provider.fetch(123)).thenReturn(candidate);
    worker.tick();
    verify(store).succeed(claim,candidate,60);
    verify(provider,times(1)).fetch(123);
    verify(store,never()).fail(any(),anyLong(),anyLong());
  }

  @Test void mismatchedIdentityNeverPersistsMetadata() {
    when(store.claim(24)).thenReturn(Optional.of(claim));
    when(provider.fetch(123)).thenReturn(new TmdbMovieCandidate(124,null,null,null,null,null,null,null,null,null,null,null));
    worker.tick();
    verify(store,never()).succeed(any(),any(),anyInt());
    verify(store).fail(claim,3600,600);
  }
}
