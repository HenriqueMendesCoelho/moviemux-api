package com.moviemux.integrationports;

import static org.assertj.core.api.Assertions.assertThat;
import com.moviemux.kronusintegrationtool.adapter.repository.rest.dto.MovieSummaryResponseDto;
import com.moviemux.kronusintegrationtool.adapter.repository.rest.mapper.CatalogResponseMapper;
import org.junit.jupiter.api.Test;

/** Missing provider data is not a license to persist a localized placeholder or invented metadata.
 * This contract does not enable a catalog insert into the still-incompatible legacy schema.
 */
class CatalogMissingMetadataContractTest {
  @Test void missingDirectorDescriptionAndPortugueseTitleRemainAbsentWhileFallbackCandidatesRemainSeparate() {
    var response=MovieSummaryResponseDto.builder().tmdbId(123L).originalTitle("Original title")
        .englishTitle("English title").build();
    var mapped=CatalogResponseMapper.summary(response);
    assertThat(mapped.getDirector()).isNull();
    assertThat(mapped.getDescription()).isNull();
    assertThat(mapped.getPortugueseTitle()).isNull();
    assertThat(mapped.getOriginalTitle()).isEqualTo("Original title");
    assertThat(mapped.getEnglishTitle()).isEqualTo("English title");
    assertThat(mapped.getTmdbId()).isEqualTo(123L);
  }
  @Test void absenceOfEveryTitleDoesNotInventLocalizedFallbackInStoredTransportData() {
    var mapped=CatalogResponseMapper.summary(MovieSummaryResponseDto.builder().tmdbId(456L).build());
    assertThat(mapped.getOriginalTitle()).isNull();
    assertThat(mapped.getEnglishTitle()).isNull();
    assertThat(mapped.getPortugueseTitle()).isNull();
    assertThat(mapped.getDirector()).isNull();
    assertThat(mapped.getDescription()).isNull();
  }
  @Test void localizedSynopsesAreForwardedWithoutInventingEnglishForOldKit() {
    var legacy=CatalogResponseMapper.summary(MovieSummaryResponseDto.builder().description("Português").build());
    assertThat(legacy.getDescriptionPtBr()).isEqualTo("Português");
    assertThat(legacy.getDescriptionEn()).isNull();
    var localized=CatalogResponseMapper.summary(MovieSummaryResponseDto.builder()
        .description("Legado").descriptionPtBr("Português").descriptionEn("English").build());
    assertThat(localized.getDescription()).isEqualTo("Legado");
    assertThat(localized.getDescriptionPtBr()).isEqualTo("Português");
    assertThat(localized.getDescriptionEn()).isEqualTo("English");
    var summary=new com.moviemux.kronusintegrationtool.adapter.controller.dto.MovieSummaryResponseDto(localized);
    var info=new com.moviemux.kronusintegrationtool.adapter.controller.dto.MovieInfoResponseDto(localized);
    assertThat(summary.getDescriptionPtBr()).isEqualTo("Português");
    assertThat(summary.getDescriptionEn()).isEqualTo("English");
    assertThat(info.getDescriptionPtBr()).isEqualTo("Português");
    assertThat(info.getDescriptionEn()).isEqualTo("English");
    var empty=CatalogResponseMapper.summary(MovieSummaryResponseDto.builder()
        .description(" ").descriptionPtBr(" ").descriptionEn("").build());
    assertThat(empty.getDescriptionPtBr()).isNull();
    assertThat(empty.getDescriptionEn()).isNull();
    assertThat(new com.moviemux.kronusintegrationtool.adapter.controller.dto.MovieSummaryResponseDto(legacy).getDescriptionEn()).isNull();
  }

  @Test void optionalBackdropIsOnlyPassedThroughForSafeProviderPaths() {
    var valid=CatalogResponseMapper.summary(MovieSummaryResponseDto.builder().backdropPath("/abc_def-123.jpg").build());
    assertThat(valid.getBackdropPath()).isEqualTo("/abc_def-123.jpg");
    assertThat(new com.moviemux.kronusintegrationtool.adapter.controller.dto.MovieSummaryResponseDto(valid).getBackdropPath())
        .isEqualTo("/abc_def-123.jpg");
    for(String invalid:new String[]{null,"//example.invalid/image.jpg","https://example.invalid/image.png","/../escape.jpg","/image.svg"})
      assertThat(CatalogResponseMapper.summary(MovieSummaryResponseDto.builder().backdropPath(invalid).build()).getBackdropPath()).isNull();
  }
}
