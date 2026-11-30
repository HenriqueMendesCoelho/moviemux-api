package com.moviemux.progression.domain.repository;

import com.moviemux.progression.domain.model.DisplayProgressionBadge;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Internal projection for existing authorized admin response subjects; no external lookup. */
public interface AdminVisibleBadges {
  Map<UUID,DisplayProgressionBadge> read(List<UUID> authorizedSubjects);
}
