package com.moviemux.progression.domain.model;

import java.math.BigInteger;

/** Immutable initial economy. Every value is expressed in integer tenths of XP. */
public final class InitialXpPolicy implements ProgressionPolicy {
  public static final String VERSION = "xp-v1";
  public static final int MOVIE_RATING_UNITS = 100;
  public static final int MOVIE_INCLUSION_UNITS = 30;
  public static final int EPISODE_RATING_UNITS = 30;
  public static final int NAVIGATION_UNITS = 1;
  public static final int DAILY_NAVIGATION_UNITS = 500;
  public static final int COOLDOWN_SECONDS = 60;

  @Override public String version() { return VERSION; }
  @Override public long startingLevel() { return 1; }
  @Override public BigInteger thresholdAt(long level) {
    if (level < 1) throw new IllegalArgumentException("Level must be at least one");
    // n completed transitions: 1,000*n + 200*n*(n-1)/2.
    var n = BigInteger.valueOf(level - 1);
    return n.multiply(BigInteger.valueOf(1000))
        .add(n.multiply(n.subtract(BigInteger.ONE)).multiply(BigInteger.valueOf(100)));
  }
}
