package com.moviemux.ranking.domain.port;

import java.time.OffsetDateTime;
import java.util.UUID;

public interface ArchiveRanking {
  OffsetDateTime archive(UUID rankingId,UUID actorId);
}
