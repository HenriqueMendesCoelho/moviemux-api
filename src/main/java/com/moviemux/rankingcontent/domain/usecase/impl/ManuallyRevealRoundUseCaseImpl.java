package com.moviemux.rankingcontent.domain.usecase.impl;
import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.rankingcontent.domain.exception.RankingEntriesDeniedException;
import com.moviemux.rankingcontent.domain.model.RoundRevealView;
import com.moviemux.rankingcontent.domain.port.ManuallyRevealRound;
import com.moviemux.rankingcontent.domain.usecase.ManuallyRevealRoundUseCase;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
@Service
@Transactional(isolation=Isolation.READ_COMMITTED)
public class ManuallyRevealRoundUseCaseImpl implements ManuallyRevealRoundUseCase {
  private final ManuallyRevealRound rounds;
  public ManuallyRevealRoundUseCaseImpl(ManuallyRevealRound rounds){this.rounds=rounds;}
  public RoundRevealView reveal(RankingActor actor,UUID rank,UUID entry,UUID round){
    if(actor==null||!actor.accountEnabled()||rank==null||entry==null||round==null)throw new RankingEntriesDeniedException();
    var value=rounds.reveal(rank,entry,round,actor.userId());
    if(value==null||!round.equals(value.roundId())||value.roundNumber()<1||!Boolean.TRUE.equals(value.revealed()))
      throw new RankingEntriesDeniedException();
    return value;
  }
}
