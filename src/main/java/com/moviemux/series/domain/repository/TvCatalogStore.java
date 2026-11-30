package com.moviemux.series.domain.repository;
import com.moviemux.series.domain.model.TvCatalog;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

public interface TvCatalogStore {
  Optional<UUID> findSeries(long tmdbId);
  UUID saveSeries(TvCatalog.SeriesDetails details,OffsetDateTime fetchedAt);
  UUID saveSeason(UUID seriesId,TvCatalog.SeasonDetails details,OffsetDateTime fetchedAt);
}
