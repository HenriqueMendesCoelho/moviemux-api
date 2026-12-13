package com.moviemux.progression;

import static org.assertj.core.api.Assertions.assertThat;

import com.moviemux.progression.domain.model.InitialXpPolicy;
import com.moviemux.progression.domain.model.LevelProgressCalculator;
import com.moviemux.progression.domain.model.NavigationXpPolicy;
import java.math.BigInteger;
import org.junit.jupiter.api.Test;

class NavigationXpPolicyTest {
  @Test void firstLevelUpTakesTenQualifyingActions() {
    int earned = 0;
    for (int i = 0; i < 10; i++) {
      assertThat(NavigationXpPolicy.award(earned)).isEqualTo(100);
      earned += NavigationXpPolicy.award(earned);
    }
    var curve = new LevelProgressCalculator(new InitialXpPolicy());
    assertThat(curve.calculate(BigInteger.valueOf(earned - 1)).level()).isEqualTo(1);
    assertThat(curve.calculate(BigInteger.valueOf(earned)).level()).isEqualTo(2);
    assertThat(NavigationXpPolicy.award(earned)).isZero();
  }

  @Test void sameDayRolloverAndPartialAwardsRespectCap() {
    assertThat(NavigationXpPolicy.award(499)).isEqualTo(100);
    assertThat(NavigationXpPolicy.award(950)).isEqualTo(50);
    assertThat(NavigationXpPolicy.award(999)).isEqualTo(1);
    assertThat(NavigationXpPolicy.award(1000)).isZero();
    assertThat(NavigationXpPolicy.COOLDOWN_SECONDS).isEqualTo(60);
  }
}
