package com.moviemux.series.adapter.repository.postgres;

import com.moviemux.series.domain.exception.TvCollectionDeniedException;
import com.moviemux.series.domain.model.TvCollections.*;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

@Component
class TvCollectionAccess {
  private final NamedParameterJdbcTemplate jdbc;
  TvCollectionAccess(NamedParameterJdbcTemplate jdbc){this.jdbc=jdbc;}
  record Scope(UUID collection,UUID owner,String name,Admission admission){}
  Scope lock(UUID collection){
    return jdbc.query("""
      select id,owner_user_id,name,admission from tv_collection where id=:collection for update
      """,Map.of("collection",collection),(r,i)->new Scope(r.getObject("id",UUID.class),
      r.getObject("owner_user_id",UUID.class),r.getString("name"),Admission.valueOf(r.getString("admission"))))
      .stream().findFirst().orElseThrow(TvCollectionDeniedException::new);
  }
  boolean activeAccount(UUID actor){
    return !jdbc.queryForList("""
      select u.id from "user" u join user_statistics s on s.user_id=u.id
      where u.id=:actor and s.consecutive_failed_login_attempts<10 for key share of u for share of s
      """,Map.of("actor",actor),UUID.class).isEmpty();
  }
  void enabled(UUID actor){if(!activeAccount(actor))throw new TvCollectionDeniedException();}
  List<Boolean> membership(UUID collection,UUID actor){
    return jdbc.queryForList("select active from tv_collection_membership where collection_id=:collection and user_id=:actor",
        Map.of("collection",collection,"actor",actor),Boolean.class);
  }
  Set<Capability> grants(Scope scope,UUID actor){
    if(!membership(scope.collection(),actor).contains(true))return Set.of();
    if(scope.owner().equals(actor))return EnumSet.allOf(Capability.class);
    var p=Map.of("collection",scope.collection(),"actor",actor);
    var result=EnumSet.noneOf(Capability.class);
    jdbc.queryForList("select capability from tv_collection_grant where collection_id=:collection and user_id=:actor",p,String.class)
      .forEach(v->result.add(Capability.valueOf(v)));
    return result;
  }
  Scope require(UUID collection,UUID actor,Capability... required){
    var scope=lock(collection);enabled(actor);
    var grants=grants(scope,actor);
    if(!membership(collection,actor).contains(true)||!grants.containsAll(List.of(required)))throw new TvCollectionDeniedException();
    return scope;
  }
  Scope owner(UUID collection,UUID actor){
    var scope=require(collection,actor,Capability.READ);
    if(!scope.owner().equals(actor))throw new TvCollectionDeniedException();
    return scope;
  }
  boolean allowed(Scope scope,UUID actor,Capability capability){
    return grants(scope,actor).contains(capability);
  }
}
