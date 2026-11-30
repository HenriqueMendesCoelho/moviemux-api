package com.moviemux.series.domain.repository;
import com.moviemux.series.domain.model.TvCatalog;
public interface TvCatalogProvider {
  TvCatalog.SearchPage search(String query,int page,String language);
  TvCatalog.SeriesDetails series(long tmdbId,String language);
  TvCatalog.SeasonDetails season(long tmdbId,int seasonNumber,String language);
}
