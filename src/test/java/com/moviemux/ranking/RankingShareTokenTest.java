package com.moviemux.ranking;
import static org.assertj.core.api.Assertions.*;
import com.moviemux.ranking.domain.model.RankingShareToken;
import org.junit.jupiter.api.Test;

class RankingShareTokenTest {
  @Test void canonicalEntropyAndDigestIndependentOfPersistence() {
    String token=RankingShareToken.generate(),other=RankingShareToken.generate();
    assertThat(token).hasSize(43).isNotEqualTo(other);
    assertThat(RankingShareToken.valid(token)).isTrue();
    assertThat(RankingShareToken.valid(null)).isFalse();
    assertThat(RankingShareToken.valid(token+"=")).isFalse();
    assertThat(RankingShareToken.valid(token.substring(0,42)+"B")).isFalse();
    assertThat(RankingShareToken.digest(token)).hasSize(32).containsExactly(RankingShareToken.digest(token));
    assertThat(RankingShareToken.digest(token)).isNotEqualTo(RankingShareToken.digest(other));
    assertThatThrownBy(()->RankingShareToken.digest("malformed")).isInstanceOf(IllegalArgumentException.class);
  }
}
