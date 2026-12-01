package com.moviemux.recommendations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import com.moviemux.adapter.core.effects.AfterCommitEffects;
import com.moviemux.recommendations.adapter.realtime.RecommendationRealtimeInvalidations;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class RecommendationRealtimeInvalidationsTest {
 private final LinkedBlockingQueue<Receipt> receipts=new LinkedBlockingQueue<>();
 private HttpServer server;
 private RecommendationRealtimeInvalidations producer;
 private String base;
 private volatile int response=202;

 @BeforeEach void setup()throws Exception{
   server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
   server.createContext("/",exchange->{
     receipts.add(new Receipt(exchange.getRequestMethod(),exchange.getRequestURI().getPath(),
       exchange.getRequestHeaders().getFirst("Authorization"),new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8)));
     exchange.sendResponseHeaders(response,-1);exchange.close();
   });
   server.start();base="http://127.0.0.1:"+server.getAddress().getPort()+"/";
 }
 @AfterEach void cleanup(){
   if(TransactionSynchronizationManager.isSynchronizationActive())TransactionSynchronizationManager.clearSynchronization();
   TransactionSynchronizationManager.setActualTransactionActive(false);
   if(producer!=null)producer.stop();if(server!=null)server.stop(0);
 }
 private void start(boolean enabled){producer=new RecommendationRealtimeInvalidations(new AfterCommitEffects(),enabled,base,"Kb.synthetic-recommendation-test");}
 private void begin(){TransactionSynchronizationManager.setActualTransactionActive(true);TransactionSynchronizationManager.initSynchronization();}
 private void complete(boolean committed){
   var callbacks=TransactionSynchronizationManager.getSynchronizations();
   if(committed)callbacks.forEach(TransactionSynchronization::afterCommit);
   callbacks.forEach(callback->callback.afterCompletion(committed?TransactionSynchronization.STATUS_COMMITTED:TransactionSynchronization.STATUS_ROLLED_BACK));
   TransactionSynchronizationManager.clearSynchronization();TransactionSynchronizationManager.setActualTransactionActive(false);
 }
 private void expect(UUID id)throws Exception{
   assertThat(receipts.poll(5,TimeUnit.SECONDS)).isEqualTo(new Receipt("POST","/api/v1/recommendations/accounts/"+id+"/invalidate","Bearer Kb.synthetic-recommendation-test","{}"));
 }
 @Test void actualCommitCoalescesAffectedAccountsAndContainsOnlyEmptyJson()throws Exception{
   start(true);UUID a=UUID.randomUUID(),b=UUID.randomUUID();begin();
   producer.changed(a,b);producer.changed(a);assertThat(receipts.poll(150,TimeUnit.MILLISECONDS)).isNull();
   complete(true);expect(a);expect(b);assertThat(receipts.poll(150,TimeUnit.MILLISECONDS)).isNull();
 }
 @Test void noTransactionRollbackAndDefaultOffPublishNothing()throws Exception{
   start(true);UUID a=UUID.randomUUID();producer.changed(a);begin();producer.changed(a);complete(false);
   assertThat(receipts.poll(200,TimeUnit.MILLISECONDS)).isNull();
   producer.stop();start(false);begin();producer.changed(a);complete(true);
   assertThat(receipts.poll(200,TimeUnit.MILLISECONDS)).isNull();
 }
 @Test void unavailablePublisherNeverChangesCommitOutcomeOrRetries()throws Exception{
   start(true);response=503;UUID a=UUID.randomUUID();begin();producer.changed(a);
   assertThatCode(()->complete(true)).doesNotThrowAnyException();expect(a);
   assertThat(receipts.poll(350,TimeUnit.MILLISECONDS)).isNull();
 }
 private record Receipt(String method,String path,String authorization,String body){}
}
