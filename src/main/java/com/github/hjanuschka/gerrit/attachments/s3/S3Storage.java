// Copyright (C) 2026 Helmut Januschka
// SPDX-License-Identifier: Apache-2.0

package com.github.hjanuschka.gerrit.attachments.s3;

import com.google.gerrit.entities.Change;
import com.google.gerrit.entities.Project;
import com.google.gerrit.extensions.restapi.BadRequestException;
import com.google.gerrit.extensions.restapi.ResourceNotFoundException;
import com.google.gerrit.server.change.AttachmentStorage;
import com.google.gerrit.server.config.PluginConfigFactory;
import com.google.inject.Inject;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.core.exception.SdkException;

public class S3Storage implements AttachmentStorage {
  private final S3Client s3;
  private final String bucket;

  @Inject
  public S3Storage(PluginConfigFactory configFactory) {
    var config = configFactory.getFromGerritConfig("attachment-s3");
    bucket = config.getString("bucket");
    if (bucket == null || bucket.isBlank()) {
      throw new IllegalArgumentException("plugin.attachment-s3.bucket is required");
    }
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

  private static String prefix(Project.NameKey project, Change.Id changeId) {
    return project.get() + "/" + changeId.get() + "/";
  }

  @Override
  public synchronized String upload(Project.NameKey project, Change.Id changeId, byte[] bytes,
      int maxImages) throws IOException, BadRequestException {
    String id;
    try {
      var digest = MessageDigest.getInstance("SHA-1");
      digest.update(("blob " + bytes.length + "\0").getBytes(StandardCharsets.UTF_8));
      id = HexFormat.of().formatHex(digest.digest(bytes));
    } catch (NoSuchAlgorithmException e) {
      throw new IOException(e);
    }
    String prefix = prefix(project, changeId);
    String key = prefix + id;
    try {
      var objects = s3.listObjectsV2(ListObjectsV2Request.builder().bucket(bucket)
          .prefix(prefix).maxKeys(maxImages + 1).build()).contents();
      if (objects.stream().anyMatch(object -> object.key().equals(key))) return id;
      if (objects.size() >= maxImages) {
        throw new BadRequestException("Too many attachments on this change");
      }
      s3.putObject(PutObjectRequest.builder().bucket(bucket).key(key).build(),
          RequestBody.fromBytes(bytes));
      return id;
    } catch (SdkException e) {
      throw new IOException("S3 image upload failed", e);
    }
  }

  @Override
  public byte[] read(Project.NameKey project, Change.Id changeId, String id, int maxSize)
      throws IOException, ResourceNotFoundException {
    try {
      byte[] bytes = s3.getObjectAsBytes(GetObjectRequest.builder().bucket(bucket)
          .key(prefix(project, changeId) + id).range("bytes=0-" + maxSize).build()).asByteArray();
      if (bytes.length > maxSize) throw new ResourceNotFoundException("Attachment not found");
      return bytes;
    } catch (S3Exception e) {
      if (e.statusCode() == 404) throw new ResourceNotFoundException("Attachment not found");
      throw new IOException("S3 image read failed", e);
    } catch (SdkException e) {
      throw new IOException("S3 image read failed", e);
    }
  }
}
