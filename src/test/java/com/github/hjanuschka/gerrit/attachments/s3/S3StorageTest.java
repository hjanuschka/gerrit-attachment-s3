// Copyright (C) 2026 Helmut Januschka
// SPDX-License-Identifier: Apache-2.0

package com.github.hjanuschka.gerrit.attachments.s3;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assume.assumeTrue;

import com.google.gerrit.entities.Change;
import com.google.gerrit.entities.Project;
import com.google.gerrit.extensions.restapi.ResourceNotFoundException;
import java.net.URI;
import java.util.UUID;
import org.junit.Test;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;

public class S3StorageTest {
  @Test
  public void directReadUrlIsOptionalAndEncodesObjectPath() {
    var project = Project.nameKey("team/my repo");
    var change = Change.id(123);
    String id = "a".repeat(40);
    assertEquals(
        java.util.Optional.empty(),
        new S3Storage(null, "images").directReadUrl(project, change, id));
    assertEquals(
        "https://images.s3.us-east-1.amazonaws.com/team/my%20repo/123/" + id,
        new S3Storage(null, "images", "https://images.s3.us-east-1.amazonaws.com/")
            .directReadUrl(project, change, id)
            .orElseThrow());
    assertThrows(
        IllegalArgumentException.class,
        () -> new S3Storage(null, "images", "http://images.example.com"));
  }

  @Test
  public void writeReadDeleteWithConfiguredBucket() throws Exception {
    String endpoint = System.getenv("ATTACHMENT_S3_TEST_ENDPOINT");
    String bucket = System.getenv("ATTACHMENT_S3_TEST_BUCKET");
    assumeTrue(endpoint != null && bucket != null);
    try (S3Client client =
        S3Client.builder()
            .endpointOverride(URI.create(endpoint))
            .region(Region.US_EAST_1)
            .credentialsProvider(
                StaticCredentialsProvider.create(AwsBasicCredentials.create("test", "test")))
            .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())
            .build()) {
      var storage = new S3Storage(client, bucket);
      var project = Project.nameKey("plugin-test");
      var change = Change.id(999001);
      String id = UUID.randomUUID().toString().replace("-", "") + "12345678";
      byte[] data = "%PDF-1.7\n".getBytes(UTF_8);
      storage.write(project, change, id, data, "application/pdf");
      assertEquals(
          "application/pdf",
          client
              .headObject(
                  HeadObjectRequest.builder()
                      .bucket(bucket)
                      .key("plugin-test/999001/" + id)
                      .build())
              .contentType());
      assertArrayEquals(data, storage.read(project, change, id, data.length));
      assertThrows(
          ResourceNotFoundException.class,
          () -> storage.read(project, change, id, data.length - 1));
      storage.delete(project, change, id);
      storage.delete(project, change, id);
      assertThrows(ResourceNotFoundException.class, () -> storage.read(project, change, id, data.length));
    }
  }
}
