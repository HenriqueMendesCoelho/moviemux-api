package com.moviemux.rankingcontent.domain.usecase;
import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.rankingcontent.domain.model.BulkRatingCopyCommand;
import com.moviemux.rankingcontent.domain.model.OwnRoundRating;
import java.util.List;
public interface ApplyOwnRatingsBulkUseCase {
  List<OwnRoundRating> apply(RankingActor actor,BulkRatingCopyCommand command);
}
