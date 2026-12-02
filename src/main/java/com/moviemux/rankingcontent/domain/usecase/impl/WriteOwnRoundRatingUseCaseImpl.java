package com.moviemux.rankingcontent.domain.usecase.impl;

import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.rankingcontent.domain.exception.*;
import com.moviemux.rankingcontent.domain.model.OwnRoundRating;
import com.moviemux.rankingcontent.domain.model.OwnRatingRecovery;
import com.moviemux.rankingcontent.domain.port.WriteOwnRoundRating;
import com.moviemux.rankingcontent.domain.usecase.WriteOwnRoundRatingUseCase;
import java.util.Objects;
import java.util.UUID;
import com.moviemux.rankingcontent.domain.model.RatingComment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(isolation=Isolation.READ_COMMITTED)
public class WriteOwnRoundRatingUseCaseImpl implements WriteOwnRoundRatingUseCase {
  private final WriteOwnRoundRating ratings;
  public WriteOwnRoundRatingUseCaseImpl(WriteOwnRoundRating ratings){this.ratings=Objects.requireNonNull(ratings);}
  @Override public OwnRoundRating create(RankingActor actor,UUID rankingId,UUID roundId,Integer score){return write(actor,rankingId,roundId,score,true);}
  @Override public OwnRoundRating update(RankingActor actor,UUID rankingId,UUID roundId,Integer score){return write(actor,rankingId,roundId,score,false);}
  @Override public OwnRoundRating create(RankingActor actor,UUID rankingId,UUID roundId,Integer score,RatingComment comment){return write(actor,rankingId,roundId,score,true,comment);}
  @Override public OwnRoundRating update(RankingActor actor,UUID rankingId,UUID roundId,Integer score,RatingComment comment){return write(actor,rankingId,roundId,score,false,comment);}
  @Override public OwnRatingRecovery.Removal remove(RankingActor actor,UUID rankingId,UUID roundId){
    validateActor(actor,rankingId,roundId);
    return ratings.remove(rankingId,roundId,actor.userId());
  }
  @Override public OwnRatingRecovery.Restoration restore(RankingActor actor,UUID rankingId,UUID roundId){
    validateActor(actor,rankingId,roundId);
    return ratings.restore(rankingId,roundId,actor.userId());
  }
  private void validateActor(RankingActor actor,UUID rankingId,UUID roundId){
    if(actor==null || !actor.accountEnabled() || rankingId==null || roundId==null)throw new RankingEntriesDeniedException();
  }
  private OwnRoundRating write(RankingActor actor,UUID rankingId,UUID roundId,Integer score,boolean create) {return write(actor,rankingId,roundId,score,create,RatingComment.omitted());}
  private OwnRoundRating write(RankingActor actor,UUID rankingId,UUID roundId,Integer score,boolean create,RatingComment comment) {
    validateActor(actor,rankingId,roundId);
    // This is a new-write boundary only: existing nullable/out-of-range history is not rewritten.
    if(score==null || score<0 || score>10)throw new InvalidOwnRoundRatingException();
    if(comment==null)throw new InvalidOwnRoundRatingException();
    var result=comment.supplied()
        ? (create?ratings.create(rankingId,roundId,actor.userId(),score,comment):ratings.update(rankingId,roundId,actor.userId(),score,comment))
        : (create?ratings.create(rankingId,roundId,actor.userId(),score):ratings.update(rankingId,roundId,actor.userId(),score));
    if(result==null || !roundId.equals(result.roundId()) || result.score()!=score || (comment.supplied()&&!Objects.equals(result.comment(),comment.value())))throw new RankingEntriesDeniedException();
    return result;
  }
}
