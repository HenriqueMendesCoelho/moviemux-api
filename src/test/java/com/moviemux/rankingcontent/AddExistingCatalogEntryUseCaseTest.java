package com.moviemux.rankingcontent;

import static org.assertj.core.api.Assertions.*;
import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.rankingcontent.domain.exception.*;
import com.moviemux.rankingcontent.domain.model.AddedCatalogEntry;
import com.moviemux.rankingcontent.domain.usecase.impl.AddExistingCatalogEntryUseCaseImpl;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class AddExistingCatalogEntryUseCaseTest {
  private final UUID rank=UUID.randomUUID(),user=UUID.randomUUID(),movie=UUID.randomUUID(),entry=UUID.randomUUID();
  private final RankingActor actor=new RankingActor(user,true);
  @Test void invalidActorScopeAndMovieFailBeforeWriting() {
    var useCase=new AddExistingCatalogEntryUseCaseImpl((r,a,m,d)->{throw new AssertionError("Invalid input must not write");});
    assertThatThrownBy(()->useCase.execute(null,rank,movie)).isInstanceOf(RankingEntriesDeniedException.class);
    assertThatThrownBy(()->useCase.execute(new RankingActor(user,false),rank,movie)).isInstanceOf(RankingEntriesDeniedException.class);
    assertThatThrownBy(()->useCase.execute(actor,null,movie)).isInstanceOf(RankingEntriesDeniedException.class);
    assertThatThrownBy(()->useCase.execute(actor,rank,null)).isInstanceOf(InvalidCatalogEntryException.class);
  }
  @Test void forwardsOnlyAuthenticatedActorAndIdentifiersPreservingCreatedAndExistingResults() {
    for(boolean created:new boolean[]{true,false}) {
      var result=new AddedCatalogEntry(entry,created);var writes=new AtomicInteger();
      var useCase=new AddExistingCatalogEntryUseCaseImpl((r,a,m,d)->{
        assertThat(r).isEqualTo(rank);assertThat(a).isEqualTo(user);assertThat(m).isEqualTo(movie);writes.incrementAndGet();return result;
      });
      assertThat(useCase.execute(actor,rank,movie)).isSameAs(result);assertThat(writes.get()).isEqualTo(1);
    }
  }
  @Test void nullResultFailsClosedAndDomainDenialsAreNotConvertedIntoSuccess() {
    assertThatThrownBy(()->new AddExistingCatalogEntryUseCaseImpl((r,a,m,d)->null).execute(actor,rank,movie)).isInstanceOf(RankingEntriesDeniedException.class);
    assertThatThrownBy(()->new AddExistingCatalogEntryUseCaseImpl((r,a,m,d)->{throw new ArchivedCatalogEntryException();}).execute(actor,rank,movie)).isInstanceOf(ArchivedCatalogEntryException.class);
    assertThatThrownBy(()->new AddExistingCatalogEntryUseCaseImpl((r,a,m,d)->{throw new RankingEntriesDeniedException();}).execute(actor,rank,movie)).isInstanceOf(RankingEntriesDeniedException.class);
    assertThatThrownBy(()->new AddExistingCatalogEntryUseCaseImpl((r,a,m,d)->{throw new InvalidCatalogEntryException();}).execute(actor,rank,movie)).isInstanceOf(InvalidCatalogEntryException.class);
  }
  @Test void recoveryValidatesPrincipalAndCurrentTokenAndNeverFallsThroughToFreshWrite() {
    UUID token=UUID.randomUUID();
    var writes=new com.moviemux.rankingcontent.domain.port.AddExistingCatalogEntry(){
      public AddedCatalogEntry write(UUID r,UUID a,UUID m,String d){throw new AssertionError("Recovery never adds");}
      public AddedCatalogEntry recover(UUID r,UUID a,UUID m,UUID t){
        assertThat(r).isEqualTo(rank);assertThat(a).isEqualTo(user);assertThat(m).isEqualTo(movie);
        assertThat(t).isEqualTo(token);return new AddedCatalogEntry(entry,false);
      }
    };
    var useCase=new AddExistingCatalogEntryUseCaseImpl(writes);
    assertThat(useCase.recover(actor,rank,movie,token)).isEqualTo(new AddedCatalogEntry(entry,false));
    assertThatThrownBy(()->useCase.recover(null,rank,movie,token)).isInstanceOf(RankingEntriesDeniedException.class);
    assertThatThrownBy(()->useCase.recover(new RankingActor(user,false),rank,movie,token)).isInstanceOf(RankingEntriesDeniedException.class);
    assertThatThrownBy(()->useCase.recover(actor,null,movie,token)).isInstanceOf(RankingEntriesDeniedException.class);
    assertThatThrownBy(()->useCase.recover(actor,rank,null,token)).isInstanceOf(InvalidCatalogEntryException.class);
    assertThatThrownBy(()->useCase.recover(actor,rank,movie,null)).isInstanceOf(InvalidCatalogEntryException.class);
    var unused=new AddExistingCatalogEntryUseCaseImpl((r,a,m,d)->{throw new AssertionError("Not adding");});
    assertThatThrownBy(()->unused.recover(actor,rank,movie,token)).isInstanceOf(ExpiredEntryRecoveryException.class);
    com.moviemux.rankingcontent.domain.usecase.AddExistingCatalogEntryUseCase defaultUseCase=(a,r,m,d)->new AddedCatalogEntry(entry,true);
    assertThatThrownBy(()->defaultUseCase.recover(actor,rank,movie,token)).isInstanceOf(ExpiredEntryRecoveryException.class);
  }
}
