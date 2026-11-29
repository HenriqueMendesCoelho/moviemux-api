package com.moviemux.rankingcontent.domain.usecase.impl;

import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.rankingcontent.domain.exception.InvalidRankingEntriesPageException;
import com.moviemux.rankingcontent.domain.exception.RankingEntriesDeniedException;
import com.moviemux.rankingcontent.domain.model.CollectionLibraryView.*;
import com.moviemux.rankingcontent.domain.port.CollectionLibrary;
import com.moviemux.rankingcontent.domain.usecase.ReadCollectionLibraryUseCase;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class ReadCollectionLibraryUseCaseImpl implements ReadCollectionLibraryUseCase {
  private final CollectionLibrary library;
  public ReadCollectionLibraryUseCaseImpl(CollectionLibrary library){this.library=library;}
  @Override public Page browse(RankingActor actor,UUID collection,Query query){
    var account=actorId(actor,collection);
    if(query==null || query.title()==null || query.title().length()>150 || query.order()==null ||
        query.page()<1 || query.page()>3334 || query.size()<1 || query.size()>30 ||
        query.genres().size()>20 || query.genres().stream().anyMatch(id->id==null||id<1) ||
        query.genres().stream().distinct().count()!=query.genres().size())
      throw new InvalidRankingEntriesPageException();
    return library.browse(collection,account,query).orElseThrow(RankingEntriesDeniedException::new);
  }
  @Override public Detail detail(RankingActor actor,UUID collection,UUID entry){
    var account=actorId(actor,collection);
    if(entry==null)throw new RankingEntriesDeniedException();
    return library.detail(collection,account,entry).filter(d->entry.equals(d.film().entryId())).orElseThrow(RankingEntriesDeniedException::new);
  }
  @Override public RoundPage rounds(RankingActor actor,UUID collection,UUID entry,Long before,int limit){
    var account=actorId(actor,collection);
    if(entry==null)throw new RankingEntriesDeniedException();
    if(limit<1||limit>100||(before!=null&&before<1))throw new InvalidRankingEntriesPageException();
    return library.rounds(collection,account,entry,before,limit).orElseThrow(RankingEntriesDeniedException::new);
  }
  private UUID actorId(RankingActor actor,UUID collection){
    if(actor==null||!actor.accountEnabled()||collection==null)throw new RankingEntriesDeniedException();
    return actor.userId();
  }
}
