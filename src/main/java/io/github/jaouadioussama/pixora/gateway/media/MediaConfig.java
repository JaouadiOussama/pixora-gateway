package io.github.jaouadioussama.pixora.gateway.media;

import io.github.jaouadioussama.pixora.gateway.config.ProblemJsonResponses;
import java.time.Duration;
import java.util.Map;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.HandlerMapping;
import org.springframework.web.reactive.handler.SimpleUrlHandlerMapping;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3AsyncClient;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(MediaStorageProperties.class)
class MediaConfig {

  /**
   * Endpoint, region and key are all given, so the SDK never looks for another identity in the
   * environment, a profile file or the cloud's metadata service.
   */
  @Bean
  S3AsyncClient mediaStorageClient(MediaStorageProperties storage) {
    return S3AsyncClient.builder()
        .endpointOverride(storage.endpoint())
        .region(Region.of(storage.region()))
        .credentialsProvider(
            StaticCredentialsProvider.create(
                AwsBasicCredentials.create(storage.accessKey(), storage.secretKey())))
        .forcePathStyle(true)
        // A storage that hangs gives 503 within seconds. Both limits end when the answer starts,
        // so a long download is not cut.
        .overrideConfiguration(config ->
            config
                .apiCallAttemptTimeout(Duration.ofSeconds(2))
                .apiCallTimeout(Duration.ofSeconds(5)))
        .build();
  }

  /**
   * Every method on {@code /media/**}, ahead of the gateway's routes, so that nothing under it is
   * ever proxied to the web app.
   */
  @Bean
  HandlerMapping mediaHandlerMapping(
      S3AsyncClient mediaStorageClient, MediaStorageProperties storage, JsonMapper jsonMapper) {
    MediaHandler handler =
        new MediaHandler(
            mediaStorageClient, storage.bucket(), new ProblemJsonResponses(jsonMapper));
    return new SimpleUrlHandlerMapping(Map.of("/media/**", handler), -1);
  }
}
