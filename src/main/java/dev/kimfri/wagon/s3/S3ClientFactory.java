package dev.kimfri.wagon.s3;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3AsyncClient;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.transfer.s3.S3TransferManager;

import java.net.URI;

/**
 * Factory responsible for constructing and configuring AWS S3 clients.
 *
 * <p>Supports:
 * <ul>
 *   <li>Default credential chain (environment variables, instance profile, etc.)</li>
 *   <li>Explicit access-key / secret-key credentials</li>
 *   <li>Custom endpoints for S3-compatible services (MinIO, LocalStack)</li>
 *   <li>Path-style access mode</li>
 * </ul>
 */
public final class S3ClientFactory {

  private static final Logger LOG = LoggerFactory.getLogger(S3ClientFactory.class);

  /** Private constructor – utility class, not meant to be instantiated. */
  private S3ClientFactory() {}

  /**
   * Creates a synchronous {@link S3Client} based on the supplied configuration and
   * optional explicit credentials.
   *
   * @param configuration wagon configuration
   * @param accessKey     AWS access key ID, or {@code null} to use the default provider chain
   * @param secretKey     AWS secret access key, or {@code null} to use the default provider chain
   * @return a fully configured {@link S3Client}
   */
  public static S3Client createS3Client(
      S3WagonConfiguration configuration,
      String accessKey,
      String secretKey) {

    AwsCredentialsProvider credentialsProvider = resolveCredentials(accessKey, secretKey);

    var builder = S3Client.builder()
        .credentialsProvider(credentialsProvider)
        .serviceConfiguration(S3Configuration.builder()
            .pathStyleAccessEnabled(configuration.pathStyleAccess())
            .build());

    // Apply optional region
    if (configuration.region() != null && !configuration.region().isBlank()) {
      LOG.debug("Configuring S3 client with region: {}", configuration.region());
      builder.region(Region.of(configuration.region()));
    } else {
      LOG.debug("No explicit region configured – relying on SDK region provider chain");
    }

    // Apply optional custom endpoint
    if (configuration.hasCustomEndpoint()) {
      LOG.debug("Configuring S3 client with custom endpoint: {}", configuration.endpoint());
      builder.endpointOverride(URI.create(configuration.endpoint()));
    }

    return builder.build();
  }

  /**
   * Creates an asynchronous {@link S3AsyncClient} that is required by
   * {@link S3TransferManager} for multipart uploads.
   *
   * @param configuration wagon configuration
   * @param accessKey     AWS access key ID, or {@code null} for default chain
   * @param secretKey     AWS secret access key, or {@code null} for default chain
   * @return a fully configured {@link S3AsyncClient}
   */
  public static S3AsyncClient createS3AsyncClient(
      S3WagonConfiguration configuration,
      String accessKey,
      String secretKey) {

    AwsCredentialsProvider credentialsProvider = resolveCredentials(accessKey, secretKey);

    var builder = S3AsyncClient.builder()
        .credentialsProvider(credentialsProvider)
        .serviceConfiguration(S3Configuration.builder()
            .pathStyleAccessEnabled(configuration.pathStyleAccess())
            .build());

    if (configuration.region() != null && !configuration.region().isBlank()) {
      builder.region(Region.of(configuration.region()));
    }

    if (configuration.hasCustomEndpoint()) {
      builder.endpointOverride(URI.create(configuration.endpoint()));
    }

    return builder.build();
  }

  /**
   * Creates an {@link S3TransferManager} backed by the async client.
   * The transfer manager handles multipart uploads transparently.
   *
   * @param asyncClient the async S3 client to use
   * @return a new {@link S3TransferManager}
   */
  public static S3TransferManager createTransferManager(S3AsyncClient asyncClient) {
    return S3TransferManager.builder()
        .s3Client(asyncClient)
        .build();
  }

  // -------------------------------------------------------------------------
  // Private helpers
  // -------------------------------------------------------------------------

  /**
   * Resolves the credentials provider to use.
   * Falls back to the SDK's default provider chain when explicit credentials are absent.
   *
   * @param accessKey AWS access key ID (may be {@code null} or blank)
   * @param secretKey AWS secret access key (may be {@code null} or blank)
   * @return the resolved {@link AwsCredentialsProvider}
   */
  private static AwsCredentialsProvider resolveCredentials(String accessKey, String secretKey) {
    if (accessKey != null && !accessKey.isBlank()
        && secretKey != null && !secretKey.isBlank()) {
      LOG.debug("Using explicit AWS credentials from Maven settings");
      return StaticCredentialsProvider.create(
          AwsBasicCredentials.create(accessKey, secretKey));
    }
    LOG.debug("No explicit credentials – using DefaultCredentialsProvider chain");
    return DefaultCredentialsProvider.create();
  }
}
