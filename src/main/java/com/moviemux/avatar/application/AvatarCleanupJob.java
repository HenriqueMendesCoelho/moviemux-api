package com.moviemux.avatar.application;

import com.moviemux.avatar.adapter.repository.postgres.AvatarJournal;
import com.moviemux.avatar.domain.AvatarStorage;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class AvatarCleanupJob {
 private final AvatarJournal journal;
 private final AvatarStorage storage;
 public AvatarCleanupJob(AvatarJournal journal,AvatarStorage storage){this.journal=journal;this.storage=storage;}
 @Scheduled(initialDelay=60000,fixedDelayString="PT5M")
 public void run(){
   if(!storage.enabled())return;
   for(int i=0;i<10;i++)if(!journal.cleanupOne(storage))break;
 }
}
