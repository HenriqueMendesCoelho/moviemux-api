package com.moviemux.kronusintegrationtool.adapter.repository.rest.dto;

import java.time.LocalDate;
import java.util.List;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.moviemux.kronusintegrationtool.domain.model.MovieSummary;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class MovieSummaryResponseDto {

	private Long tmdbId;
	private String imdbId;
	private String portugueseTitle;
	private String englishTitle;
	private String originalTitle;
	private String director;
	private String urlImagePortuguese;
	private String urlImageEnglish;
	private String portugueseUrlTrailer;
	private String englishUrlTrailer;
	private String description;
  private String descriptionPtBr;
  private String descriptionEn;
	private List<String> genres;
	private LocalDate releaseDate;
	private Integer runtime;
	private String backdropPath;

	public MovieSummary toDomain() {
        return com.moviemux.kronusintegrationtool.adapter.repository.rest.mapper.CatalogResponseMapper.summary(this);
	}
}
