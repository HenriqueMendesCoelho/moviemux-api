package com.moviemux.rankingcontent.domain.usecase.impl;
import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.rankingcontent.domain.exception.*;
import com.moviemux.rankingcontent.domain.model.CollectionRoundReviews;
import com.moviemux.rankingcontent.domain.port.ReadCollectionRoundReviews;
import java.util.UUID;
import com.moviemux.rankingcontent.domain.usecase.ReadCollectionRoundReviewsUseCase;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service
@Transactional(readOnly=true)
public class ReadCollectionRoundReviewsUseCaseImpl implements ReadCollectionRoundReviewsUseCase {
 private final ReadCollectionRoundReviews reviews;
 public ReadCollectionRoundReviewsUseCaseImpl(ReadCollectionRoundReviews reviews){this.reviews=reviews;}
 @Override public CollectionRoundReviews read(RankingActor actor,UUID collection,UUID entry,UUID round,int page,int size,CollectionRoundReviews.Order order){
  if(actor==null||!actor.accountEnabled()||collection==null||entry==null||round==null)throw new RankingEntriesDeniedException();
  if(page<1||page>10000||size<1||size>100||order==null)throw new InvalidRankingEntriesPageException();
  return reviews.find(collection,actor.userId(),entry,round,page,size,order).orElseThrow(RankingEntriesDeniedException::new);
 }
 @Override public CollectionRoundReviews.Participation participation(RankingActor actor,UUID collection,UUID entry,UUID round,int page,int size){
  if(actor==null||!actor.accountEnabled()||collection==null||entry==null||round==null)throw new RankingEntriesDeniedException();
  if(page<1||page>10000||size<1||size>50)throw new InvalidRankingEntriesPageException();
  return reviews.participation(collection,actor.userId(),entry,round,page,size).orElseThrow(RankingEntriesDeniedException::new);
 }
 @Override public CollectionRoundReviews.OwnStatus own(RankingActor actor,UUID collection,UUID entry,UUID round){
  if(actor==null||!actor.accountEnabled()||collection==null||entry==null||round==null)throw new RankingEntriesDeniedException();
  return reviews.own(collection,actor.userId(),entry,round).orElseThrow(RankingEntriesDeniedException::new);
 }
}
