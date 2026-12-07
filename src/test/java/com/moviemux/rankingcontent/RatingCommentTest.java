package com.moviemux.rankingcontent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.moviemux.rankingcontent.domain.exception.InvalidOwnRoundRatingException;
import com.moviemux.rankingcontent.domain.model.RatingComment;
import com.moviemux.rankingcontent.domain.model.CollectionRoundReviews;
import java.util.ArrayList;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RatingCommentTest {
  @Test void distinguishesOmittedFromExplicitClear() {
    assertThat(RatingComment.omitted()).isEqualTo(new RatingComment(false, null));
    assertThat(RatingComment.supplied(null)).isEqualTo(new RatingComment(true, null));
    assertThat(RatingComment.supplied(" \t\n\r\u00a0\u3000")).isEqualTo(RatingComment.supplied(null));
    assertThatThrownBy(() -> new RatingComment(false, "not omitted"))
        .isInstanceOf(InvalidOwnRoundRatingException.class);
  }

  @Test void normalizesEdgesAndLineEndingsWithoutInterpretingText() {
    assertThat(RatingComment.supplied("\t\u00a0<film> 🎬\r\nsecond\rthird\tfourth\u3000\n").value())
        .isEqualTo("<film> 🎬\nsecond\nthird\tfourth");
    assertThat(RatingComment.supplied("x".repeat(500)).value()).hasSize(500);
    assertThat(RatingComment.supplied("private review").toString()).doesNotContain("private review");
  }

  @Test void rejectsOversizedAndInvalidControlOrSurrogateCharacters() {
    for (String invalid : new String[]{"x".repeat(501), "a\u0000b", "a\u001fb", "a\u007fb",
        "a" + (char) 0xd800, "a" + (char) 0xdc00}) {
      assertThatThrownBy(() -> RatingComment.supplied(invalid))
          .isInstanceOf(InvalidOwnRoundRatingException.class);
    }
  }

  @Test void reviewAndOwnStatusKeepCommentsOutOfDiagnostics() {
    var id = UUID.randomUUID();
    var own = new CollectionRoundReviews.OwnStatus(id, true, 9, null, "private review");
    assertThat(own.comment()).isEqualTo("private review");
    assertThat(own.toString()).doesNotContain("private review", id.toString());
    assertThat(new CollectionRoundReviews.OwnStatus(id, true, 9).comment()).isNull();
    assertThat(new CollectionRoundReviews.OwnStatus(id, true, 9, null).comment()).isNull();
    var review = new CollectionRoundReviews.Review(id, "Viewer", false, true, 9, null, null, null, null, "private review");
    assertThat(review.comment()).isEqualTo("private review");
    assertThat(review.toString()).doesNotContain("private review", "Viewer", id.toString());
    assertThat(new CollectionRoundReviews.Review(id, "Viewer", false, true, 9, null, null).comment()).isNull();
    assertThat(new CollectionRoundReviews.Review(id, "Viewer", false, true, 9, null, null, null).comment()).isNull();
    assertThat(new CollectionRoundReviews.Review(id, "Viewer", false, true, 9, null, null, null, null).comment()).isNull();
  }

  @Test void participationIsAnImmutableSnapshotWithoutReviewContents() {
    var participant = new CollectionRoundReviews.Participant(UUID.randomUUID(), "Viewer", false, true);
    var source = new ArrayList<CollectionRoundReviews.Participant>();
    source.add(participant);
    var snapshot = new CollectionRoundReviews.Participation(UUID.randomUUID(), false, source, 1);
    source.clear();
    assertThat(snapshot.items()).containsExactly(participant);
    assertThat(snapshot.total()).isEqualTo(1);
    assertThat(snapshot.revealed()).isFalse();
    assertThat(participant.toString()).doesNotContain("Viewer", participant.publicCode().toString());
    assertThatThrownBy(() -> snapshot.items().clear()).isInstanceOf(UnsupportedOperationException.class);
  }
}
