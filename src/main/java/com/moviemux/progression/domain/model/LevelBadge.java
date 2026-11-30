package com.moviemux.progression.domain.model;

/** Milestone badges are derived, not achievements and never cap leveling. */
public final class LevelBadge {
  private LevelBadge() {}
  public static Integer highest(long level) {
    if (level < 10) return null;
    if (level < 100) return (int)(level / 10 * 10);
    return (int)Math.min(1000,level / 100 * 100);
  }
}
