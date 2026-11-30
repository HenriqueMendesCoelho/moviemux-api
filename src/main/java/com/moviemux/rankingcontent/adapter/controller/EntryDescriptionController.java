package com.moviemux.rankingcontent.adapter.controller;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.*;
import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.rankingcontent.domain.exception.*;
import com.moviemux.rankingcontent.domain.usecase.ManageEntryDescriptionUseCase;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
@RestController
@RequestMapping({"/movies/collections/{rankingId}/entries/{entryId}/description","/rankings/{rankingId}/entries/{entryId}/description"})
public class EntryDescriptionController {
  private static final int MAX_BODY_BYTES=8192;
  private static final ObjectReader BODY=new ObjectMapper().readerFor(JsonNode.class)
      .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY,DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
  private final ManageEntryDescriptionUseCase descriptions;
  public EntryDescriptionController(ManageEntryDescriptionUseCase descriptions){this.descriptions=descriptions;}
  @PutMapping public ResponseEntity<DescriptionResponse> put(@PathVariable UUID rankingId,@PathVariable UUID entryId,
      @AuthenticationPrincipal(expression="userid") UUID account,@AuthenticationPrincipal UserDetails principal,HttpServletRequest request){
    if(account==null||principal==null)throw new RankingEntriesDeniedException();
    var actor=new RankingActor(account,principal.isEnabled()&&principal.isAccountNonLocked()&&principal.isAccountNonExpired()&&principal.isCredentialsNonExpired());
    if(request.getQueryString()!=null||request.getContentLengthLong()>MAX_BODY_BYTES)throw new InvalidEntryDescriptionException();
    try{
      byte[] bytes=request.getInputStream().readNBytes(MAX_BODY_BYTES+1);
      if(bytes.length==0||bytes.length>MAX_BODY_BYTES)throw new InvalidEntryDescriptionException();
      JsonNode body=BODY.readValue(bytes);
      if(body==null||!body.isObject()||body.size()!=1||!body.has("entry_description"))throw new InvalidEntryDescriptionException();
      return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new DescriptionResponse(
          descriptions.set(actor,rankingId,entryId,AddExistingCatalogEntryController.parseDescription(body.get("entry_description")))));
    }catch(IOException invalid){throw new InvalidEntryDescriptionException();}
  }
  @JsonInclude(JsonInclude.Include.ALWAYS) public record DescriptionResponse(String entryDescription){}
  @ExceptionHandler({InvalidEntryDescriptionException.class,MethodArgumentTypeMismatchException.class}) ResponseEntity<Map<String,String>> invalid(){return error(HttpStatus.BAD_REQUEST,"ranking.invalid_entry_description");}
  @ExceptionHandler(RankingEntriesDeniedException.class) ResponseEntity<Map<String,String>> denied(){return error(HttpStatus.NOT_FOUND,"ranking.not_found");}
  @ExceptionHandler(ArchivedCatalogEntryException.class) ResponseEntity<Map<String,String>> archived(){return error(HttpStatus.CONFLICT,"ranking.archived_read_only");}
  @ExceptionHandler({DataAccessException.class,TransactionException.class}) ResponseEntity<Map<String,String>> failed(){return error(HttpStatus.INTERNAL_SERVER_ERROR,"ranking.operation_failed");}
  private ResponseEntity<Map<String,String>> error(HttpStatus status,String code){return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("code",code));}
}
