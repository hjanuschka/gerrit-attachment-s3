// Copyright (C) 2026 Helmut Januschka
// SPDX-License-Identifier: Apache-2.0

package com.github.hjanuschka.gerrit.attachments.s3;

import com.google.gerrit.entities.Change;
import com.google.gerrit.entities.Project;
import com.google.gerrit.extensions.restapi.ResourceNotFoundException;
import com.google.gerrit.server.change.AttachmentStorage;
import com.google.gerrit.server.config.PluginConfigFactory;
import com.google.inject.Inject;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Optional;
import java.util.stream.Collectors;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

public class S3Storage implements AttachmentStorage {
  private final S3Client s3;
  private final String bucket;
  private final String publicBaseUrl;

  @Inject
  public S3Storage(PluginConfigFactory configFactory) {
    var config = configFactory.getFromGerritConfig("attachment-s3");
    bucket = config.getString("bucket");
    if (bucket == null || bucket.isBlank()) {
      throw new IllegalArgumentException("plugin.attachment-s3.bucket is required");
    }
    publicBaseUrl = publicBaseUrl(config.getString("publicBaseUrl"));
    var builder = S3Client.builder().credentialsProvider(DefaultCredentialsProvider.create());
    String region = config.getString("region");
    if (region != null) builder.region(Region.of(region));
    String endpoint = config.getString("endpoint");
    if (endpoint != null) {
      builder.endpointOverride(URI.create(endpoint));
      builder.serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build());
    }
    s3 = builder.build();
  }

  S3Storage(S3Client s3, String bucket) {
    this(s3, bucket, null);
  }

  S3Storage(S3Client s3, String bucket, String publicBaseUrl) {
    this.s3 = s3;
    this.bucket = bucket;
    this.publicBaseUrl = publicBaseUrl(publicBaseUrl);
  }

  private static String publicBaseUrl(String value) {
    if (value == null) return null;
    URI uri = URI.create(value);
    if (!"https".equals(uri.getScheme())
        || uri.getHost() == null
        || uri.getUserInfo() != null
        || uri.getQuery() != null
        || uri.getFragment() != null) {
      throw new IllegalArgumentException("plugin.attachment-s3.publicBaseUrl must be an HTTPS URL");
    }
    return value.replaceAll("/+$", "");
  }

  private static String encodePath(String key) {
    return Arrays.stream(key.split("/", -1))
        .map(part -> URLEncoder.encode(part, StandardCharsets.UTF_8).replace("+", "%20"))
        .collect(Collectors.joining("/"));
  }

  private static String prefix(Project.NameKey project, Change.Id changeId) {
    return project.get() + "/" + changeId.get() + "/";
  }

  @Override
  public void write(
      Project.NameKey project, Change.Id changeId, String id, byte[] bytes, String contentType)
      throws IOException {
    try {
      s3.putObject(
          PutObjectRequest.builder()
              .bucket(bucket)
              .key(prefix(project, changeId) + id)
              .contentType(contentType)
              .build(),
          RequestBody.fromBytes(bytes));
    } catch (SdkException e) {
      throw new IOException("S3 attachment upload failed", e);
    }
  }

  @Override
  public byte[] read(Project.NameKey project, Change.Id changeId, String id, int maxSize)
      throws IOException, ResourceNotFoundException {
    try {
      String key = prefix(project, changeId) + id;
      if (s3.headObject(HeadObjectRequest.builder().bucket(bucket).key(key).build()).contentLength()
          > maxSize) throw new ResourceNotFoundException("Attachment not found");
      byte[] bytes =
          s3.getObjectAsBytes(
                  GetObjectRequest.builder()
                      .bucket(bucket)
                      .key(key)
                      .range("bytes=0-" + maxSize)
                      .build())
              .asByteArray();
      if (bytes.length > maxSize) throw new ResourceNotFoundException("Attachment not found");
      return bytes;
    } catch (S3Exception e) {
      if (e.statusCode() == 404) throw new ResourceNotFoundException("Attachment not found");
      throw new IOException("S3 attachment read failed", e);
    } catch (SdkException e) {
      throw new IOException("S3 attachment read failed", e);
    }
  }

  @Override
  public Optional<String> directReadUrl(Project.NameKey project, Change.Id changeId, String id) {
    return publicBaseUrl == null
        ? Optional.empty()
        : Optional.of(publicBaseUrl + "/" + encodePath(prefix(project, changeId) + id));
  }

  @Override
  public void delete(Project.NameKey project, Change.Id changeId, String id) throws IOException {
    try {
      s3.deleteObject(
          DeleteObjectRequest.builder().bucket(bucket).key(prefix(project, changeId) + id).build());
    } catch (SdkException e) {
      throw new IOException("S3 attachment deletion failed", e);
    }
  }
}
