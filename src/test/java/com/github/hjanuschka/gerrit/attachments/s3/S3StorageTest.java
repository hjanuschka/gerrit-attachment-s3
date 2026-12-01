// Copyright (C) 2026 Helmut Januschka
// SPDX-License-Identifier: Apache-2.0

package com.github.hjanuschka.gerrit.attachments.s3;

import static org.junit.Assert.assertArrayEquals;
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

public class S3StorageTest {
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
      byte[] data = {1, 2, 3};
      storage.write(project, change, id, data);
      assertArrayEquals(data, storage.read(project, change, id, 3));
      assertThrows(ResourceNotFoundException.class, () -> storage.read(project, change, id, 2));
      storage.delete(project, change, id);
      storage.delete(project, change, id);
      assertThrows(ResourceNotFoundException.class, () -> storage.read(project, change, id, 3));
    }
  }
}
