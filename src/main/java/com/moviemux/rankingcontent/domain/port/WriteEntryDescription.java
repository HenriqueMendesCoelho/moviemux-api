package com.moviemux.rankingcontent.domain.port;
import java.util.UUID;
public interface WriteEntryDescription {
  void write(UUID rankingId, UUID entryId, UUID actorId, String description);
}
