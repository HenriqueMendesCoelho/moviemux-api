package com.moviemux.recommendations;
import static org.assertj.core.api.Assertions.*;
import com.moviemux.recommendations.domain.exception.RecommendationFailure;
import com.moviemux.recommendations.domain.model.RecommendationInput;
import org.junit.jupiter.api.Test;
class RecommendationInputTest {
 @Test void optionalBoundedUnicodeTextAndSafePoster(){
  assertThat(RecommendationInput.text(null,5,true,true)).isNull();
  assertThat(RecommendationInput.text("  ",5,true,true)).isNull();
  assertThat(RecommendationInput.text("  🎬 Olá ",5,false,true)).isEqualTo("🎬 Olá");
  assertThat(RecommendationInput.text("a\nb\t",5,false,true)).isEqualTo("a\nb");
  assertThat(RecommendationInput.poster(null)).isNull();
  assertThat(RecommendationInput.poster("/safe_X-1.jpg")).isEqualTo("/safe_X-1.jpg");
  for(String wrong:java.util.List.of("https://example.invalid/x.jpg","/../file.jpg","/file.svg","/a.jpg?x=1"))
   assertThatThrownBy(()->RecommendationInput.poster(wrong)).isInstanceOf(RecommendationFailure.class);
  assertThatThrownBy(()->RecommendationInput.text(null,5,false,false)).isInstanceOf(RecommendationFailure.class);
  assertThatThrownBy(()->RecommendationInput.text(" ",5,false,false)).isInstanceOf(RecommendationFailure.class);
  assertThatThrownBy(()->RecommendationInput.text("abcdef",5,false,false)).isInstanceOf(RecommendationFailure.class);
  assertThatThrownBy(()->RecommendationInput.text("a\nb",5,false,false)).isInstanceOf(RecommendationFailure.class);
  assertThatThrownBy(()->RecommendationInput.text("a\u0000b",5,false,true)).isInstanceOf(RecommendationFailure.class);
 }
}
