package com.moviemux.rankingcontent.domain.port;
import com.moviemux.rankingcontent.domain.model.CollectionRoundReviews;
import java.util.Optional;
import java.util.UUID;
public interface ReadCollectionRoundReviews {
 Optional<CollectionRoundReviews> find(UUID collection,UUID actor,UUID entry,UUID round,int page,int size,CollectionRoundReviews.Order order);
 Optional<CollectionRoundReviews.Participation> participation(UUID collection,UUID actor,UUID entry,UUID round,int page,int size);
 Optional<CollectionRoundReviews.OwnStatus> own(UUID collection,UUID actor,UUID entry,UUID round);
}
