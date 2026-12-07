package com.moviemux.rankingcontent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.moviemux.adapter.core.effects.AfterCommitEffects;
import com.moviemux.rankingcontent.adapter.realtime.CollectionRealtimeInvalidations;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class CollectionRealtimeInvalidationsTest {
  private final LinkedBlockingQueue<Receipt> receipts=new LinkedBlockingQueue<>();
  private final NamedParameterJdbcTemplate jdbc=mock(NamedParameterJdbcTemplate.class);
  private HttpServer server;
  private CollectionRealtimeInvalidations producer;
  private String base;

  @BeforeEach void setup() throws Exception{
    server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    server.createContext("/",exchange->{
      receipts.add(new Receipt(exchange.getRequestMethod(),exchange.getRequestURI().getPath(),
          exchange.getRequestHeaders().getFirst("Authorization"),
          new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8)));
      exchange.sendResponseHeaders(202,-1);exchange.close();
    });
    server.start();
    base="http://127.0.0.1:"+server.getAddress().getPort()+"/";
  }
  @AfterEach void cleanup(){
    if(TransactionSynchronizationManager.isSynchronizationActive())TransactionSynchronizationManager.clearSynchronization();
    TransactionSynchronizationManager.setActualTransactionActive(false);
    if(producer!=null)producer.stop();
    if(server!=null)server.stop(0);
  }

  private void start(boolean enabled){producer=new CollectionRealtimeInvalidations(new AfterCommitEffects(),jdbc,enabled,base,"Kb.synthetic-realtime-test");}
  private void begin(){TransactionSynchronizationManager.setActualTransactionActive(true);TransactionSynchronizationManager.initSynchronization();}
  private void complete(boolean committed){
    var callbacks=TransactionSynchronizationManager.getSynchronizations();
    if(committed)callbacks.forEach(TransactionSynchronization::afterCommit);
    callbacks.forEach(callback->callback.afterCompletion(committed?TransactionSynchronization.STATUS_COMMITTED:TransactionSynchronization.STATUS_ROLLED_BACK));
    TransactionSynchronizationManager.clearSynchronization();TransactionSynchronizationManager.setActualTransactionActive(false);
  }
  private void expect(UUID id)throws Exception{
    assertThat(receipts.poll(5,TimeUnit.SECONDS)).isEqualTo(new Receipt("POST","/api/v1/collections/"+id+"/invalidate","Bearer Kb.synthetic-realtime-test","{}"));
  }

  @Test void actualCommitSendsOneMinimalHintPerCollectionAndNoEarlyNetwork()throws Exception{
    start(true);UUID a=UUID.randomUUID(),b=UUID.randomUUID();begin();
    producer.visible(a);producer.visible(a);producer.visible(b);
    assertThat(receipts.poll(100,TimeUnit.MILLISECONDS)).isNull();
    complete(true);expect(a);expect(b);
    assertThat(receipts.poll(150,TimeUnit.MILLISECONDS)).isNull();
  }

  @Test void rollbackAndNonTransactionalUseNeverPublish()throws Exception{
    start(true);UUID a=UUID.randomUUID();producer.visible(a);
    begin();producer.visible(a);complete(false);
    assertThat(receipts.poll(200,TimeUnit.MILLISECONDS)).isNull();
  }

  @Test void disabledByDefaultNeverQueriesOrPublishes()throws Exception{
    start(false);begin();producer.visible(UUID.randomUUID());producer.revealedRating(UUID.randomUUID(),UUID.randomUUID());producer.participation(UUID.randomUUID(),UUID.randomUUID());complete(true);
    verifyNoInteractions(jdbc);
    assertThat(receipts.poll(200,TimeUnit.MILLISECONDS)).isNull();
  }

  @Test void participationPublishesOnlyWhenCurrentLockedDestinationDisclosureIsKnown()throws Exception{
    start(true);UUID a=UUID.randomUUID(),round=UUID.randomUUID();
    when(jdbc.queryForObject(anyString(),anyMap(),eq(Boolean.class))).thenReturn(false,true);
    begin();producer.participation(a,round);complete(true);
    assertThat(receipts.poll(200,TimeUnit.MILLISECONDS)).isNull();
    begin();producer.participation(a,round);complete(true);expect(a);
    assertThat(receipts.poll(100,TimeUnit.MILLISECONDS)).isNull();
  }
  private record Receipt(String method,String path,String authorization,String body){}
}
