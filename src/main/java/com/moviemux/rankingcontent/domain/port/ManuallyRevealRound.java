package com.moviemux.rankingcontent.domain.port;
import com.moviemux.rankingcontent.domain.model.RoundRevealView;
import java.util.UUID;
public interface ManuallyRevealRound {
  RoundRevealView reveal(UUID rankingId,UUID entryId,UUID roundId,UUID actorId);
}
