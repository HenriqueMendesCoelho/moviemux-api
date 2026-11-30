package com.moviemux.series.domain.repository;
import com.moviemux.series.domain.model.TvCollections.*;
import java.util.List;
import java.util.Set;
import java.util.UUID;
public interface TvCollectionMembership {
  Summary create(UUID actor,String name,Admission admission);
  Page<Summary> list(UUID actor,UUID after,int limit);
  Summary detail(UUID collection,UUID actor);
  Summary setAdmission(UUID collection,UUID actor,Admission admission);
  AdmissionState admission(UUID collection,UUID actor);
  void join(UUID collection,UUID actor);
  void inviteEmail(UUID collection,UUID actor,String normalizedEmail);
  List<Invitation> incoming(UUID actor);
  void accept(UUID collection,UUID invitation,UUID actor);
  List<Member> members(UUID collection,UUID actor);
  void replaceCapabilities(UUID collection,UUID membership,UUID actor,Set<Capability> capabilities);
}
