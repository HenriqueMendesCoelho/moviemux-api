package com.moviemux.avatar.domain;
import java.util.UUID;
public interface AvatarStorage extends AvatarAvailability,AutoCloseable {
 void put(UUID version,byte[] processed);
 byte[] get(UUID version);
 void delete(UUID version);
 @Override default void close(){}
}
