package com.moviemux.series.adapter.controller;

import com.moviemux.ranking.domain.exception.RankingCreationLimitException;
import com.moviemux.ranking.domain.exception.RankingCreationUnavailableException;
import com.moviemux.ranking.domain.exception.RankingMembershipLimitException;
import com.moviemux.series.domain.exception.*;
import java.util.Map;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes={TvCollectionsController.class,TvCollectionContentController.class,TvScopeRatingController.class})
public class TvCollectionErrorAdvice {
  @ExceptionHandler(TvCollectionHttp.Invalid.class)
  public ResponseEntity<Map<String,String>> invalid(){return error(HttpStatus.BAD_REQUEST,"tv.invalid_collection_request");}
  @ExceptionHandler(TvCollectionDeniedException.class)
  public ResponseEntity<Map<String,String>> denied(){return error(HttpStatus.NOT_FOUND,"tv.not_found");}
  @ExceptionHandler(TvCatalogNotFoundException.class)
  public ResponseEntity<Map<String,String>> providerMissing(){return error(HttpStatus.NOT_FOUND,"catalog.not_found");}
  @ExceptionHandler(TvCatalogConflictException.class)
  public ResponseEntity<Map<String,String>> conflict(){return error(HttpStatus.CONFLICT,"tv.catalog_conflict");}
  @ExceptionHandler(TvCatalogUnavailableException.class)
  public ResponseEntity<Map<String,String>> providerFailure(){return error(HttpStatus.BAD_GATEWAY,"tv.catalog_unavailable");}
  @ExceptionHandler(RankingMembershipLimitException.class)
  public ResponseEntity<Map<String,String>> quota(){return error(HttpStatus.CONFLICT,"ranking.membership_limit_reached");}
  @ExceptionHandler(RankingCreationLimitException.class)
  public ResponseEntity<Map<String,String>> ownedQuota(){return error(HttpStatus.CONFLICT,"ranking.creation_limit_reached");}
  @ExceptionHandler(RankingCreationUnavailableException.class)
  public ResponseEntity<Map<String,String>> creationUnavailable(){return error(HttpStatus.SERVICE_UNAVAILABLE,"ranking.creation_unavailable");}
  @ExceptionHandler({DataAccessException.class,TransactionException.class})
  public ResponseEntity<Map<String,String>> unavailable(){return error(HttpStatus.INTERNAL_SERVER_ERROR,"tv.operation_failed");}
  private static ResponseEntity<Map<String,String>> error(HttpStatus status,String code){return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("code",code));}
}
