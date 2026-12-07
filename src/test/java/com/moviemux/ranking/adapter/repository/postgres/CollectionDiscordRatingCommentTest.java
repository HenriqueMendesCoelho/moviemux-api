package com.moviemux.ranking.adapter.repository.postgres;

import static org.assertj.core.api.Assertions.assertThat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.time.OffsetDateTime;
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
  @Test void richEmbedUsesFixedContextualLinkPosterAndContributorWithoutConcealedScores() {
    UUID collection=UUID.randomUUID(),entry=UUID.randomUUID();
    var round=new CollectionDiscordRefreshPostgresAdapter.Round("Film",1,false,false,collection,entry,
        "/poster.jpg","Added by",OffsetDateTime.parse("2026-12-07T01:02:03Z"));
    var hidden=List.of(new CollectionDiscordRefreshPostgresAdapter.Score("Voter",9,"Secret review"));
    var payload=CollectionDiscordRefreshPostgresAdapter.payload(round,hidden,"Cinema","123456789012345678");
    assertThat(payload.get("username")).isEqualTo("Cinema");
    assertThat(payload.get("allowed_mentions")).isEqualTo(Map.of("parse",List.of(),"roles",List.of("123456789012345678")));
    assertThat(payload.get("content")).isEqualTo("<@&123456789012345678>");
    @SuppressWarnings("unchecked") var embed=((List<Map<String,Object>>)payload.get("embeds")).getFirst();
    assertThat(embed).containsEntry("url","https://www.moviemux.com/movies/collections/"+collection+"/films/"+entry)
        .containsEntry("image",Map.of("url","https://image.tmdb.org/t/p/original/poster.jpg"))
        .containsEntry("footer",Map.of("text","Cadastrado por: Added by"))
        .containsEntry("timestamp","2026-12-07T01:02:03Z")
        .containsEntry("fields",List.of());
    assertThat(payload.toString()).doesNotContain("Voter","Secret review","Nota:");
  }
  @Test void untrustedImageAndInvalidMentionAreOmittedAndTombstoneRemovesMetadata() {
    UUID collection=UUID.randomUUID(),entry=UUID.randomUUID();
    var date=OffsetDateTime.parse("2026-12-07T01:02:03Z");
    for(String image:List.of("https://example.invalid/poster.jpg","https://image.tmdb.org.evil.invalid/t/p/original/a.jpg",
        "https://image.tmdb.org/t/p/original/a.jpg?secret=x","https://image.tmdb.org/t/p/original/../x.jpg")) {
      var round=new CollectionDiscordRefreshPostgresAdapter.Round("Film",1,true,false,collection,entry,image,"Contributor",date);
      var payload=CollectionDiscordRefreshPostgresAdapter.payload(round,List.of(),null,"@everyone");
      @SuppressWarnings("unchecked") var embed=((List<Map<String,Object>>)payload.get("embeds")).getFirst();
      assertThat(embed).doesNotContainKey("image");
      assertThat(payload.get("content")).isEqualTo("");
      assertThat(payload.get("allowed_mentions")).isEqualTo(Map.of("parse",List.of()));
    }
    var removed=new CollectionDiscordRefreshPostgresAdapter.Round("Film",1,true,true,collection,entry,"/poster.jpg","Contributor",date);
    var payload=CollectionDiscordRefreshPostgresAdapter.payload(removed,List.of(),null,"123456789012345678");
    @SuppressWarnings("unchecked") var embed=((List<Map<String,Object>>)payload.get("embeds")).getFirst();
    assertThat(embed).doesNotContainKeys("url","image","footer","timestamp");
    assertThat(payload.get("allowed_mentions")).isEqualTo(Map.of("parse",List.of()));
  }
  @Test void largeNumberOfReviewsRemainsWithinDiscordLimits() {
    var rows=IntStream.range(0,40).mapToObj(i->new CollectionDiscordRefreshPostgresAdapter.Score("N".repeat(100),9,"*".repeat(500))).toList();
    var payload=CollectionDiscordRefreshPostgresAdapter.payload(new CollectionDiscordRefreshPostgresAdapter.Round("T".repeat(240),1,true,false,UUID.randomUUID(),UUID.randomUUID(),"/poster.jpg","A".repeat(100),OffsetDateTime.parse("2026-12-07T00:00:00Z")),rows);
    @SuppressWarnings("unchecked") var embed=((List<Map<String,Object>>)payload.get("embeds")).getFirst();
    @SuppressWarnings("unchecked") var fields=(List<Map<String,Object>>)embed.get("fields");
    assertThat(fields).hasSize(25);
    int total=((String)embed.get("title")).length()+((String)((Map<?,?>)embed.get("footer")).get("text")).length();
    for(var field:fields) {
      var value=(String)field.get("value");var name=(String)field.get("name");
      assertThat(value).startsWith("9").hasSizeLessThanOrEqualTo(1024);total+=value.length()+name.length();
    }
    assertThat(total).isLessThanOrEqualTo(6000);
  }
}
