package com.moviemux.progression.domain.model;

import java.math.BigDecimal;
import java.math.BigInteger;

/** Display-only summary derived for an already-visible live name. */
public record DisplayProgressionBadge(Integer highestLevelBadge, boolean legacyBadge) {
  private static final LevelProgressCalculator CALCULATOR =
      new LevelProgressCalculator(new InitialXpPolicy());

  public static DisplayProgressionBadge project(String visibleName, BigDecimal xpUnits, boolean legacy) {
    if (visibleName == null || visibleName.indexOf('@') >= 0 ||
        visibleName.codePoints().allMatch(cp -> Character.isWhitespace(cp) || Character.isSpaceChar(cp))) {
      return null;
    }
    BigInteger units = xpUnits == null ? BigInteger.ZERO : xpUnits.toBigIntegerExact();
    return new DisplayProgressionBadge(LevelBadge.highest(CALCULATOR.calculate(units).level()), legacy);
  }
}
