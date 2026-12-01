package com.moviemux.series.adapter.controller;

import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** An explicit fail-closed response prevents the generic exception advice returning a server error. */
@ConditionalOnProperty(name="tv.enabled",havingValue="false",matchIfMissing=true)
@RestController
public class TvUnavailableController {
  @RequestMapping({"/tv","/tv/**"})
  public ResponseEntity<Map<String,String>> unavailable(){
    return ResponseEntity.status(HttpStatus.NOT_FOUND).cacheControl(CacheControl.noStore())
        .body(Map.of("code","tv.disabled"));
  }
}
