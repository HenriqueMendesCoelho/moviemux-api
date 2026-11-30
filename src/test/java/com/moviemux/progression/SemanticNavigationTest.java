package com.moviemux.progression;
import static org.assertj.core.api.Assertions.*;
import com.moviemux.progression.domain.model.SemanticNavigation;
import com.moviemux.progression.domain.model.SemanticNavigation.Action;
import com.moviemux.progression.domain.exception.ProgressionDeniedException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
class SemanticNavigationTest {
  @Test void onlyExactSemanticScopesAreValid() {
    UUID collection=UUID.randomUUID(), entry=UUID.randomUUID();
    assertThatThrownBy(()->new SemanticNavigation(null,null,null)).isInstanceOf(IllegalArgumentException.class);
    for(Action action:Action.values()) for(UUID c:new UUID[]{null,collection}) for(UUID e:new UUID[]{null,entry}) {
      boolean valid=switch(action) {
        case OPEN_COLLECTION -> c!=null&&e==null;
        case OPEN_MOVIE_ENTRY -> c!=null&&e!=null;
        case OPEN_DISCOVER,OPEN_PROFILE -> c==null&&e==null;
      };
      if(valid) {
        var value=new SemanticNavigation(action,c,e);
        assertThat(value.action()).isEqualTo(action);assertThat(value.collectionId()).isEqualTo(c);assertThat(value.entryId()).isEqualTo(e);
      } else assertThatThrownBy(()->new SemanticNavigation(action,c,e)).isInstanceOf(IllegalArgumentException.class);
    }
    assertThat(Action.valueOf("OPEN_COLLECTION")).isEqualTo(Action.OPEN_COLLECTION);
  }
  @Test void denialContainsNoPrivateScopeDetails() {
    assertThat(new ProgressionDeniedException()).hasMessage("Progression unavailable").hasNoCause();
  }
}
