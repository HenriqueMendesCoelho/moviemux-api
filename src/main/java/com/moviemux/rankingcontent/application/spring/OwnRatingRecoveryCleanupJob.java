package com.moviemux.rankingcontent.application.spring;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class OwnRatingRecoveryCleanupJob {
  private final JdbcTemplate jdbc;

  public OwnRatingRecoveryCleanupJob(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Scheduled(initialDelay = 60000, fixedDelayString = "PT5M")
  @Transactional
  public void cleanup() {
    jdbc.update("""
        delete from ranking_movie_rating_recovery recovery using (
          select ranking_id,round_id,author_id from ranking_movie_rating_recovery
          where removed_at<=clock_timestamp()-interval '24 hours'
          order by removed_at limit 500 for update skip locked
        ) expired
        where recovery.ranking_id=expired.ranking_id and recovery.round_id=expired.round_id
          and recovery.author_id=expired.author_id
        """);
  }
}
