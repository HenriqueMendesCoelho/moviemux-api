package com.moviemux.progression.domain.model;

import java.math.BigDecimal;

/** Rewards qualifying navigation, measured in integer tenths of XP. */
public final class NavigationXpPolicy {
  public static final int COOLDOWN_SECONDS = 60;
  private static final int BASE_UNITS = 100;
  private final int dailyUnits;
  private final int actionUnits;

  public NavigationXpPolicy(int capXp, BigDecimal multiplier) {
    if (capXp < 0 || capXp > 10_000 || multiplier == null || multiplier.signum() < 0
        || multiplier.compareTo(BigDecimal.valueOf(100)) > 0
        || multiplier.stripTrailingZeros().scale() > 2) {
      throw new IllegalArgumentException("Invalid navigation XP configuration");
    }
    dailyUnits = capXp * 10;
    actionUnits = multiplier.multiply(BigDecimal.valueOf(BASE_UNITS)).intValueExact();
  }

  public int awardForEvent(int alreadyAwarded, int eventMultiplier) {
    if (eventMultiplier != 1 && eventMultiplier != 2) throw new IllegalArgumentException("Invalid event multiplier");
    return Math.min(actionUnits * eventMultiplier, Math.max(0, dailyUnits - Math.max(0, alreadyAwarded)));
  }

  public static int award(int alreadyAwarded) {
    return new NavigationXpPolicy(100, BigDecimal.ONE).awardForEvent(alreadyAwarded, 1);
  }
}
