package com.moviemux.progression.domain.repository;

import com.moviemux.progression.domain.model.LevelProgress;
import com.moviemux.progression.domain.model.BadgeAcknowledgement;
import com.moviemux.progression.domain.model.SemanticNavigation;
import java.util.UUID;

public interface AccountProgression {
  LevelProgress get(UUID accountId);
  LevelProgress navigate(UUID accountId, SemanticNavigation navigation);
  BadgeAcknowledgement acknowledged(UUID accountId);
  LevelProgress acknowledge(UUID accountId,Integer levelBadge,boolean legacyBadge);
}
