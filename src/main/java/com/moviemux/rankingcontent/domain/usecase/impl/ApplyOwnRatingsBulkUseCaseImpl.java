package com.moviemux.rankingcontent.domain.usecase.impl;

import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.rankingcontent.domain.exception.InvalidRatingCopyException;
import com.moviemux.rankingcontent.domain.exception.RankingEntriesDeniedException;
import com.moviemux.rankingcontent.domain.exception.RatingCopyUnavailableException;
import com.moviemux.rankingcontent.domain.model.BulkRatingCopyCommand;
import com.moviemux.rankingcontent.domain.model.OpenedRatingCopyPreview;
import com.moviemux.rankingcontent.domain.model.OwnRoundRating;
import com.moviemux.rankingcontent.domain.model.RatingCopyContext;
import com.moviemux.rankingcontent.domain.port.ApplyOwnRatingCopy;
import com.moviemux.rankingcontent.domain.port.OpenOwnRatingCopyPreview;
import com.moviemux.rankingcontent.domain.usecase.ApplyOwnRatingCopyUseCase;
import com.moviemux.rankingcontent.domain.usecase.ApplyOwnRatingsBulkUseCase;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ApplyOwnRatingsBulkUseCaseImpl implements ApplyOwnRatingsBulkUseCase {
  private static final Pattern TOKEN=Pattern.compile("[A-Za-z0-9_-]{264}");
  private final OpenOwnRatingCopyPreview opener;
  private final ApplyOwnRatingCopy writes;
  private final ApplyOwnRatingCopyUseCase single;
  public ApplyOwnRatingsBulkUseCaseImpl(OpenOwnRatingCopyPreview opener,ApplyOwnRatingCopy writes,ApplyOwnRatingCopyUseCase single){
    this.opener=Objects.requireNonNull(opener);this.writes=Objects.requireNonNull(writes);this.single=Objects.requireNonNull(single);
  }

  @Override @Transactional(isolation=Isolation.READ_COMMITTED)
  public List<OwnRoundRating> apply(RankingActor actor,BulkRatingCopyCommand batch){
    if(actor==null||!actor.accountEnabled())throw new RankingEntriesDeniedException();
    if(batch==null||batch.sourceRankingId()==null||batch.destinationRankingId()==null||batch.items()==null
        ||batch.items().isEmpty()||batch.items().size()>50)throw new InvalidRatingCopyException();
    if(batch.sourceRankingId().equals(batch.destinationRankingId()))throw new RankingEntriesDeniedException();
    var targets=new ArrayList<RatingCopyContext>();
    var targetSet=new HashSet<RatingCopyContext>();var tokens=new HashSet<String>();
    // Validate all shape/duplicate input before opening even the first token.
    for(var item:batch.items()){
      if(item==null||item.destinationEntryId()==null||item.destinationRoundId()==null||item.previewToken()==null
          ||!TOKEN.matcher(item.previewToken()).matches())throw new InvalidRatingCopyException();
      var target=new RatingCopyContext(batch.destinationRankingId(),item.destinationEntryId(),item.destinationRoundId());
      if(!targetSet.add(target)||!tokens.add(item.previewToken()))throw new InvalidRatingCopyException();
      targets.add(target);
    }
    var operations=new HashSet<UUID>();
    // Fully preflight authenticated actor, source and exact target of every sealed command.
    // Every write will therefore reacquire the same two ranking locks in existing sorted order.
    for(int i=0;i<batch.items().size();i++){
      final OpenedRatingCopyPreview command;
      try{command=opener.open(batch.items().get(i).previewToken());}
      catch(RatingCopyUnavailableException unavailable){
        targets.forEach(target->writes.requireTarget(actor.userId(),target));
        throw new RatingCopyUnavailableException();
      }
      if(command==null||command.actorId()==null||command.pair()==null||!complete(command.pair().source())
          ||!complete(command.pair().destination())||command.operationId()==null||command.expiresAt()==null
          ||command.source()==null||command.source().createdAt()==null||command.source().score()==null
          ||command.source().score()<0||command.source().score()>10)throw new InvalidRatingCopyException();
      if(!actor.userId().equals(command.actorId())||!batch.sourceRankingId().equals(command.pair().source().rankingId())
          ||!targets.get(i).equals(command.pair().destination()))throw new RankingEntriesDeniedException();
      if(!operations.add(command.operationId()))throw new InvalidRatingCopyException();
    }
    var receipts=new ArrayList<OwnRoundRating>();
    // REQUIRED single use case joins this transaction. Any failure propagates and rolls back all
    // inserts, copy receipts and no-award dedup claims. No partial response or suppressed exception.
    for(int i=0;i<batch.items().size();i++)
      receipts.add(single.apply(actor,targets.get(i),batch.items().get(i).previewToken()));
    return List.copyOf(receipts);
  }
  private static boolean complete(RatingCopyContext context){
    return context!=null&&context.rankingId()!=null&&context.entryId()!=null&&context.roundId()!=null;
  }
}
