package com.moviemux.media.cover;

import com.moviemux.avatar.adapter.image.AvatarImageProcessor;
import com.moviemux.avatar.domain.AvatarFailure;
import static com.moviemux.avatar.domain.AvatarFailure.Reason.*;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class CoverService {
 private final CoverStorage storage;private final CoverJournal journal;private final AvatarImageProcessor processor;
 public CoverService(CoverStorage storage,CoverJournal journal,AvatarImageProcessor processor){this.storage=storage;this.journal=journal;this.processor=processor;}
 public record State(boolean enabled,boolean editable,UUID version){}
 public State state(CoverKind kind,UUID actor,UUID resource){
  var access=journal.access(kind,actor,resource);
  return new State(storage.enabled(),storage.enabled()&&access.editable(),storage.enabled()?access.version():null);
 }
 public State upload(CoverKind kind,UUID actor,UUID resource,String mime,byte[] original){
  requireEnabled();processor.validate(mime,original);journal.consume(kind,actor,resource);
  byte[] compressed=processor.processCover(mime,original);
  UUID version=journal.stage(kind,actor,resource);storage.put(kind,version,compressed);
  journal.activate(kind,actor,resource,version);return state(kind,actor,resource);
 }
 public State remove(CoverKind kind,UUID actor,UUID resource){
  requireEnabled();journal.remove(kind,actor,resource);return state(kind,actor,resource);
 }
 public byte[] image(CoverKind kind,UUID actor,UUID resource){return image(kind,()->journal.access(kind,actor,resource));}
 public byte[] publicImage(UUID resource,String token){return image(CoverKind.COLLECTION,()->journal.publicAccess(resource,token));}
 private byte[] image(CoverKind kind,Supplier<CoverJournal.Access> access){
  if(!storage.enabled())throw new AvatarFailure(NOT_FOUND);
  UUID version=access.get().version();if(version==null)throw new AvatarFailure(NOT_FOUND);
  byte[] result=storage.get(kind,version);
  if(!version.equals(access.get().version()))throw new AvatarFailure(NOT_FOUND);
  return result;
 }
 private void requireEnabled(){if(!storage.enabled())throw new AvatarFailure(DISABLED);}
 @Scheduled(initialDelay=60000,fixedDelayString="PT5M")
 public void cleanup(){if(storage.enabled())for(int i=0;i<10;i++)if(!journal.cleanupOne(storage))break;}
}
