package com.moviemux.progression.domain.model;

/** Rewards qualifying navigation, measured in integer tenths of XP. */
public final class NavigationXpPolicy {
  public static final int COOLDOWN_SECONDS = 60;
  private static final int UNITS_PER_ACTION = 100;
  private static final int DAILY_UNITS = 1000;

  private NavigationXpPolicy() {}

  public static int award(int alreadyAwardedToday) {
    return Math.min(UNITS_PER_ACTION, Math.max(0, DAILY_UNITS - alreadyAwardedToday));
  }
}
