package com.moviemux.progression.domain.repository;

import java.time.OffsetDateTime;

public interface XpEventMultiplier {
  int multiplierAt(OffsetDateTime at);
}
