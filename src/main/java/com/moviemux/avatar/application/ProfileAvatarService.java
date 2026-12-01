package com.moviemux.avatar.application;

import com.moviemux.avatar.adapter.image.AvatarImageProcessor;
import com.moviemux.avatar.adapter.repository.postgres.AvatarJournal;
import com.moviemux.avatar.domain.AvatarFailure;
import static com.moviemux.avatar.domain.AvatarFailure.Reason.*;
import com.moviemux.avatar.domain.AvatarStorage;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class ProfileAvatarService {
 private final AvatarStorage storage;
 private final AvatarJournal journal;
 private final AvatarImageProcessor processor;
 public ProfileAvatarService(AvatarStorage storage,AvatarJournal journal,AvatarImageProcessor processor){this.storage=storage;this.journal=journal;this.processor=processor;}
 public record State(boolean enabled,String avatarUrl){}
 public State state(UUID actor){
   UUID version=journal.current(actor);
   return new State(storage.enabled(),storage.enabled()&&version!=null?path(version):null);
 }
 public State upload(UUID actor,String mime,byte[] original){
   requireEnabled();processor.validate(mime,original);
   // Separate committed quota, processing, journal and pointer transactions; no DB transaction spans PUT.
   journal.consume(actor);
   byte[] processed=processor.process(mime,original);
   UUID version=journal.stage(actor);
   storage.put(version,processed);
   journal.activate(actor,version);
   return new State(true,path(version));
 }
 public State remove(UUID actor){requireEnabled();journal.remove(actor);return new State(true,null);}
 public byte[] image(UUID actor,UUID version){
   if(!storage.enabled()||!journal.visible(actor,version))throw new AvatarFailure(NOT_FOUND);
   byte[] image=storage.get(version);
   // Rotation, removal, blocks or membership revocation during storage I/O cannot serve stale bytes.
   if(!journal.visible(actor,version))throw new AvatarFailure(NOT_FOUND);
   return image;
 }
 private String path(UUID version){return "/avatars/"+version;}
 private void requireEnabled(){if(!storage.enabled())throw new AvatarFailure(DISABLED);}
}
