package io.github.jaouadioussama.pixora.gateway.media;

import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Where the photos are, and the gateway's own read-only key (ADR-0030, section 9). */
@ConfigurationProperties("pixora.media.s3")
record MediaStorageProperties(
    URI endpoint, String region, String accessKey, String secretKey, String bucket) {}
