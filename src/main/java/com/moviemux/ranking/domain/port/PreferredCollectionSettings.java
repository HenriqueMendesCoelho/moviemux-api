package com.moviemux.ranking.domain.port;
import java.util.Optional;
import java.util.UUID;
public interface PreferredCollectionSettings {
 Optional<UUID> current(UUID actor);
 Optional<UUID> set(UUID actor,UUID ranking);
 void clear(UUID actor);
}
