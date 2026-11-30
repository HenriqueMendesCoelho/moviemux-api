package com.moviemux.rankingcontent.domain.usecase;
import com.moviemux.ranking.domain.model.RankingActor;
import java.util.UUID;
public interface ManageEntryDescriptionUseCase {
  String set(RankingActor actor, UUID rankingId, UUID entryId, String description);
}
