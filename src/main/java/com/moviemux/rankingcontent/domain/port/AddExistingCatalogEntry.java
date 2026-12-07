package com.moviemux.rankingcontent.domain.port;

import com.moviemux.rankingcontent.domain.model.AddedCatalogEntry;
import java.util.UUID;

/** Revalidate current ownership/grants/archive under locks; never create or refresh global catalog. */
@FunctionalInterface
public interface AddExistingCatalogEntry {
  AddedCatalogEntry write(UUID rankingId, UUID actorUserId, UUID movieId, String entryDescription);
  default AddedCatalogEntry recover(UUID rankingId, UUID actorUserId, UUID movieId, UUID recoveryToken){throw new com.moviemux.rankingcontent.domain.exception.ExpiredEntryRecoveryException();}
  default AddedCatalogEntry write(UUID rankingId, UUID actorUserId, UUID movieId){return write(rankingId,actorUserId,movieId,null);}
}
