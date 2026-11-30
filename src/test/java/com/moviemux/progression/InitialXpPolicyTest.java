package com.moviemux.progression;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import com.moviemux.progression.domain.model.InitialXpPolicy;
import com.moviemux.progression.domain.model.LevelProgressCalculator;
import java.math.BigInteger;
import org.junit.jupiter.api.Test;
class InitialXpPolicyTest {
  @Test void initialCurveIsExactStrictlyIncreasingAndIndependentOfMilestones() {
    var p=new InitialXpPolicy();
    assertThatThrownBy(()->p.thresholdAt(0)).isInstanceOf(IllegalArgumentException.class);
    var c=new LevelProgressCalculator(p);
    assertThat(c.calculate(BigInteger.ZERO).level()).isEqualTo(1);
    assertThat(c.calculate(BigInteger.valueOf(999)).level()).isEqualTo(1);
    assertThat(c.calculate(BigInteger.valueOf(1000)).level()).isEqualTo(2);
    assertThat(c.calculate(BigInteger.valueOf(2200)).level()).isEqualTo(3);
    assertThat(c.calculate(p.thresholdAt(2_000_000)).level()).isEqualTo(2_000_000);
    assertThat(InitialXpPolicy.EPISODE_RATING_UNITS).isLessThan(InitialXpPolicy.MOVIE_RATING_UNITS);
    assertThat(InitialXpPolicy.DAILY_NAVIGATION_UNITS).isEqualTo(500);
  }
}
