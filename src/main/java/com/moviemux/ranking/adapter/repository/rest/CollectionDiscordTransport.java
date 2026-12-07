package com.moviemux.ranking.adapter.repository.rest;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Fixed Discord webhook origin; no redirect, explicit mention allowlists, no credential-bearing error. */
@Component
public class CollectionDiscordTransport {
  private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
      .followRedirects(HttpClient.Redirect.NEVER).build();
  private final ObjectMapper json = new ObjectMapper();

  public enum Outcome { SUCCESS, RETRY, TERMINAL }
  public record Delivery(Outcome outcome,String messageId) {}

  public Delivery deliver(URI webhook,String messageId,Map<String,Object> body) {
    boolean create=messageId==null;
    if (!create && !messageId.matches("[0-9]{17,20}")) return new Delivery(Outcome.TERMINAL,null);
    try {
      // Repository decrypt validates the canonical origin; recheck immediately before dispatch.
      if (!"https".equals(webhook.getScheme()) || !"discord.com".equals(webhook.getRawAuthority())
          || !webhook.getRawPath().matches("/api/webhooks/[0-9]{17,20}/[A-Za-z0-9_-]{20,200}")
          || webhook.getRawQuery()!=null || webhook.getRawFragment()!=null)
        return new Delivery(Outcome.TERMINAL,null);
      URI target=URI.create(webhook.toASCIIString()+(create?"?wait=true":"/messages/"+messageId));
      var request=HttpRequest.newBuilder(target).timeout(Duration.ofSeconds(5))
          .header("Content-Type","application/json")
          .method(create?"POST":"PATCH",HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body))).build();
      var result=http.send(request,HttpResponse.BodyHandlers.ofInputStream());
      try (InputStream stream=result.body()) {
        int status=result.statusCode();
        if (status==429) return new Delivery(Outcome.RETRY,null);
        if (status>=500) return new Delivery(create?Outcome.TERMINAL:Outcome.RETRY,null);
        if (status<200 || status>=300) return new Delivery(Outcome.TERMINAL,null);
        if (!create) return new Delivery(Outcome.SUCCESS,messageId);
        byte[] bytes=stream.readNBytes(65537);
        if (bytes.length>65536) return new Delivery(Outcome.TERMINAL,null);
        String id=json.readTree(bytes).path("id").asText();
        return id.matches("[0-9]{17,20}")?new Delivery(Outcome.SUCCESS,id):new Delivery(Outcome.TERMINAL,null);
      }
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      return new Delivery(create?Outcome.TERMINAL:Outcome.RETRY,null);
    } catch (Exception failure) {
      // A timed-out creation might already exist. Do not blindly duplicate it.
      return new Delivery(create?Outcome.TERMINAL:Outcome.RETRY,null);
    }
  }
}
