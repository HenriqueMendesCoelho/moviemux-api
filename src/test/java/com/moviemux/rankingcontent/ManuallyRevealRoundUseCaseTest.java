package com.moviemux.rankingcontent;
import static org.assertj.core.api.Assertions.*;
import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.rankingcontent.domain.exception.RankingEntriesDeniedException;
import com.moviemux.rankingcontent.domain.model.RoundRevealView;
import com.moviemux.rankingcontent.domain.usecase.impl.ManuallyRevealRoundUseCaseImpl;
import java.util.UUID;
import org.junit.jupiter.api.Test;
class ManuallyRevealRoundUseCaseTest {
  private final UUID r=UUID.randomUUID(),e=UUID.randomUUID(),t=UUID.randomUUID(),a=UUID.randomUUID();
  @Test void validatesScopeAndAuthoritativeReceipt(){
    var actor=new RankingActor(a,true);
    var useCase=new ManuallyRevealRoundUseCaseImpl((rank,entry,round,account)->{
      assertThat(rank).isEqualTo(r);assertThat(entry).isEqualTo(e);assertThat(round).isEqualTo(t);assertThat(account).isEqualTo(a);
      return new RoundRevealView(t,1,true);
    });
    assertThat(useCase.reveal(actor,r,e,t).revealed()).isTrue();
    assertThatThrownBy(()->useCase.reveal(null,r,e,t)).isInstanceOf(RankingEntriesDeniedException.class);
    assertThatThrownBy(()->useCase.reveal(new RankingActor(a,false),r,e,t)).isInstanceOf(RankingEntriesDeniedException.class);
    assertThatThrownBy(()->useCase.reveal(actor,null,e,t)).isInstanceOf(RankingEntriesDeniedException.class);
    assertThatThrownBy(()->useCase.reveal(actor,r,null,t)).isInstanceOf(RankingEntriesDeniedException.class);
    assertThatThrownBy(()->useCase.reveal(actor,r,e,null)).isInstanceOf(RankingEntriesDeniedException.class);
    for(var receipt:java.util.Arrays.asList(null,new RoundRevealView(UUID.randomUUID(),1,true),new RoundRevealView(t,0,true),new RoundRevealView(t,1,false),new RoundRevealView(t,1,null)))
      assertThatThrownBy(()->new ManuallyRevealRoundUseCaseImpl((x,y,z,w)->receipt).reveal(actor,r,e,t)).isInstanceOf(RankingEntriesDeniedException.class);
  }
}
