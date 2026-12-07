package com.moviemux.rankingcontent.domain.usecase;
import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.rankingcontent.domain.model.CollectionRoundReviews;
import java.util.UUID;
public interface ReadCollectionRoundReviewsUseCase {
 CollectionRoundReviews read(RankingActor actor,UUID collection,UUID entry,UUID round,int page,int size,CollectionRoundReviews.Order order);
 CollectionRoundReviews.Participation participation(RankingActor actor,UUID collection,UUID entry,UUID round,int page,int size);
 CollectionRoundReviews.OwnStatus own(RankingActor actor,UUID collection,UUID entry,UUID round);
}
