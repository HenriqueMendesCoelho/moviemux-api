package com.moviemux.ranking.adapter.controller;

import java.util.Map;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Keep persistence details out of ranking HTTP responses without changing unrelated APIs. */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(basePackages = "com.moviemux.ranking.adapter.controller")
public class RankingPersistenceErrorAdvice {
  @ExceptionHandler(com.moviemux.ranking.domain.exception.RankingMembershipLimitException.class)
  public ResponseEntity<Map<String, String>> membershipLimitReached() {
    return ResponseEntity.status(HttpStatus.CONFLICT).cacheControl(CacheControl.noStore())
        .body(Map.of("code", "ranking.membership_limit_reached"));
  }

  @ExceptionHandler({DataAccessException.class, TransactionException.class})
  public ResponseEntity<Map<String, String>> operationFailed() {
    return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).cacheControl(CacheControl.noStore())
        .body(Map.of("code", "ranking.operation_failed"));
  }
}
