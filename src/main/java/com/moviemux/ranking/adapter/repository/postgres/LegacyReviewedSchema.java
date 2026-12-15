package com.moviemux.ranking.adapter.repository.postgres;

import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/** Ordered Flyway versions reviewed for the offline legacy ranking tools. */
final class LegacyReviewedSchema {
  private static final int FIRST_SUPPORTED_COUNT = 8;
  private static final List<String> VERSIONS = Stream.concat(
      IntStream.rangeClosed(1, 49).mapToObj(Integer::toString),
      Stream.of("49.1","50","51","52","53")).toList();

  private LegacyReviewedSchema() {}

  static String currentVersion() {
    return VERSIONS.getLast();
  }

  static boolean isCurrent(List<String> versions) {
    return VERSIONS.equals(versions);
  }

  static boolean isSupportedHistory(List<String> versions) {
    int count = versions.size();
    return count >= FIRST_SUPPORTED_COUNT && count <= VERSIONS.size()
        && VERSIONS.subList(0, count).equals(versions);
  }
}
