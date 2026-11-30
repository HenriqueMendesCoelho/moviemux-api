package com.moviemux.rankingcontent;
import static org.assertj.core.api.Assertions.*;
import com.moviemux.rankingcontent.domain.exception.InvalidEntryDescriptionException;
import com.moviemux.rankingcontent.domain.exception.RankingEntriesDeniedException;
import com.moviemux.rankingcontent.domain.model.EntryDescription;
import com.moviemux.rankingcontent.domain.usecase.impl.ManageEntryDescriptionUseCaseImpl;
import com.moviemux.ranking.domain.model.RankingActor;
import java.util.UUID;
import org.junit.jupiter.api.Test;
class EntryDescriptionTest {
  @Test void nullableAndUnicodeWhitespaceNormalizeWithoutLosingInternalText(){
    assertThat(EntryDescription.normalize(null)).isNull();
    assertThat(EntryDescription.normalize(" \t\n\r\u00a0\u3000")).isNull();
    assertThat(EntryDescription.normalize("\u00a0Cinema 🎬\nline\t2\u3000")).isEqualTo("Cinema 🎬\nline\t2");
    assertThat(EntryDescription.normalize("🎬".repeat(500))).hasSize(1000);
    for(String invalid:new String[]{"🎬".repeat(501),"a\u0000b","a\u001fb","a\u007fb","a"+(char)0xD800})
      assertThatThrownBy(()->EntryDescription.normalize(invalid)).isInstanceOf(InvalidEntryDescriptionException.class);
  }
  @Test void editingValidatesActorBeforeWriteAndReturnsNormalizedValue(){
    UUID r=UUID.randomUUID(),e=UUID.randomUUID(),a=UUID.randomUUID();
    var useCase=new ManageEntryDescriptionUseCaseImpl((rank,entry,actor,note)->{
      assertThat(rank).isEqualTo(r);assertThat(entry).isEqualTo(e);assertThat(actor).isEqualTo(a);
      assertThat(note).isEqualTo("Cinema");
    });
    assertThat(useCase.set(new RankingActor(a,true),r,e," Cinema ")).isEqualTo("Cinema");
    for(var actor:java.util.Arrays.asList(null,new RankingActor(a,false)))
      assertThatThrownBy(()->useCase.set(actor,r,e,"Cinema")).isInstanceOf(RankingEntriesDeniedException.class);
    assertThatThrownBy(()->useCase.set(new RankingActor(a,true),null,e,"Cinema")).isInstanceOf(RankingEntriesDeniedException.class);
    assertThatThrownBy(()->useCase.set(new RankingActor(a,true),r,null,"Cinema")).isInstanceOf(RankingEntriesDeniedException.class);
    assertThatThrownBy(()->useCase.set(new RankingActor(a,true),r,e,"x".repeat(501))).isInstanceOf(InvalidEntryDescriptionException.class);
  }
}
