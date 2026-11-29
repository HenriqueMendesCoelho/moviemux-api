package com.moviemux.ranking.domain.port;

import com.moviemux.ranking.domain.model.RankingName;
import java.util.UUID;

public interface RankingNameSettings {
  RankingName current(UUID rankingId, UUID actorId);
  RankingName set(UUID rankingId, UUID actorId, String name);
}
