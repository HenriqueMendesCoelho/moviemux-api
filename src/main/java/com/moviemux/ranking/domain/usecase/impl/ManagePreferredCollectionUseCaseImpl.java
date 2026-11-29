package com.moviemux.ranking.domain.usecase.impl;
import com.moviemux.ranking.domain.exception.RankingAccessDeniedException;
import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.ranking.domain.port.PreferredCollectionSettings;
import com.moviemux.ranking.domain.usecase.ManagePreferredCollectionUseCase;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service
@Transactional
public class ManagePreferredCollectionUseCaseImpl implements ManagePreferredCollectionUseCase {
 private final PreferredCollectionSettings settings;
 public ManagePreferredCollectionUseCaseImpl(PreferredCollectionSettings settings){this.settings=settings;}
 @Override @Transactional(readOnly=true) public UUID current(RankingActor actor){return settings.current(account(actor)).orElse(null);}
 @Override public UUID set(RankingActor actor,UUID ranking){
  var id=account(actor);
  if(ranking==null)throw new RankingAccessDeniedException();
  return settings.set(id,ranking).filter(ranking::equals).orElseThrow(RankingAccessDeniedException::new);
 }
 @Override public void clear(RankingActor actor){settings.clear(account(actor));}
 private UUID account(RankingActor actor){if(actor==null||!actor.accountEnabled())throw new RankingAccessDeniedException();return actor.userId();}
}
