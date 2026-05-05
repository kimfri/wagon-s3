# wagon-s2

A Maven Wagon provider that enables `mvn deploy` directly to an Amazon S3 bucket (or any S3-compatible storage such as MinIO or LocalStack). Uses the **AWS SDK for Java v2** and supports automatic multipart uploads, server-side encryption, custom storage classes, and the full AWS credential provider chain.

---

## Table of Contents

- [Requirements](#requirements)
- [Installation](#installation)
- [Quick Start](#quick-start)
- [URL Format](#url-format)
- [Authentication](#authentication)
- [Configuration Reference](#configuration-reference)
- [Multipart Uploads](#multipart-uploads)
- [Encryption](#encryption)
- [S3-Compatible Services](#s3-compatible-services)
- [Building from Source](#building-from-source)
- [Project Structure](#project-structure)
- [License](#license)

---

## Requirements

| Requirement         | Version  |
|---------------------|----------|
| Java                | 25+      |
| Maven               | 3.6+     |
| AWS SDK for Java    | v2       |
| wagon-provider-api  | 3.5.3    |

---

## Installation

Build an uber-jar with all dependencies included (the shade plugin is already configured):

```bash
mvn package
```

Copy the resulting JAR into Maven's lib/ext directory so it is available to all builds on the machine:

```bash
cp target/wagon-s3-1.0.0.jar $MAVEN_HOME/lib/ext/
```

Alternatively, declare it as a build extension in your project's `pom.xml` so it is downloaded automatically:

```xml
<build>
  <extensions>
    <extension>
      <groupId>dev.kimfri.wagon.s3</groupId>
      <artifactId>wagon-s3</artifactId>
      <version>1.0.0</version>
    </extension>
  </extensions>
</build>
```

---

## Quick Start

### 1. Add a distribution repository to your project `pom.xml`

```xml
<distributionManagement>
  <repository>
    <id>my-s3-releases</id>
    <url>s3://my-artifact-bucket/releases</url>
  </repository>
  <snapshotRepository>
    <id>my-s3-snapshots</id>
    <url>s3://my-artifact-bucket/snapshots</url>
  </snapshotRepository>
</distributionManagement>
```

### 2. Add credentials to `~/.m2/settings.xml`

```xml
<servers>
  <server>
    <id>my-s3-releases</id>
    <username>AKIAIOSFODNN7EXAMPLE</username>   <!-- AWS Access Key ID -->
    <password>wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY</password>  <!-- AWS Secret Access Key -->
  </server>
</servers>
```

> **Tip:** If the machine already has AWS credentials configured (e.g. via `~/.aws/credentials`, environment variables, or an IAM instance profile), you can omit the `<server>` block entirely.

### 3. Deploy

```bash
mvn deploy
```

---

## URL Format

```
s3://<bucket-name>[/key-prefix]
```

| Example URL                              | Bucket             | Key prefix        |
|------------------------------------------|--------------------|-------------------|
| `s3://my-bucket`                         | `my-bucket`        | _(none)_          |
| `s3://my-bucket/releases`                | `my-bucket`        | `releases`        |
| `s3://my-bucket/company/releases`        | `my-bucket`        | `company/releases`|

A deployed artifact `com/example/foo/1.0/foo-1.0.jar` with the URL `s3://my-bucket/releases` ends up at the S3 key `releases/com/example/foo/1.0/foo-1.0.jar`.

> The scheme `s3://` is also accepted as an alias for `s3://`.

---

## Authentication

Credentials are resolved in the following order:

1. **Explicit credentials** – `<username>` (Access Key ID) and `<password>` (Secret Access Key) in the matching `<server>` block in `settings.xml`.
2. **AWS default credential provider chain** – resolved automatically in this order:
    - `AWS_ACCESS_KEY_ID` / `AWS_SECRET_ACCESS_KEY` environment variables
    - Java system properties `aws.accessKeyId` / `aws.secretAccessKey`
    - `~/.aws/credentials` and `~/.aws/config` files
    - EC2 instance profile / ECS task role / EKS pod identity

Using IAM roles (instance profiles, ECS task roles) is the recommended approach in CI/CD and cloud environments – no credentials need to be stored anywhere.

---

## Configuration Reference

All settings are optional and are placed inside a `<configuration>` block in the `<server>` entry in `settings.xml`.

```xml
<server>
  <id>my-s3-releases</id>
  <username>AKIAIOSFODNN7EXAMPLE</username>
  <password>wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY</password>
  <configuration>
    <region>eu-west-1</region>
    <storageClass>STANDARD</storageClass>
    <serverSideEncryption>AES256</serverSideEncryption>
    <kmsKeyId>arn:aws:kms:eu-west-1:123456789012:key/my-key-id</kmsKeyId>
    <endpoint>https://s3.eu-west-1.amazonaws.com</endpoint>
    <pathStyleAccess>false</pathStyleAccess>
    <multipartThresholdMb>100</multipartThresholdMb>
    <multipartPartSizeMb>10</multipartPartSizeMb>
  </configuration>
</server>
```

| Property               | Type      | Default    | Description |
|------------------------|-----------|------------|-------------|
| `region`               | `String`  | _(SDK auto-detect)_ | AWS region, e.g. `eu-west-1`. If omitted the SDK resolves the region from the environment. |
| `storageClass`         | `String`  | `STANDARD` | S3 storage class. Valid values: `STANDARD`, `INTELLIGENT_TIERING`, `STANDARD_IA`, `ONEZONE_IA`, `GLACIER`, `DEEP_ARCHIVE`. |
| `serverSideEncryption` | `String`  | _(none)_   | SSE algorithm: `AES256` (SSE-S3) or `aws:kms` (SSE-KMS). |
| `kmsKeyId`             | `String`  | _(none)_   | KMS key ID or ARN. Only used when `serverSideEncryption` is `aws:kms`. |
| `endpoint`             | `String`  | _(AWS default)_ | Custom endpoint URL, e.g. `http://localhost:9000` for MinIO. |
| `pathStyleAccess`      | `boolean` | `false`    | Use path-style access (`bucket.host/key` → `host/bucket/key`). Required for some S3-compatible services. |
| `multipartThresholdMb` | `long`    | `100`      | Files at or above this size (in MB) are uploaded using multipart. |
| `multipartPartSizeMb`  | `long`    | `10`       | Size of each part in a multipart upload (in MB). |

---

## Multipart Uploads

Files smaller than `multipartThresholdMb` (default **100 MB**) are uploaded in a single `PutObject` request. Larger files are handled automatically by the `S3TransferManager` which splits them into parallel parts of `multipartPartSizeMb` (default **10 MB**) each.

To tune the thresholds:

```xml
<configuration>
  <multipartThresholdMb>50</multipartThresholdMb>
  <multipartPartSizeMb>5</multipartPartSizeMb>
</configuration>
```

---

## Encryption

### SSE-S3 (AES-256 managed by AWS)

```xml
<configuration>
  <serverSideEncryption>AES256</serverSideEncryption>
</configuration>
```

### SSE-KMS (AWS Key Management Service)

```xml
<configuration>
  <serverSideEncryption>aws:kms</serverSideEncryption>
  <!-- Optional: use a specific KMS key. Omit to use the default aws/s3 key. -->
  <kmsKeyId>arn:aws:kms:eu-west-1:123456789012:key/mrk-abc123</kmsKeyId>
</configuration>
```

---

## S3-Compatible Services

wagon-s3 works with any S3-compatible storage service. Set `endpoint` and, if required, `pathStyleAccess`.

### MinIO (local development)

```xml
<configuration>
  <endpoint>http://localhost:9000</endpoint>
  <pathStyleAccess>true</pathStyleAccess>
  <region>us-east-1</region>
</configuration>
```

```xml
<server>
  <id>minio-repo</id>
  <username>minioadmin</username>
  <password>minioadmin</password>
</server>
```

### LocalStack

```xml
<configuration>
  <endpoint>http://localhost:4566</endpoint>
  <pathStyleAccess>true</pathStyleAccess>
  <region>us-east-1</region>
</configuration>
```

---

## Building from Source

```bash
# Clone the repository
git clone https://github.com/kimfri/wagon-s3
cd wagon-s3

# Compile and run tests
mvn verify

# Build the shaded uber-jar
mvn package

# Install into the local Maven repository
mvn install
```

### Running the tests

```bash
mvn test
```

Unit tests use JUnit 5 and Mockito. Integration tests against a real S3 bucket or LocalStack can be added under `src/test/java` with the naming convention `*IT.java` and activated via the `maven-failsafe-plugin`.

---

## Project Structure

```
wagon-s3/
├── pom.xml
└── src/
    ├── main/
    │   ├── java/dev/kimfri/wagon/s3/
    │   │   ├── S3Wagon.java               # Main Wagon implementation (AbstractWagon subclass)
    │   │   ├── S3WagonConfiguration.java  # Immutable configuration record
    │   │   ├── S3ClientFactory.java       # AWS client / TransferManager factory
    │   │   ├── S3TransferHelper.java      # Upload / download / list / exists operations
    │   │   ├── S3KeyResolver.java         # URL → bucket name + S3 key resolver
    │   │   └── S3WagonException.java      # Unchecked exception wrapper
    │   └── resources/
    │       └── META-INF/plexus/
    │           └── components.xml         # Plexus component descriptor (role hint: s3)
    └── test/
        └── java/dev/kimfri/wagon/s3/
            └── S3KeyResolverTest.java     # Unit tests for URL parsing and key resolution
```

### Key classes

**`S3Wagon`** – The entry point. Extends `AbstractWagon` and is registered with Plexus under the role hint `s3`. Handles the wagon lifecycle (`openConnectionInternal`, `closeConnection`) and delegates all data operations to `S3TransferHelper`.

**`S3WagonConfiguration`** – A Java record that holds all tunable settings. Constructed from the Plexus-injected setter values in `S3Wagon`.

**`S3ClientFactory`** – Builds the synchronous `S3Client`, the asynchronous `S3AsyncClient`, and the `S3TransferManager`. Credential and endpoint configuration is applied here.

**`S3TransferHelper`** – Executes the actual S3 operations: single-part `PutObject`, multipart upload via `S3TransferManager`, `GetObject`, `HeadObject`, and paginated `ListObjectsV2`.

**`S3KeyResolver`** – Parses the wagon URL (`s3://bucket/prefix`) and maps Maven resource paths to S3 object keys.

---
