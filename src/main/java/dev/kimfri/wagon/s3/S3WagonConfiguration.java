package dev.kimfri.wagon.s3;

/**
 * Configuration record for the S3 Wagon provider.
 *
 * <p>Encapsulates all tunable settings that can be supplied via the wagon
 * configuration block inside {@code settings.xml} or the POM's
 * {@code <repository>} section.
 *
 * <p>Example {@code settings.xml} snippet:
 * <pre>{@code
 * <server>
 *   <id>my-s3-repo</id>
 *   <configuration>
 *     <region>eu-west-1</region>
 *     <serverSideEncryption>AES256</serverSideEncryption>
 *     <storageClass>STANDARD</storageClass>
 *     <endpoint>https://custom-endpoint.example.com</endpoint>
 *     <pathStyleAccess>false</pathStyleAccess>
 *   </configuration>
 * </server>
 * }</pre>
 *
 * @param region               AWS region (e.g. {@code eu-west-1}). When blank the SDK
 *                             resolves the region from the environment.
 * @param serverSideEncryption Server-side encryption algorithm ({@code AES256} or
 *                             {@code aws:kms}). {@code null} means no explicit SSE header.
 * @param kmsKeyId             KMS key ID/ARN used when {@code serverSideEncryption} is
 *                             {@code aws:kms}. Optional.
 * @param storageClass         S3 storage class (e.g. {@code STANDARD}, {@code INTELLIGENT_TIERING}).
 *                             Defaults to {@code STANDARD}.
 * @param endpoint             Custom S3 endpoint URL. Useful for S3-compatible services
 *                             such as MinIO or LocalStack.
 * @param pathStyleAccess      Whether to use path-style access ({@code true}) instead of
 *                             virtual-hosted-style. Required for some S3-compatible services.
 * @param multipartThresholdMb Minimum file size in megabytes to trigger multipart upload.
 *                             Defaults to {@value #DEFAULT_MULTIPART_THRESHOLD_MB}.
 * @param multipartPartSizeMb  Size of each multipart part in megabytes.
 *                             Defaults to {@value #DEFAULT_MULTIPART_PART_SIZE_MB}.
 */
public record S3WagonConfiguration(
    String region,
    String serverSideEncryption,
    String kmsKeyId,
    String storageClass,
    String endpoint,
    boolean pathStyleAccess,
    long multipartThresholdMb,
    long multipartPartSizeMb
) {
  /**
   * Default multipart upload threshold: 100 MB.
   */
  public static final long DEFAULT_MULTIPART_THRESHOLD_MB = 100L;

  /**
   * Default multipart part size: 10 MB.
   */
  public static final long DEFAULT_MULTIPART_PART_SIZE_MB = 10L;

  /**
   * Default storage class used when none is specified.
   */
  public static final String DEFAULT_STORAGE_CLASS = "STANDARD";

  /**
   * Returns a configuration instance pre-populated with sensible defaults.
   *
   * @return default configuration
   */
  public static S3WagonConfiguration defaults() {
    return new S3WagonConfiguration(
        null,
        null,
        null,
        DEFAULT_STORAGE_CLASS,
        null,
        false,
        DEFAULT_MULTIPART_THRESHOLD_MB,
        DEFAULT_MULTIPART_PART_SIZE_MB
    );
  }

  /**
   * Returns {@code true} when server-side encryption should be requested.
   *
   * @return {@code true} if SSE is configured
   */
  public boolean hasServerSideEncryption() {
    return serverSideEncryption != null && !serverSideEncryption.isBlank();
  }

  /**
   * Returns {@code true} when a custom endpoint is configured.
   *
   * @return {@code true} if a custom endpoint URL is set
   */
  public boolean hasCustomEndpoint() {
    return endpoint != null && !endpoint.isBlank();
  }
}
