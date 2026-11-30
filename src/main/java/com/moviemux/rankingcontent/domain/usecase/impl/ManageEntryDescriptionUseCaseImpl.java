package com.moviemux.rankingcontent.domain.usecase.impl;
import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.rankingcontent.domain.exception.RankingEntriesDeniedException;
import com.moviemux.rankingcontent.domain.model.EntryDescription;
import com.moviemux.rankingcontent.domain.port.WriteEntryDescription;
import com.moviemux.rankingcontent.domain.usecase.ManageEntryDescriptionUseCase;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service
@Transactional
public class ManageEntryDescriptionUseCaseImpl implements ManageEntryDescriptionUseCase {
  private final WriteEntryDescription writer;
  public ManageEntryDescriptionUseCaseImpl(WriteEntryDescription writer){this.writer=writer;}
  @Override public String set(RankingActor actor, UUID rankingId, UUID entryId, String description){
    if(actor==null||!actor.accountEnabled()||rankingId==null||entryId==null)throw new RankingEntriesDeniedException();
    String normalized=EntryDescription.normalize(description);
    writer.write(rankingId,entryId,actor.userId(),normalized);
    return normalized;
  }
}
