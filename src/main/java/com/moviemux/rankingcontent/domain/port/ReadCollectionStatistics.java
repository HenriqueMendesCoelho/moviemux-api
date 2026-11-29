package com.moviemux.rankingcontent.domain.port;

import com.moviemux.rankingcontent.domain.model.CollectionStatistics;
import java.time.YearMonth;
import java.util.Optional;
import java.util.UUID;

public interface ReadCollectionStatistics {
  Optional<CollectionStatistics> find(UUID collection, UUID actor, YearMonth currentMonth);
}
