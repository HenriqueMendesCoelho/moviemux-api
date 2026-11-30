package com.moviemux.progression;

import static org.assertj.core.api.Assertions.assertThat;
import com.moviemux.progression.domain.model.DisplayProgressionBadge;
import com.moviemux.progression.domain.model.InitialXpPolicy;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class DisplayProgressionBadgeTest {
  @Test void visibleIdentityHasCurrentEarnedMilestoneAndIndependentLegacy() {
    var policy=new InitialXpPolicy();
    assertThat(DisplayProgressionBadge.project("Synthetic",null,false)).isEqualTo(new DisplayProgressionBadge(null,false));
    assertThat(DisplayProgressionBadge.project("Synthetic",null,true)).isEqualTo(new DisplayProgressionBadge(null,true));
    assertThat(DisplayProgressionBadge.project("Synthetic",new BigDecimal(policy.thresholdAt(10)),true))
        .isEqualTo(new DisplayProgressionBadge(10,true));
    assertThat(DisplayProgressionBadge.project("Synthetic",new BigDecimal(policy.thresholdAt(50)),false))
        .isEqualTo(new DisplayProgressionBadge(50,false));
    assertThat(DisplayProgressionBadge.project("Synthetic",new BigDecimal(policy.thresholdAt(1001)),true))
        .isEqualTo(new DisplayProgressionBadge(1000,true));
  }
  @Test void hiddenRedactedAndBlankNamesNeverAcquireTogetherLinkableBadge() {
    assertThat(DisplayProgressionBadge.project(null,BigDecimal.TEN,true)).isNull();
    assertThat(DisplayProgressionBadge.project("synthetic@example.invalid",BigDecimal.TEN,true)).isNull();
    assertThat(DisplayProgressionBadge.project("  ",BigDecimal.TEN,true)).isNull();
  }
}
