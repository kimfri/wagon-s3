package dev.kimfri.wagon.s3;

import org.apache.maven.wagon.TransferFailedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.S3Object;
import software.amazon.awssdk.services.s3.model.ServerSideEncryption;
import software.amazon.awssdk.transfer.s3.S3TransferManager;
import software.amazon.awssdk.transfer.s3.model.CompletedFileUpload;
import software.amazon.awssdk.transfer.s3.model.UploadFileRequest;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;


/**
 * Low-level helper that executes S3 data-transfer operations.
 *
 * <p>Chooses between a simple {@link PutObjectRequest} and a multipart upload
 * via {@link S3TransferManager} depending on the file size relative to the
 * configured threshold.
 */
public final class S3TransferHelper {

  private static final Logger LOG = LoggerFactory.getLogger(S3TransferHelper.class);

  private final S3Client s3Client;
  private final S3TransferManager transferManager;
  private final S3WagonConfiguration configuration;

  /**
   * Constructs a new transfer helper.
   *
   * @param s3Client        synchronous S3 client for small-file and metadata operations
   * @param transferManager transfer manager for multipart uploads
   * @param configuration   wagon configuration
   */
  public S3TransferHelper(
      S3Client s3Client,
      S3TransferManager transferManager,
      S3WagonConfiguration configuration) {
    this.s3Client = s3Client;
    this.transferManager = transferManager;
    this.configuration = configuration;
  }

  // =========================================================================
  // Upload
  // =========================================================================

  /**
   * Uploads a local file to S3.
   *
   * <p>Files smaller than {@link S3WagonConfiguration#multipartThresholdMb()} MB are
   * uploaded in a single {@code PutObject} request. Larger files are uploaded using
   * the {@link S3TransferManager} which handles multipart automatically.
   *
   * @param bucket     S3 bucket name
   * @param key        S3 object key
   * @param sourceFile local file to upload
   * @throws TransferFailedException if the upload fails
   */
  public void upload(String bucket, String key, File sourceFile) throws TransferFailedException {
    long thresholdBytes = configuration.multipartThresholdMb() * 1024L * 1024L;

    if (sourceFile.length() >= thresholdBytes) {
      uploadMultipart(bucket, key, sourceFile);
    } else {
      uploadSinglePart(bucket, key, sourceFile);
    }
  }

  /**
   * Performs a single-part {@code PutObject} upload.
   */
  private void uploadSinglePart(String bucket, String key, File sourceFile)
      throws TransferFailedException {
    LOG.debug("Single-part upload: s2://{}/{} ({} bytes)", bucket, key, sourceFile.length());

    try {
      var requestBuilder = PutObjectRequest.builder()
          .bucket(bucket)
          .key(key)
          .contentLength(sourceFile.length())
          .storageClass(configuration.storageClass());

      applySseParameters(requestBuilder);

      s3Client.putObject(requestBuilder.build(), sourceFile.toPath());
      LOG.info("Uploaded s2://{}/{}", bucket, key);

    } catch (S3Exception e) {
      throw new TransferFailedException(
          "Failed to upload '%s' to s2://%s/%s: %s".formatted(
              sourceFile.getAbsolutePath(), bucket, key, e.getMessage()), e);
    }
  }

  /**
   * Performs a multipart upload using {@link S3TransferManager}.
   */
  private void uploadMultipart(String bucket, String key, File sourceFile)
      throws TransferFailedException {
    LOG.debug("Multipart upload: s2://{}/{} ({} bytes)", bucket, key, sourceFile.length());

    try {
      var putRequestBuilder = PutObjectRequest.builder()
          .bucket(bucket)
          .key(key)
          .storageClass(configuration.storageClass());

      applySseParameters(putRequestBuilder);

      UploadFileRequest uploadRequest = UploadFileRequest.builder()
          .putObjectRequest(putRequestBuilder.build())
          .source(sourceFile)
          .build();

      CompletedFileUpload completed = transferManager.uploadFile(uploadRequest)
          .completionFuture()
          .join();

      LOG.info("Multipart upload completed: s2://{}/{} ETag={}",
          bucket, key, completed.response().eTag());

    } catch (Exception e) {
      throw new TransferFailedException(
          "Multipart upload failed for '%s' to s2://%s/%s: %s".formatted(
              sourceFile.getAbsolutePath(), bucket, key, e.getMessage()), e);
    }
  }

  // =========================================================================
  // Download
  // =========================================================================

  /**
   * Downloads an S3 object to a local file.
   *
   * @param bucket          S3 bucket name
   * @param key             S3 object key
   * @param destinationFile local destination file
   * @throws TransferFailedException    if the download fails
   * @throws org.apache.maven.wagon.ResourceDoesNotExistException if the object does not exist
   */
  public void download(String bucket, String key, File destinationFile)
      throws TransferFailedException,
      org.apache.maven.wagon.ResourceDoesNotExistException {

    LOG.debug("Downloading s2://{}/{} → {}", bucket, key, destinationFile.getAbsolutePath());

    // Ensure parent directories exist
    try {
      Files.createDirectories(destinationFile.toPath().getParent());
    } catch (IOException e) {
      throw new TransferFailedException(
          "Cannot create parent directories for " + destinationFile, e);
    }

    try {
      GetObjectRequest getRequest = GetObjectRequest.builder()
          .bucket(bucket)
          .key(key)
          .build();

      try (ResponseInputStream<GetObjectResponse> responseStream =
               s3Client.getObject(getRequest)) {

        Files.copy(responseStream, destinationFile.toPath(),
            StandardCopyOption.REPLACE_EXISTING);
      }

      LOG.info("Downloaded s2://{}/{} ({} bytes)",
          bucket, key, destinationFile.length());

    } catch (NoSuchKeyException | NoSuchBucketException e) {
      throw new org.apache.maven.wagon.ResourceDoesNotExistException(
          "Resource does not exist: s2://%s/%s".formatted(bucket, key), e);
    } catch (S3Exception | IOException e) {
      throw new TransferFailedException(
          "Failed to download s2://%s/%s: %s".formatted(bucket, key, e.getMessage()), e);
    }
  }

  // =========================================================================
  // Existence check
  // =========================================================================

  /**
   * Checks whether an S3 object exists using a {@code HeadObject} request.
   *
   * @param bucket S3 bucket name
   * @param key    S3 object key
   * @return {@code true} if the object exists, {@code false} otherwise
   */
  public boolean exists(String bucket, String key) {
    try {
      s3Client.headObject(HeadObjectRequest.builder()
          .bucket(bucket)
          .key(key)
          .build());
      return true;
    } catch (S3Exception e) {
      return false;
    }
  }

  // =========================================================================
  // Listing
  // =========================================================================

  /**
   * Lists all object keys under the given prefix.
   *
   * @param bucket S3 bucket name
   * @param prefix key prefix to list (may be empty for the whole bucket)
   * @return list of matching S3 keys
   * @throws TransferFailedException if the listing fails
   */
  public List<String> list(String bucket, String prefix) throws TransferFailedException {
    LOG.debug("Listing s2://{}/{}", bucket, prefix);
    List<String> keys = new ArrayList<>();
    String continuationToken = null;

    try {
      do {
        var requestBuilder = ListObjectsV2Request.builder()
            .bucket(bucket)
            .prefix(prefix);

        if (continuationToken != null) {
          requestBuilder.continuationToken(continuationToken);
        }

        ListObjectsV2Response response = s3Client.listObjectsV2(requestBuilder.build());

        for (S3Object s3Object : response.contents()) {
          keys.add(s3Object.key());
        }

        continuationToken = response.isTruncated()
            ? response.nextContinuationToken()
            : null;

      } while (continuationToken != null);

    } catch (S3Exception e) {
      throw new TransferFailedException(
          "Failed to list s2://%s/%s: %s".formatted(bucket, prefix, e.getMessage()), e);
    }

    LOG.debug("Listed {} objects under s2://{}/{}", keys.size(), bucket, prefix);
    return keys;
  }

  // =========================================================================
  // Private helpers
  // =========================================================================

  /**
   * Applies server-side encryption headers to a {@link PutObjectRequest.Builder}
   * when encryption is configured.
   *
   * @param builder the request builder to annotate
   */
  private void applySseParameters(PutObjectRequest.Builder builder) {
    if (!configuration.hasServerSideEncryption()) {
      return;
    }

    String algorithm = configuration.serverSideEncryption();
    builder.serverSideEncryption(ServerSideEncryption.fromValue(algorithm));

    if ("aws:kms".equalsIgnoreCase(algorithm)
        && configuration.kmsKeyId() != null
        && !configuration.kmsKeyId().isBlank()) {
      builder.ssekmsKeyId(configuration.kmsKeyId());
    }

    LOG.debug("Applying SSE algorithm: {}", algorithm);
  }
}
