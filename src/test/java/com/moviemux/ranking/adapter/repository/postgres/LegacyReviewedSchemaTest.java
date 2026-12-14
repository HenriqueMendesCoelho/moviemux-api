package com.moviemux.ranking.adapter.repository.postgres;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class LegacyReviewedSchemaTest {
  @Test
  void acceptsOnlyReviewedOrderedHistory() {
    var history = new ArrayList<>(IntStream.rangeClosed(1, 49).mapToObj(Integer::toString).toList());
    assertThat(LegacyReviewedSchema.isSupportedHistory(history.subList(0, 7))).isFalse();
    for (int size = 8; size <= 49; size++) {
      assertThat(LegacyReviewedSchema.isSupportedHistory(history.subList(0, size))).isTrue();
    }
    assertThat(LegacyReviewedSchema.isCurrent(history)).isFalse();
    history.add("49.1");
    assertThat(LegacyReviewedSchema.isCurrent(history)).isTrue();
    assertThat(LegacyReviewedSchema.isSupportedHistory(history)).isTrue();
    history.add("50");
    assertThat(LegacyReviewedSchema.isSupportedHistory(history)).isFalse();
    history.removeLast();
    Collections.swap(history, 10, 11);
    assertThat(LegacyReviewedSchema.isSupportedHistory(history)).isFalse();
    assertThat(LegacyReviewedSchema.isCurrent(history)).isFalse();
  }
}
