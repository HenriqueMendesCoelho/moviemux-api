package com.moviemux.miniprofile.domain;

import com.moviemux.progression.domain.model.DisplayProgressionBadge;
import java.util.List;
import java.util.UUID;

public record MiniProfile(
    String displayName, String avatarUrl, String memberSince,
    long level, int progress, DisplayProgressionBadge progressionBadge,
    List<PublicWatchlist> publicWatchlists, Long watchlistFollowerCount) {
  public record PublicWatchlist(UUID id, String name) {}
}
