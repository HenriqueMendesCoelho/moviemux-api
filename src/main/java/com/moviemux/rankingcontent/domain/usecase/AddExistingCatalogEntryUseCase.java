package com.moviemux.rankingcontent.domain.usecase;

import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.rankingcontent.domain.model.AddedCatalogEntry;
import java.util.UUID;

public interface AddExistingCatalogEntryUseCase {
  AddedCatalogEntry execute(RankingActor actor, UUID rankingId, UUID movieId, String entryDescription);
  default AddedCatalogEntry recover(RankingActor actor, UUID rankingId, UUID movieId, UUID recoveryToken){throw new com.moviemux.rankingcontent.domain.exception.ExpiredEntryRecoveryException();}
  default AddedCatalogEntry execute(RankingActor actor, UUID rankingId, UUID movieId){return execute(actor,rankingId,movieId,null);}
}
