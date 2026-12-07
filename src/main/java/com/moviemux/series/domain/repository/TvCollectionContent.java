package com.moviemux.series.domain.repository;
import com.moviemux.series.domain.model.TvCatalog;
import com.moviemux.rankingcontent.domain.model.RatingComment;
import com.moviemux.series.domain.model.TvCollections.*;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
public interface TvCollectionContent {
  Page<Entry> entries(UUID collection,UUID actor,UUID after,int limit);
  Optional<Entry> attachExisting(UUID collection,UUID actor,long tmdbId);
  Entry attachFetched(UUID collection,UUID actor,TvCatalog.SeriesDetails details,OffsetDateTime fetchedAt);
  List<Season> seasons(UUID collection,UUID entry,UUID actor);
  SeasonSource syncSource(UUID collection,UUID entry,UUID season,UUID actor);
  void sync(UUID collection,UUID entry,UUID season,UUID actor,SeasonSource prior,TvCatalog.SeasonDetails details,OffsetDateTime fetchedAt);
  List<Episode> episodes(UUID collection,UUID entry,UUID season,UUID actor);
  EpisodeDetail episode(UUID collection,UUID entry,UUID episode,UUID actor);
  Reviews reviews(UUID collection,UUID entry,UUID episode,UUID actor);
  default Rating rate(UUID collection,UUID entry,UUID episode,UUID actor,int score){return rate(collection,entry,episode,actor,score,RatingComment.omitted());}
  Rating rate(UUID collection,UUID entry,UUID episode,UUID actor,int score,RatingComment comment);
  Disclosure reveal(UUID collection,UUID entry,UUID episode,UUID actor);
}
