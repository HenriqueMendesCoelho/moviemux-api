package com.moviemux.progression;
import static org.assertj.core.api.Assertions.assertThat;
import com.moviemux.progression.domain.model.LevelBadge;
import org.junit.jupiter.api.Test;
class LevelBadgeTest {
  @Test void milestonesSaturateOnlyBadgeNotLevel() {
    assertThat(LevelBadge.highest(1)).isNull();
    assertThat(LevelBadge.highest(9)).isNull();
    for(int level=10;level<=100;level++) assertThat(LevelBadge.highest(level)).isEqualTo(level/10*10);
    for(int level=101;level<=1100;level++) assertThat(LevelBadge.highest(level)).isEqualTo(Math.min(1000,level/100*100));
    assertThat(LevelBadge.highest(Long.MAX_VALUE)).isEqualTo(1000);
  }
}
