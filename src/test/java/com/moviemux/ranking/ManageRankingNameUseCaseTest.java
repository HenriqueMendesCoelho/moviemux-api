package com.moviemux.ranking;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.moviemux.ranking.domain.exception.*;
import com.moviemux.ranking.domain.model.*;
import com.moviemux.ranking.domain.port.RankingNameSettings;
import com.moviemux.ranking.domain.usecase.impl.ManageRankingNameUseCaseImpl;
import java.util.UUID;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class ManageRankingNameUseCaseTest {
  private final UUID ranking=UUID.randomUUID(), owner=UUID.randomUUID();
  private final RankingActor actor=new RankingActor(owner,true);
  private final RankingNameSettings settings=mock(RankingNameSettings.class);
  private final ManageRankingNameUseCaseImpl useCase=new ManageRankingNameUseCaseImpl(settings);
  @Test void readUnnamedAndRenameExactly() {
    when(settings.current(ranking,owner)).thenReturn(new RankingName(null));
    assertThat(useCase.current(actor,ranking).name()).isNull();
    when(settings.set(ranking,owner,"Cinema 🎬")).thenReturn(new RankingName("Cinema 🎬"));
    assertThat(useCase.set(actor,ranking,"  Cinema 🎬  ").name()).isEqualTo("Cinema 🎬");
  }
  @Test void deniesInvalidActorsAndNamesBeforeStorage() {
    assertThatThrownBy(()->useCase.set(new RankingActor(owner,false),ranking,"A")).isInstanceOf(RankingAccessDeniedException.class);
    assertThatThrownBy(()->useCase.current(actor,null)).isInstanceOf(RankingAccessDeniedException.class);
    for (String value:Arrays.asList(null,"","   ","a\n", "\u0000", "a".repeat(121)))
      assertThatThrownBy(()->useCase.set(actor,ranking,value)).isInstanceOf(InvalidRankingNameException.class);
    verifyNoInteractions(settings);
  }
  @Test void globalAdminHasNoImplicitOwnershipAndResponseMismatchIsDenied() {
    var adm=new RankingActor(owner,true,true);
    when(settings.current(ranking,owner)).thenThrow(new RankingAccessDeniedException());
    assertThatThrownBy(()->useCase.current(adm,ranking)).isInstanceOf(RankingAccessDeniedException.class);
    when(settings.set(ranking,owner,"New")).thenReturn(new RankingName("Old"));
    assertThatThrownBy(()->useCase.set(adm,ranking,"New")).isInstanceOf(RankingAccessDeniedException.class);
  }
}
