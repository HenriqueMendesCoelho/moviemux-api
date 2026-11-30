package com.moviemux.rankingcontent;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.rankingcontent.domain.exception.*;
import com.moviemux.rankingcontent.domain.model.*;
import com.moviemux.rankingcontent.domain.port.*;
import com.moviemux.rankingcontent.domain.usecase.ApplyOwnRatingCopyUseCase;
import com.moviemux.rankingcontent.domain.usecase.impl.ApplyOwnRatingsBulkUseCaseImpl;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ApplyOwnRatingsBulkUseCaseTest {
  private final UUID actor=UUID.randomUUID(),source=UUID.randomUUID(),dest=UUID.randomUUID();
  private final RankingActor user=new RankingActor(actor,true);
  private final BulkRatingCopyCommand.Item a=new BulkRatingCopyCommand.Item(UUID.randomUUID(),UUID.randomUUID(),"A".repeat(264));
  private final BulkRatingCopyCommand.Item b=new BulkRatingCopyCommand.Item(UUID.randomUUID(),UUID.randomUUID(),"B".repeat(264));
  private final OpenOwnRatingCopyPreview opener=mock(OpenOwnRatingCopyPreview.class);
  private final ApplyOwnRatingCopy writes=mock(ApplyOwnRatingCopy.class);
  private final ApplyOwnRatingCopyUseCase single=mock(ApplyOwnRatingCopyUseCase.class);
  private final ApplyOwnRatingsBulkUseCaseImpl service=new ApplyOwnRatingsBulkUseCaseImpl(opener,writes,single);
  private RatingCopyContext target(BulkRatingCopyCommand.Item item){return new RatingCopyContext(dest,item.destinationEntryId(),item.destinationRoundId());}
  private OpenedRatingCopyPreview claims(BulkRatingCopyCommand.Item item,UUID userId,UUID sourceId){
    return new OpenedRatingCopyPreview(UUID.randomUUID(),userId,
      new RatingCopyPair(new RatingCopyContext(sourceId,UUID.randomUUID(),UUID.randomUUID()),target(item)),
      Instant.now().plusSeconds(60),new RatingCopySourceVersion(0,Instant.now(),null));
  }
  private BulkRatingCopyCommand batch(BulkRatingCopyCommand.Item...items){return new BulkRatingCopyCommand(source,dest,List.of(items));}

  @Test void completePreflightBeforeAnyMutationThenOrderedReceipts(){
    var ca=claims(a,actor,source);var cb=claims(b,actor,source);
    when(opener.open(a.previewToken())).thenReturn(ca);when(opener.open(b.previewToken())).thenReturn(cb);
    var ra=new OwnRoundRating(a.destinationRoundId(),0);var rb=new OwnRoundRating(b.destinationRoundId(),0);
    when(single.apply(user,target(a),a.previewToken())).thenReturn(ra);when(single.apply(user,target(b),b.previewToken())).thenReturn(rb);
    assertThat(service.apply(user,batch(a,b))).containsExactly(ra,rb);
    var order=inOrder(opener,single);
    order.verify(opener).open(a.previewToken());order.verify(opener).open(b.previewToken());
    order.verify(single).apply(user,target(a),a.previewToken());order.verify(single).apply(user,target(b),b.previewToken());
    verifyNoInteractions(writes);
    assertThat(batch(a,b).toString()+a.toString()).doesNotContain(a.previewToken(),b.previewToken());
  }
  @Test void duplicateMalformedAndDeniedActorNeverReachTokensOrWrites(){
    assertThatThrownBy(()->service.apply(user,batch(a,a))).isInstanceOf(InvalidRatingCopyException.class);
    var duplicateToken=new BulkRatingCopyCommand.Item(UUID.randomUUID(),UUID.randomUUID(),a.previewToken());
    assertThatThrownBy(()->service.apply(user,batch(a,duplicateToken))).isInstanceOf(InvalidRatingCopyException.class);
    assertThatThrownBy(()->service.apply(user,batch(a,new BulkRatingCopyCommand.Item(UUID.randomUUID(),UUID.randomUUID(),"bad")))).isInstanceOf(InvalidRatingCopyException.class);
    assertThatThrownBy(()->service.apply(user,batch())).isInstanceOf(InvalidRatingCopyException.class);
    assertThatThrownBy(()->service.apply(new RankingActor(actor,false),batch(a))).isInstanceOf(RankingEntriesDeniedException.class);
    assertThatThrownBy(()->service.apply(user,new BulkRatingCopyCommand(source,source,List.of(a)))).isInstanceOf(RankingEntriesDeniedException.class);
    verifyNoInteractions(opener,writes,single);
  }
  @Test void laterWrongSourceActorOrTargetCannotStartEarlierWrites(){
    when(opener.open(a.previewToken())).thenReturn(claims(a,actor,source));
    when(opener.open(b.previewToken())).thenReturn(claims(b,actor,UUID.randomUUID()),
      claims(b,UUID.randomUUID(),source),claims(a,actor,source),null);
    for(int i=0;i<3;i++)assertThatThrownBy(()->service.apply(user,batch(a,b))).isInstanceOf(RankingEntriesDeniedException.class);
    assertThatThrownBy(()->service.apply(user,batch(a,b))).isInstanceOf(InvalidRatingCopyException.class);
    verifyNoInteractions(writes,single);
  }
  @Test void keyUnavailableChecksEveryTargetAndCannotWrite(){
    when(opener.open(a.previewToken())).thenThrow(new RatingCopyUnavailableException());
    assertThatThrownBy(()->service.apply(user,batch(a,b))).isInstanceOf(RatingCopyUnavailableException.class);
    verify(writes).requireTarget(actor,target(a));verify(writes).requireTarget(actor,target(b));verifyNoInteractions(single);
  }
}
