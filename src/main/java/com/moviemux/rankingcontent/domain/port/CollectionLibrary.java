package com.moviemux.rankingcontent.domain.port;

import com.moviemux.rankingcontent.domain.model.CollectionLibraryView.*;
import java.util.Optional;
import java.util.UUID;

public interface CollectionLibrary {
  Optional<Page> browse(UUID collection, UUID actor, Query query);
  Optional<Detail> detail(UUID collection, UUID actor, UUID entry);
  Optional<RoundPage> rounds(UUID collection,UUID actor,UUID entry,Long before,int limit);
}
