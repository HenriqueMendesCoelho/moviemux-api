package com.moviemux.ranking.domain.port;

import com.moviemux.ranking.domain.model.*;
import java.util.UUID;

public interface CreateRanking {
  /** Atomically check current global authority, configured owner and participation quotas, and create ranking plus active owner membership. An absent quota is allowed only for a current global administrator. */
  RankingSummary create(UUID actor, String name, RankingVisibility visibility,
      RankingAdmission admission, RankingCreationQuota quota);
}
