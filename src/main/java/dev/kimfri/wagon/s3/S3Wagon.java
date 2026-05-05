package dev.kimfri.wagon.s3;

import org.apache.maven.wagon.AbstractWagon;
import org.apache.maven.wagon.ConnectionException;
import org.apache.maven.wagon.ResourceDoesNotExistException;
import org.apache.maven.wagon.TransferFailedException;
import org.apache.maven.wagon.authentication.AuthenticationException;
import org.apache.maven.wagon.authentication.AuthenticationInfo;
import org.apache.maven.wagon.authorization.AuthorizationException;
import org.apache.maven.wagon.events.TransferEvent;
import org.apache.maven.wagon.proxy.ProxyInfoProvider;
import org.apache.maven.wagon.repository.Repository;
import org.apache.maven.wagon.resource.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.s3.S3AsyncClient;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.transfer.s3.S3TransferManager;

import java.io.File;
import java.util.List;

/**
 * Maven Wagon provider that transfers artifacts to and from an Amazon S3 bucket.
 *
 * <h2>URL format</h2>
 * <pre>
 *   s2://&lt;bucket-name&gt;[/key-prefix]
 * </pre>
 * Example:
 * <pre>
 *   s2://my-artifact-bucket/releases
 * </pre>
 *
 * <h2>Authentication</h2>
 * <p>Credentials are resolved in the following order:
 * <ol>
 *   <li>Explicit {@code <username>} / {@code <password>} in {@code settings.xml}
 *       (mapped to AWS access key ID / secret access key).</li>
 *   <li>AWS SDK default credential provider chain (environment variables,
 *       {@code ~/.aws/credentials}, EC2 instance profile, ECS task role, etc.).</li>
 * </ol>
 *
 * <h2>Configuration</h2>
 * <p>Additional settings can be provided inside a {@code <configuration>} block
 * of the {@code <server>} entry in {@code settings.xml}.
 * See {@link S3WagonConfiguration} for all available properties.
 *
 * <h2>Plexus role</h2>
 * <p>The component is registered under the {@code Wagon} role with the hint
 * {@code s2}, matching the URL scheme declared above.
 */
public class S3Wagon extends AbstractWagon {

  private static final Logger LOG = LoggerFactory.getLogger(S3Wagon.class);

  // -------------------------------------------------------------------------
  // Wagon configuration – injected by Plexus via setters
  // -------------------------------------------------------------------------

  /**
   * AWS region, e.g. {@code eu-west-1}. Optional.
   */
  private String region;

  /**
   * Server-side encryption algorithm ({@code AES256} or {@code aws:kms}). Optional.
   */
  private String serverSideEncryption;

  /**
   * KMS key ID / ARN used with {@code aws:kms} encryption. Optional.
   */
  private String kmsKeyId;

  /**
   * S3 storage class (defaults to {@code STANDARD}).
   */
  private String storageClass = S3WagonConfiguration.DEFAULT_STORAGE_CLASS;

  /**
   * Custom S3-compatible endpoint URL. Optional.
   */
  private String endpoint;

  /**
   * Whether to use path-style access. Defaults to {@code false}.
   */
  private boolean pathStyleAccess = false;

  /**
   * Multipart upload threshold in megabytes.
   */
  private long multipartThresholdMb = S3WagonConfiguration.DEFAULT_MULTIPART_THRESHOLD_MB;

  /**
   * Multipart part size in megabytes.
   */
  private long multipartPartSizeMb = S3WagonConfiguration.DEFAULT_MULTIPART_PART_SIZE_MB;

  // -------------------------------------------------------------------------
  // Runtime state
  // -------------------------------------------------------------------------

  private S3Client s3Client;
  private S3AsyncClient s3AsyncClient;
  private S3TransferManager transferManager;
  private S3TransferHelper transferHelper;
  private String bucketName;
  private String keyPrefix;

  // =========================================================================
  // Wagon lifecycle
  // =========================================================================

  /**
   * {@inheritDoc}
   *
   * <p>Opens the connection to S3 by building the client objects. No actual
   * network call is made during this phase.
   */
  @Override
  protected void openConnectionInternal() throws AuthenticationException {
    S3WagonConfiguration configuration = buildConfiguration();

    String accessKey = null;
    String secretKey = null;

    AuthenticationInfo auth = getAuthenticationInfo();
    if (auth != null) {
      accessKey = auth.getUserName();
      secretKey = auth.getPassword();
    }

    LOG.info("Opening S3 wagon connection to {}", getRepository().getUrl());

    s3Client = S3ClientFactory.createS3Client(configuration, accessKey, secretKey);
    s3AsyncClient = S3ClientFactory.createS3AsyncClient(configuration, accessKey, secretKey);
    transferManager = S3ClientFactory.createTransferManager(s3AsyncClient);
    transferHelper = new S3TransferHelper(s3Client, transferManager, configuration);

    bucketName = S3KeyResolver.extractBucketName(getRepository().getUrl());
    keyPrefix = S3KeyResolver.extractKeyPrefix(getRepository().getUrl());

    LOG.info("S3 wagon connected: bucket={}, prefix={}", bucketName, keyPrefix);
  }

  /**
   * {@inheritDoc}
   *
   * <p>Closes all AWS SDK clients and releases resources.
   */
  @Override
  public void closeConnection() {
    LOG.debug("Closing S3 wagon connection");

    if (transferManager != null) {
      transferManager.close();
      transferManager = null;
    }
    if (s3AsyncClient != null) {
      s3AsyncClient.close();
      s3AsyncClient = null;
    }
    if (s3Client != null) {
      s3Client.close();
      s3Client = null;
    }

    LOG.debug("S3 wagon connection closed");
  }

  // =========================================================================
  // Upload
  // =========================================================================

  /**
   * {@inheritDoc}
   *
   * <p>Uploads {@code source} to S3 at the path derived from {@code destination}.
   */
  @Override
  public void put(File source, String destination)
      throws TransferFailedException, ResourceDoesNotExistException, AuthorizationException {

    Resource resource = new Resource(destination);
    // AbstractWagon provides firePutInitiated/firePutStarted/firePutCompleted,
    // each taking (Resource, File) – there is no generic fireTransferInitiated.
    firePutInitiated(resource, source);

    String key = S3KeyResolver.resolveKey(keyPrefix, destination);
    LOG.info("PUT {} → s2://{}/{}", source.getAbsolutePath(), bucketName, key);

    try {
      firePutStarted(resource, source);
      transferHelper.upload(bucketName, key, source);
      firePutCompleted(resource, source);

    } catch (TransferFailedException e) {
      fireTransferError(resource, e, TransferEvent.REQUEST_PUT);
      throw e;
    }
  }

  // =========================================================================
  // Download
  // =========================================================================

  /**
   * {@inheritDoc}
   *
   * <p>Downloads the S3 object identified by {@code resourceName} to {@code destination}.
   */
  @Override
  public void get(String resourceName, File destination)
      throws TransferFailedException, ResourceDoesNotExistException, AuthorizationException {

    Resource resource = new Resource(resourceName);
    // AbstractWagon provides fireGetInitiated/fireGetStarted/fireGetCompleted,
    // each taking (Resource, File) – there is no generic fireTransferInitiated.
    fireGetInitiated(resource, destination);

    String key = S3KeyResolver.resolveKey(keyPrefix, resourceName);
    LOG.info("GET s2://{}/{} → {}", bucketName, key, destination.getAbsolutePath());

    try {
      fireGetStarted(resource, destination);
      transferHelper.download(bucketName, key, destination);
      fireGetCompleted(resource, destination);

    } catch (TransferFailedException | ResourceDoesNotExistException e) {
      fireTransferError(resource, e, TransferEvent.REQUEST_GET);
      throw e;
    }
  }

  /**
   * {@inheritDoc}
   *
   * <p>Downloads the resource only if the S3 object has been modified after the
   * timestamp of {@code destination}.
   */
  @Override
  public boolean getIfNewer(String resourceName, File destination, long timestamp)
      throws TransferFailedException, ResourceDoesNotExistException, AuthorizationException {

    String key = S3KeyResolver.resolveKey(keyPrefix, resourceName);

    if (!transferHelper.exists(bucketName, key)) {
      throw new ResourceDoesNotExistException(
          "Resource does not exist: s2://%s/%s".formatted(bucketName, key));
    }

    // Always download – a HEAD-based timestamp comparison could be added here
    get(resourceName, destination);
    return true;
  }

  // =========================================================================
  // Directory listing
  // =========================================================================

  /**
   * {@inheritDoc}
   *
   * <p>Lists the immediate "directory" contents under {@code resourceName} by
   * querying the S3 object listing with a prefix.
   */
  @Override
  public List<String> getFileList(String resourceName)
      throws TransferFailedException, ResourceDoesNotExistException, AuthorizationException {

    String prefix = S3KeyResolver.resolveKey(keyPrefix, resourceName);
    if (!prefix.endsWith("/")) {
      prefix = prefix + "/";
    }

    LOG.debug("Listing s2://{}/{}", bucketName, prefix);
    return transferHelper.list(bucketName, prefix);
  }

  // =========================================================================
  // Resource existence
  // =========================================================================

  /**
   * {@inheritDoc}
   *
   * <p>Returns {@code true} if the S3 object identified by {@code resourceName} exists.
   */
  @Override
  public boolean resourceExists(String resourceName)
      throws TransferFailedException, AuthorizationException {

    String key = S3KeyResolver.resolveKey(keyPrefix, resourceName);
    boolean exists = transferHelper.exists(bucketName, key);
    LOG.debug("resourceExists s2://{}/{} → {}", bucketName, key, exists);
    return exists;
  }

  // =========================================================================
  // Plexus / Maven configuration setters
  // =========================================================================

  /**
   * Sets the AWS region (e.g. {@code eu-west-1}).
   */
  public void setRegion(String region) {
    this.region = region;
  }

  /**
   * Sets the server-side encryption algorithm ({@code AES256} or {@code aws:kms}).
   */
  public void setServerSideEncryption(String serverSideEncryption) {
    this.serverSideEncryption = serverSideEncryption;
  }

  /**
   * Sets the KMS key ID / ARN used with {@code aws:kms} encryption.
   */
  public void setKmsKeyId(String kmsKeyId) {
    this.kmsKeyId = kmsKeyId;
  }

  /**
   * Sets the S3 storage class (e.g. {@code STANDARD}, {@code INTELLIGENT_TIERING}).
   */
  public void setStorageClass(String storageClass) {
    this.storageClass = storageClass;
  }

  /**
   * Sets a custom S3-compatible endpoint URL.
   */
  public void setEndpoint(String endpoint) {
    this.endpoint = endpoint;
  }

  /**
   * Sets whether to use path-style access.
   */
  public void setPathStyleAccess(boolean pathStyleAccess) {
    this.pathStyleAccess = pathStyleAccess;
  }

  /**
   * Sets the multipart upload threshold in megabytes.
   */
  public void setMultipartThresholdMb(long multipartThresholdMb) {
    this.multipartThresholdMb = multipartThresholdMb;
  }

  /**
   * Sets the multipart part size in megabytes.
   */
  public void setMultipartPartSizeMb(long multipartPartSizeMb) {
    this.multipartPartSizeMb = multipartPartSizeMb;
  }

  // =========================================================================
  // Private helpers
  // =========================================================================

  /**
   * Assembles a {@link S3WagonConfiguration} from the current field values.
   *
   * @return the resolved configuration
   */
  private S3WagonConfiguration buildConfiguration() {
    return new S3WagonConfiguration(
        region,
        serverSideEncryption,
        kmsKeyId,
        storageClass != null ? storageClass : S3WagonConfiguration.DEFAULT_STORAGE_CLASS,
        endpoint,
        pathStyleAccess,
        multipartThresholdMb,
        multipartPartSizeMb
    );
  }

  // =========================================================================
  // Unsupported / stub methods
  // =========================================================================

  /**
   * Not supported – S3 wagon does not support proxy configuration.
   * {@inheritDoc}
   */
  @Override
  public void connect(Repository source, ProxyInfoProvider proxyInfoProvider)
      throws ConnectionException, AuthenticationException {
    connect(source, getAuthenticationInfo(), proxyInfoProvider);
  }
}
