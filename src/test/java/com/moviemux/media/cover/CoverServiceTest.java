package com.moviemux.media.cover;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.moviemux.avatar.adapter.image.AvatarImageProcessor;
import com.moviemux.avatar.domain.AvatarFailure;
import java.util.UUID;
import org.junit.jupiter.api.Test;
class CoverServiceTest{
 private final CoverStorage storage=mock(CoverStorage.class);
 private final CoverJournal journal=mock(CoverJournal.class);
 private final AvatarImageProcessor processor=mock(AvatarImageProcessor.class);
 private final CoverService service=new CoverService(storage,journal,processor);
 private final UUID actor=UUID.randomUUID(),resource=UUID.randomUUID(),version=UUID.randomUUID();
 @Test void storageFailureDoesNotActivateNewPointer(){
  when(storage.enabled()).thenReturn(true);
  when(processor.processCover("image/jpeg",new byte[]{1})).thenReturn(new byte[]{2});
  when(journal.stage(CoverKind.COLLECTION,actor,resource)).thenReturn(version);
  doThrow(new AvatarFailure(AvatarFailure.Reason.UNAVAILABLE)).when(storage).put(CoverKind.COLLECTION,version,new byte[]{2});
  assertThatThrownBy(()->service.upload(CoverKind.COLLECTION,actor,resource,"image/jpeg",new byte[]{1})).isInstanceOf(AvatarFailure.class);
  verify(journal,never()).activate(any(),any(),any(),any());
 }
 @Test void authorizedStateMustBeRecheckedAfterStorageRead(){
  when(storage.enabled()).thenReturn(true);
  when(journal.access(CoverKind.WATCHLIST,actor,resource)).thenReturn(new CoverJournal.Access(version,false))
    .thenThrow(new AvatarFailure(AvatarFailure.Reason.NOT_FOUND));
  when(storage.get(CoverKind.WATCHLIST,version)).thenReturn(new byte[]{1});
  assertThatThrownBy(()->service.image(CoverKind.WATCHLIST,actor,resource)).isInstanceOfSatisfying(AvatarFailure.class,
   e->assertThat(e.reason()).isEqualTo(AvatarFailure.Reason.NOT_FOUND));
 }
 @Test void disabledStorageCannotReturnVersion(){
  when(journal.access(CoverKind.WATCHLIST,actor,resource)).thenReturn(new CoverJournal.Access(version,true));
  assertThat(service.state(CoverKind.WATCHLIST,actor,resource)).isEqualTo(new CoverService.State(false,false,null));
 }
}
