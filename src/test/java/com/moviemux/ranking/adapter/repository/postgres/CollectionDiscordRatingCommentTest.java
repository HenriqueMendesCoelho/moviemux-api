package com.moviemux.ranking.adapter.repository.postgres;

import static org.assertj.core.api.Assertions.assertThat;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class CollectionDiscordRatingCommentTest {
  @Test void concealedOrRemovedNeverIncludesCommentEvenWhenRendererReceivesRows() {
    var rows=List.of(new CollectionDiscordRefreshPostgresAdapter.Score("Member",8,"Synthetic concealed text"));
    for(var round:List.of(new CollectionDiscordRefreshPostgresAdapter.Round("Film",1,false,false),
        new CollectionDiscordRefreshPostgresAdapter.Round("Film",1,true,true))) {
      var payload=CollectionDiscordRefreshPostgresAdapter.payload(round,rows);
      assertThat(payload.toString()).doesNotContain("Synthetic concealed text","Member");
      assertThat(payload.get("allowed_mentions")).isEqualTo(Map.of("parse",List.of()));
    }
  }
  @Test void revealedReviewIncludesScoreAndPlainTextWithMentionsDisabled() {
    var rows=List.of(new CollectionDiscordRefreshPostgresAdapter.Score("Member",8,"*nice* @everyone"));
    var payload=CollectionDiscordRefreshPostgresAdapter.payload(new CollectionDiscordRefreshPostgresAdapter.Round("Film",1,true,false),rows);
    assertThat(payload.toString()).contains("8\n\\*nice\\* @everyone");
    assertThat(payload.get("allowed_mentions")).isEqualTo(Map.of("parse",List.of()));
  }
  @Test void largeNumberOfReviewsRemainsWithinDiscordLimits() {
    var rows=IntStream.range(0,40).mapToObj(i->new CollectionDiscordRefreshPostgresAdapter.Score("N".repeat(100),9,"*".repeat(500))).toList();
    var payload=CollectionDiscordRefreshPostgresAdapter.payload(new CollectionDiscordRefreshPostgresAdapter.Round("T".repeat(240),1,true,false),rows);
    @SuppressWarnings("unchecked") var embed=((List<Map<String,Object>>)payload.get("embeds")).getFirst();
    @SuppressWarnings("unchecked") var fields=(List<Map<String,Object>>)embed.get("fields");
    assertThat(fields).hasSize(25);
    int total=((String)embed.get("title")).length();
    for(var field:fields) {
      var value=(String)field.get("value");var name=(String)field.get("name");
      assertThat(value).startsWith("9").hasSizeLessThanOrEqualTo(1024);total+=value.length()+name.length();
    }
    assertThat(total).isLessThanOrEqualTo(6000);
  }
}
