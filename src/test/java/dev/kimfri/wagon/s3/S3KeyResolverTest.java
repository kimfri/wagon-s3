package dev.kimfri.wagon.s3;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Unit tests for {@link S3KeyResolver}.
 */
class S3KeyResolverTest {

  // -------------------------------------------------------------------------
  // extractBucketName
  // -------------------------------------------------------------------------

  @Test
  void extractBucketName_simpleUrl() {
    assertEquals("my-bucket", S3KeyResolver.extractBucketName("s3://my-bucket"));
  }

  @Test
  void extractBucketName_urlWithPrefix() {
    assertEquals("my-bucket", S3KeyResolver.extractBucketName("s3://my-bucket/releases"));
  }

  @Test
  void extractBucketName_urlWithDeepPrefix() {
    assertEquals("my-bucket",
        S3KeyResolver.extractBucketName("s3://my-bucket/company/releases/snapshots"));
  }

  @Test
  void extractBucketName_acceptsS3Scheme() {
    assertEquals("my-bucket", S3KeyResolver.extractBucketName("s3://my-bucket/prefix"));
  }

  @Test
  void extractBucketName_nullUrl_throws() {
    assertThrows(S3WagonException.class, () -> S3KeyResolver.extractBucketName(null));
  }

  @Test
  void extractBucketName_unsupportedScheme_throws() {
    assertThrows(S3WagonException.class,
        () -> S3KeyResolver.extractBucketName("http://my-bucket/prefix"));
  }

  // -------------------------------------------------------------------------
  // extractKeyPrefix
  // -------------------------------------------------------------------------

  @Test
  void extractKeyPrefix_noPrefix_returnsEmpty() {
    assertEquals("", S3KeyResolver.extractKeyPrefix("s3://my-bucket"));
  }

  @Test
  void extractKeyPrefix_singleSegment() {
    assertEquals("releases", S3KeyResolver.extractKeyPrefix("s3://my-bucket/releases"));
  }

  @Test
  void extractKeyPrefix_multiSegment() {
    assertEquals("company/releases",
        S3KeyResolver.extractKeyPrefix("s3://my-bucket/company/releases"));
  }

  @Test
  void extractKeyPrefix_stripsTrailingSlash() {
    assertEquals("releases",
        S3KeyResolver.extractKeyPrefix("s3://my-bucket/releases/"));
  }

  // -------------------------------------------------------------------------
  // resolveKey
  // -------------------------------------------------------------------------

  @Test
  void resolveKey_emptyPrefix() {
    assertEquals("com/example/foo/1.0/foo-1.0.jar",
        S3KeyResolver.resolveKey("", "com/example/foo/1.0/foo-1.0.jar"));
  }

  @Test
  void resolveKey_withPrefix() {
    assertEquals("releases/com/example/foo/1.0/foo-1.0.jar",
        S3KeyResolver.resolveKey("releases", "com/example/foo/1.0/foo-1.0.jar"));
  }

  @Test
  void resolveKey_stripsLeadingSlashFromResource() {
    assertEquals("releases/com/example/foo/1.0/foo-1.0.jar",
        S3KeyResolver.resolveKey("releases", "/com/example/foo/1.0/foo-1.0.jar"));
  }

  @Test
  void resolveKey_nullPrefixTreatedAsEmpty() {
    assertEquals("com/example/foo/1.0/foo-1.0.jar",
        S3KeyResolver.resolveKey(null, "com/example/foo/1.0/foo-1.0.jar"));
  }
}
