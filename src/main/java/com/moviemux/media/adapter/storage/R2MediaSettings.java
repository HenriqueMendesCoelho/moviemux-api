package com.moviemux.media.adapter.storage;

import java.net.URI;
import java.time.Duration;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;

/** Shared private media storage settings. Clients are created only by enabled feature adapters. */
@Component
public final class R2MediaSettings {
 private static final Pattern ENDPOINT=Pattern.compile("https://[a-f0-9]{32}(?:\\.(?:eu|us|fedramp))?\\.r2\\.cloudflarestorage\\.com/?");
 private static final Pattern BUCKET=Pattern.compile("[a-z0-9][a-z0-9-]{1,61}[a-z0-9]");
 private final String endpoint,bucket,access,secret;
 public R2MediaSettings(@Value("${r2.endpoint:}") String endpoint,@Value("${r2.bucket:}") String bucket,
     @Value("${r2.access-key:}") String access,@Value("${r2.secret-key:}") String secret){
   this.endpoint=endpoint;this.bucket=bucket;this.access=access;this.secret=secret;
 }
 public boolean configured(){
   return ENDPOINT.matcher(endpoint).matches()&&BUCKET.matcher(bucket).matches()&&!access.isBlank()&&!secret.isBlank();
 }
 public String bucket(){return bucket;}
 /** The caller owns and closes the returned client. No client is created for invalid settings. */
 public S3Client openClient(){
   if(!configured())throw new IllegalStateException("Incomplete or invalid shared R2 configuration");
   return client(URI.create(endpoint),access,secret);
 }
 // Visible for the synthetic loopback storage adapter test; enabled feature configuration calls with validated R2 HTTPS origin.
 public static S3Client client(URI endpoint,String access,String secret){
   return S3Client.builder().endpointOverride(endpoint).region(Region.of("auto"))
     .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(access,secret)))
     .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).chunkedEncodingEnabled(false).build())
     .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
     .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
     .httpClientBuilder(UrlConnectionHttpClient.builder().connectionTimeout(Duration.ofSeconds(3)).socketTimeout(Duration.ofSeconds(5)))
     .overrideConfiguration(c->c.apiCallTimeout(Duration.ofSeconds(10)).apiCallAttemptTimeout(Duration.ofSeconds(6)))
     .build();
 }
}
