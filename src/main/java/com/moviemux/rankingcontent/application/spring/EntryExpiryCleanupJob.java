package com.moviemux.rankingcontent.application.spring;

import java.util.UUID;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Explicit opt-in, bounded periodic cleanup; normal re-inclusion does not depend on this job. */
@Component
@ConditionalOnProperty(name="moviemux.collection-entry-expiry.enabled",havingValue="true")
public class EntryExpiryCleanupJob {
  private final JdbcTemplate jdbc;
  private final TransactionTemplate tx;
  public EntryExpiryCleanupJob(JdbcTemplate jdbc,TransactionTemplate tx){this.jdbc=jdbc;this.tx=tx;}
  @Scheduled(initialDelay=30000,fixedDelayString="PT5M")
  public void cleanup(){
    try {
      tx.executeWithoutResult(status -> {
        if(!"ACTIVE".equals(jdbc.queryForObject("select lock_legacy_board_phase()",String.class)))return;
        var ranks=jdbc.queryForList("""
            select r.id from ranking r where exists(select 1 from ranking_movie_entry e
              where e.ranking_id=r.id and e.removed_at<=clock_timestamp()-interval '24 hours')
            order by r.id limit 20 for update of r skip locked
            """,UUID.class);
        int remaining=20;
        for(UUID rank:ranks){
          var entries=jdbc.queryForList("""
              select entry_id from ranking_movie_entry where ranking_id=? and removed_at<=clock_timestamp()-interval '24 hours'
              order by removed_at,entry_id limit ? for update skip locked
              """,UUID.class,rank,remaining);
          for(UUID entry:entries){
            jdbc.queryForObject("select expire_collection_entry_if_due(?,?)",Boolean.class,rank,entry);
            if(--remaining==0)return;
          }
        }
      });
    } catch(RuntimeException failure){
      LoggerFactory.getLogger(EntryExpiryCleanupJob.class).warn("Collection entry expiry batch delayed");
    }
  }
}
