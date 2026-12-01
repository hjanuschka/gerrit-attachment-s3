# S3 attachment storage for Gerrit (experimental)

Example `AttachmentStorage` plugin for [Gerrit image attachments](https://issues.gerritcodereview.com/issues/590940687). Gerrit checks the change ACL, validates image uploads, and serves the images; this plugin stores their bytes in an S3 bucket under `<project>/<change-number>/<git-blob-sha1>`. Credentials come from the AWS SDK default provider chain, not `gerrit.config`. A custom endpoint supports S3-compatible local testing.

**Not production-ready.** The 20-image-per-change check lists objects under a JVM-local lock, so concurrent Gerrit nodes can exceed the quota. Uploads abandoned before a comment is published remain stored; there is no cleanup or migration tool. Do not enable this on a multi-node or public site until these are resolved.

## Build and install

Requires Java 21+, Maven, and a locally built Gerrit WAR containing the pending `AttachmentStorage` change in [CL 660383](https://gerrit-review.googlesource.com/c/gerrit/+/660383) (PS2 or newer). The script extracts the three Gerrit API JARs from that WAR into ignored `.build-libs/`; it does not commit Gerrit binaries.

```sh
./build.sh /path/to/gerrit-checkout
cp target/attachment-s3-0.1.0-SNAPSHOT.jar /path/to/site/plugins/attachment-s3.jar
```

Configure the site in `etc/gerrit.config` and restart Gerrit:

```ini
[attachments]
  enabled = true
[plugin "attachment-s3"]
  bucket = my-private-attachments
  region = us-east-1
  # Optional for local S3-compatible emulators only:
  # endpoint = http://127.0.0.1:19090
```

Supply AWS credentials through an instance profile, workload identity, or the [AWS SDK default credential chain](https://docs.aws.amazon.com/sdk-for-java/latest/developer-guide/credentials-chain.html). For LocalS3, create the bucket first and launch Gerrit with `AWS_ACCESS_KEY_ID=test AWS_SECRET_ACCESS_KEY=test AWS_REGION=us-east-1`. Keep the bucket private: Gerrit, not S3, controls download access.

Only one `AttachmentStorage` plugin should be enabled at a time. Switching from Git or another backend without migrating existing bytes breaks previously posted image URLs. This example was exercised with Gerrit REST upload/download and the `luofuxiang/local-s3` emulator; it has not been tested against AWS S3.

Apache-2.0 licensed. No release binaries are published.
