package com.moviemux.roulette;

import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({"/movies/collections/{collection}/roulette", "/rankings/{collection}/roulette"})
public class RouletteController {
  private final RouletteStore store;
  public RouletteController(RouletteStore store){this.store=store;}

  @GetMapping
  public ResponseEntity<RouletteStore.Lobby> lobby(@PathVariable String collection,HttpServletRequest req,
    @AuthenticationPrincipal(expression="userid") UUID actor,@AuthenticationPrincipal UserDetails principal){
    query(req,Set.of()); return ok(store.lobby(id(collection),actor(actor,principal)));
  }
  @GetMapping("/candidates")
  public ResponseEntity<RouletteStore.MemberPage> candidates(@PathVariable String collection,HttpServletRequest req,
    @AuthenticationPrincipal(expression="userid") UUID actor,@AuthenticationPrincipal UserDetails principal){
    query(req,Set.of("after"));String after=req.getParameter("after");
    return ok(store.candidates(id(collection),actor(actor,principal),after==null?null:id(after)));
  }
  @GetMapping("/lists")
  public ResponseEntity<List<RouletteStore.OwnList>> lists(@PathVariable String collection,HttpServletRequest req,
    @AuthenticationPrincipal(expression="userid") UUID actor,@AuthenticationPrincipal UserDetails principal){
    query(req,Set.of());return ok(store.lists(id(collection),actor(actor,principal)));
  }
  @PostMapping
  public ResponseEntity<RouletteStore.Room> create(@PathVariable String collection,HttpServletRequest req,
    @RequestBody Map<String,Object> body,
    @AuthenticationPrincipal(expression="userid") UUID actor,@AuthenticationPrincipal UserDetails principal){
    query(req,Set.of());fields(body,"rule","invitees");
    if(!(body.get("rule") instanceof String rule))throw new RouletteStore.Invalid();
    RouletteStore.Rule policy;
    try{policy=RouletteStore.Rule.valueOf(rule);}catch(IllegalArgumentException invalid){throw new RouletteStore.Invalid();}
    return ok(store.create(id(collection),actor(actor,principal),policy,ids(body.get("invitees"),29)));
  }
  @GetMapping("/{event}")
  public ResponseEntity<RouletteStore.Room> get(@PathVariable String collection,@PathVariable String event,HttpServletRequest req,
    @AuthenticationPrincipal(expression="userid") UUID actor,@AuthenticationPrincipal UserDetails principal){
    query(req,Set.of());return ok(store.get(id(collection),id(event),actor(actor,principal)));
  }
  @PutMapping("/{event}/consent")
  public ResponseEntity<RouletteStore.Room> consent(@PathVariable String collection,@PathVariable String event,HttpServletRequest req,
    @RequestBody Map<String,Object> body,
    @AuthenticationPrincipal(expression="userid") UUID actor,@AuthenticationPrincipal UserDetails principal){
    query(req,Set.of());fields(body,"accepted","list_ids");
    if(!Boolean.TRUE.equals(body.get("accepted")))throw new RouletteStore.Invalid();
    return ok(store.consent(id(collection),id(event),actor(actor,principal),true,ids(body.get("list_ids"),30)));
  }
  @PostMapping("/{event}/spin")
  public ResponseEntity<RouletteStore.Room> spin(@PathVariable String collection,@PathVariable String event,HttpServletRequest req,
    @RequestBody Map<String,Object> body,
    @AuthenticationPrincipal(expression="userid") UUID actor,@AuthenticationPrincipal UserDetails principal){
    query(req,Set.of());fields(body,"expected_revision");
    if(!(body.get("expected_revision") instanceof Integer revision)||revision<0||revision>=RouletteStore.SPINS)throw new RouletteStore.Invalid();
    return ok(store.spin(id(collection),id(event),actor(actor,principal),revision));
  }
  @DeleteMapping("/{event}/participation")
  public ResponseEntity<Void> leave(@PathVariable String collection,@PathVariable String event,HttpServletRequest req,
    @AuthenticationPrincipal(expression="userid") UUID actor,@AuthenticationPrincipal UserDetails principal){
    query(req,Set.of());store.leave(id(collection),id(event),actor(actor,principal));return empty();
  }
  @DeleteMapping("/{event}")
  public ResponseEntity<Void> close(@PathVariable String collection,@PathVariable String event,HttpServletRequest req,
    @AuthenticationPrincipal(expression="userid") UUID actor,@AuthenticationPrincipal UserDetails principal){
    query(req,Set.of());store.close(id(collection),id(event),actor(actor,principal));return empty();
  }
  private static UUID id(String value){
    if(value==null||!value.matches("[a-fA-F0-9]{8}(?:-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}"))throw new RouletteStore.Invalid();
    return UUID.fromString(value);
  }
  private static UUID actor(UUID id,UserDetails p){
    if(id==null||p==null||!p.isEnabled()||!p.isAccountNonLocked()||!p.isAccountNonExpired()||!p.isCredentialsNonExpired())
      throw new RouletteStore.Missing();
    return id;
  }
  private static void fields(Map<String,Object> body,String...keys){
    if(body==null||!body.keySet().equals(Set.of(keys)))throw new RouletteStore.Invalid();
  }
  private static List<UUID> ids(Object value,int limit){
    if(!(value instanceof List<?> rows)||rows.size()>limit)throw new RouletteStore.Invalid();
    var result=new ArrayList<UUID>();
    for(var row:rows){if(!(row instanceof String raw))throw new RouletteStore.Invalid();result.add(id(raw));}
    if(new HashSet<>(result).size()!=result.size())throw new RouletteStore.Invalid();
    return result;
  }
  private static void query(HttpServletRequest req,Set<String> keys){
    for(var entry:req.getParameterMap().entrySet())if(!keys.contains(entry.getKey())||entry.getValue().length!=1)
      throw new RouletteStore.Invalid();
  }
  private static <T> ResponseEntity<T> ok(T value){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value);}
  private static ResponseEntity<Void> empty(){return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();}
  private static ResponseEntity<Map<String,String>> error(int status,String code){
    return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("code","roulette."+code));
  }
  @ExceptionHandler(RouletteStore.Invalid.class) ResponseEntity<Map<String,String>> invalid(){return error(400,"invalid_request");}
  @ExceptionHandler(RouletteStore.Missing.class) ResponseEntity<Map<String,String>> missing(){return error(404,"not_found");}
  @ExceptionHandler({RouletteStore.Conflict.class,ConcurrencyFailureException.class}) ResponseEntity<Map<String,String>> conflict(){return error(409,"reconfirm");}
  @ExceptionHandler({DataAccessException.class,TransactionException.class}) ResponseEntity<Map<String,String>> unavailable(){return error(500,"operation_failed");}
}
