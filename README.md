# Amazon S3 attachment storage for Gerrit

`AttachmentStorage` plugin for [Gerrit change attachments](https://issues.gerritcodereview.com/issues/590940687). Gerrit checks change visibility and validates uploads; this plugin stores bytes and their content type in a private S3 bucket under `<project>/<change-number>/<git-blob-sha1>`. The backend accepts non-image files as well. Gerrit accepts only images by default, but sites can allow additional types with `attachments.allowedType`; non-images are downloaded as attachments from Gerrit. Credentials come from the AWS SDK default provider chain, not `gerrit.config`.

Gerrit enforces the 20-attachment-per-change quota in a shared Git ref and deletes unreferenced uploads after 30 days. Use a Gerrit WAR containing the [`AttachmentStorage` API in CL 660383 PS8](https://gerrit-review.googlesource.com/c/gerrit/+/660383/8).

## Build and install

Requires Java 21+, Maven, and a built Gerrit checkout at CL 660383 PS8 or newer. The build script extracts the Gerrit API JARs from that checkout's WAR into ignored `.build-libs/`.

```sh
./build.sh /path/to/gerrit-checkout
cp target/attachment-s3-0.1.0-SNAPSHOT.jar /path/to/site/plugins/attachment-s3.jar
```

## Configure Amazon S3

Create a globally unique, private bucket in the region where Gerrit runs (replace the example bucket name):

```sh
BUCKET=my-company-gerrit-images
aws s3api create-bucket --bucket "$BUCKET" --region us-east-1
aws s3api put-public-access-block --bucket "$BUCKET" \
  --public-access-block-configuration \
  BlockPublicAcls=true,IgnorePublicAcls=true,BlockPublicPolicy=true,RestrictPublicBuckets=true
```

Grant the IAM role used by the Gerrit process access to that bucket. For example, save this as `attachment-s3-policy.json`, substituting your bucket name:

```json
{
  "Version": "2012-10-17",
  "Statement": [
    {
      "Effect": "Allow",
      "Action": ["s3:GetObject", "s3:PutObject", "s3:DeleteObject"],
      "Resource": "arn:aws:s3:::my-company-gerrit-images/*"
    },
    {
      "Effect": "Allow",
      "Action": "s3:ListBucket",
      "Resource": "arn:aws:s3:::my-company-gerrit-images"
    }
  ]
}
```

Attach it to your existing Gerrit role, for example:

```sh
aws iam put-role-policy --role-name gerrit-server \
  --policy-name GerritImageAttachments \
  --policy-document file://attachment-s3-policy.json
```

On an AWS host, attach that role to the Gerrit instance or workload. Elsewhere, configure the [AWS SDK default credential chain](https://docs.aws.amazon.com/sdk-for-java/latest/developer-guide/credentials-chain.html) in Gerrit's service environment (for example, `AWS_PROFILE`); do not put access keys in `gerrit.config`.

Set `etc/gerrit.config` and restart Gerrit:

```ini
[attachments]
  enabled = true
[plugin "attachment-s3"]
  bucket = my-company-gerrit-images
  region = us-east-1
```

## Optional direct serving

By default Gerrit checks the change ACL and streams each image from its private S3 bucket. To keep image bytes off the Gerrit HTTP server, set `publicBaseUrl` to the HTTPS origin (and optional path prefix) that serves the same bucket objects:

```ini
[plugin "attachment-s3"]
  bucket = my-company-gerrit-images
  region = us-east-1
  publicBaseUrl = https://my-company-gerrit-images.s3.us-east-1.amazonaws.com
```

The stable `/changes/.../attachments/...` URL still checks change access before returning a redirect, but **S3 does not check the change ACL**. Anyone who knows an object URL can fetch any attachment in the public bucket, including non-images and files on private changes. Gerrit never redirects non-image downloads, but the public bucket still exposes their bytes. Only enable this for sites where that exposure is acceptable. The bucket must allow anonymous `s3:GetObject` on attachment objects, or use an HTTPS CDN that can serve them without Gerrit. For a dedicated public-read bucket, this is the additional bucket policy (retain the private IAM role permissions above for uploads and cleanup):

```json
{
  "Version": "2012-10-17",
  "Statement": [{
    "Effect": "Allow",
    "Principal": "*",
    "Action": "s3:GetObject",
    "Resource": "arn:aws:s3:::my-company-gerrit-images/*"
  }]
}
```

To skip the Gerrit redirect for **new comments**, enable direct URLs in uploads and allowlist the storage URL in `etc/gerrit.config`:

```ini
[attachments]
  enabled = true
  insertDirectUrls = true
[change]
  allowMarkdownImagesInComments = true
  additionalAllowedImageUrls = https://my-company-gerrit-images.s3.us-east-1.amazonaws.com
```

The editor then stores the public S3 URL in the comment itself; the browser loads it without requesting Gerrit. Existing comments with `/changes/.../attachments/...` URLs still use Gerrit's redirect. Changing the bucket or CDN hostname requires keeping old public URLs working or updating those comments.

Public bucket policies require relaxing S3 Block Public Access for this bucket (and, if enforced, at the account level). Keep direct serving disabled and the bucket private unless explicitly accepting public image access. Enable only one `AttachmentStorage` plugin at a time. If the site already has images in Git or another backend, migrate their bytes before switching or existing image URLs will break. Access requires shared atomic Git ref updates across Gerrit writers. Live AWS S3 deployment has not been verified yet.

Apache-2.0 licensed. No release binaries are published.
