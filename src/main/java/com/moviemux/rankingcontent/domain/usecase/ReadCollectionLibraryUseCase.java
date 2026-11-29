package com.moviemux.rankingcontent.domain.usecase;

import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.rankingcontent.domain.model.CollectionLibraryView.*;
import java.util.UUID;

public interface ReadCollectionLibraryUseCase {
  Page browse(RankingActor actor, UUID collection, Query query);
  Detail detail(RankingActor actor, UUID collection, UUID entry);
  RoundPage rounds(RankingActor actor,UUID collection,UUID entry,Long before,int limit);
}
