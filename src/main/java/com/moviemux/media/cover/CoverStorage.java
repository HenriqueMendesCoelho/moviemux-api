package com.moviemux.media.cover;
import java.util.UUID;
public interface CoverStorage extends AutoCloseable{
 boolean enabled();
 void put(CoverKind kind,UUID version,byte[] image);
 byte[] get(CoverKind kind,UUID version);
 void delete(CoverKind kind,UUID version);
 @Override default void close(){}
}
