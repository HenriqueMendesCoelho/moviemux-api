package com.moviemux.avatar.adapter.storage;

import com.moviemux.avatar.domain.AvatarFailure;
import static com.moviemux.avatar.domain.AvatarFailure.Reason.DISABLED;
import com.moviemux.avatar.domain.AvatarStorage;
import java.net.URI;
import java.time.Duration;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;

@Configuration
public class AvatarStorageConfig {
 private static final Pattern ENDPOINT=Pattern.compile("https://[a-f0-9]{32}(?:\\.(?:eu|us|fedramp))?\\.r2\\.cloudflarestorage\\.com/?");
 private static final Pattern BUCKET=Pattern.compile("[a-z0-9][a-z0-9-]{1,61}[a-z0-9]");
 @Bean(destroyMethod="close")
 public AvatarStorage avatarStorage(@Value("${profile.avatar.enabled:false}") boolean requested,
   @Value("${profile.avatar.r2.endpoint:}") String endpoint,@Value("${profile.avatar.r2.bucket:}") String bucket,
   @Value("${profile.avatar.r2.access-key:}") String access,@Value("${profile.avatar.r2.secret-key:}") String secret){
   if(!requested)return disabled();
   if(!ENDPOINT.matcher(endpoint).matches()||!BUCKET.matcher(bucket).matches()||access.isBlank()||secret.isBlank()){
     LoggerFactory.getLogger(AvatarStorageConfig.class).warn("Profile avatars disabled: incomplete or invalid R2 configuration");
     return disabled();
   }
   return new R2AvatarStorage(client(URI.create(endpoint),access,secret),bucket);
 }
 // Visible for the synthetic loopback storage adapter test; production only calls with validated R2 HTTPS origin.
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
 private static AvatarStorage disabled(){
   return new AvatarStorage(){
     public boolean enabled(){return false;}
     public void put(UUID v,byte[] b){throw new AvatarFailure(DISABLED);}
     public byte[] get(UUID v){throw new AvatarFailure(DISABLED);}
     public void delete(UUID v){throw new AvatarFailure(DISABLED);}
   };
 }
}
