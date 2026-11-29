package com.moviemux.ranking.domain.usecase;
import com.moviemux.ranking.domain.model.RankingActor;
import java.util.UUID;
public interface ManagePreferredCollectionUseCase {
 UUID current(RankingActor actor);
 UUID set(RankingActor actor,UUID ranking);
 void clear(RankingActor actor);
}
