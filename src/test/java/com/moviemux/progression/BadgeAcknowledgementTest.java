package com.moviemux.progression;

import static org.assertj.core.api.Assertions.*;
import com.moviemux.progression.domain.exception.InvalidBadgeAcknowledgementException;
import com.moviemux.progression.domain.model.BadgeAcknowledgement;
import org.junit.jupiter.api.Test;

class BadgeAcknowledgementTest {
  @Test void selectionsAndEarnedStateAreValidated() {
    var none=new BadgeAcknowledgement(null,false);
    assertThatThrownBy(()->none.advance(null,false,null,false)).isInstanceOf(InvalidBadgeAcknowledgementException.class);
    assertThatThrownBy(()->none.advance(11,false,20,false)).isInstanceOf(InvalidBadgeAcknowledgementException.class);
    assertThatThrownBy(()->none.advance(10,false,null,false)).isInstanceOf(InvalidBadgeAcknowledgementException.class);
    assertThatThrownBy(()->none.advance(20,false,10,false)).isInstanceOf(InvalidBadgeAcknowledgementException.class);
    assertThatThrownBy(()->none.advance(null,true,null,false)).isInstanceOf(InvalidBadgeAcknowledgementException.class);
    assertThat(none.advance(null,true,null,true)).isEqualTo(new BadgeAcknowledgement(null,true));
    assertThat(none.advance(10,false,20,false)).isEqualTo(new BadgeAcknowledgement(10,false));
  }
  @Test void durableAcknowledgementIsMonotonicAndLegacyCannotReplayAfterRevocation() {
    var first=new BadgeAcknowledgement(10,false);
    var both=first.advance(20,true,20,true);
    assertThat(both).isEqualTo(new BadgeAcknowledgement(20,true));
    assertThat(both.advance(10,false,30,false)).isEqualTo(both);
    assertThat(both.advance(20,true,30,false)).isEqualTo(both);
    assertThat(both.advance(null,true,30,false)).isEqualTo(both);
    assertThat(both.advance(30,false,30,false)).isEqualTo(new BadgeAcknowledgement(30,true));
  }
}
