package dev.kimfri.wagon.s3;

/**
 * Utility class that resolves S3 object keys from a wagon repository URL and
 * a relative Maven resource path.
 *
 * <p>A wagon URL for S3 looks like:
 * <pre>
 *   s2://my-bucket/optional/prefix
 * </pre>
 *
 * <p>Given the resource path {@code com/example/foo/1.0/foo-1.0.jar}, the
 * resolved S3 key becomes {@code optional/prefix/com/example/foo/1.0/foo-1.0.jar}.
 */
public final class S3KeyResolver {

  /** Private constructor – utility class, not meant to be instantiated. */
  private S3KeyResolver() {}

  /**
   * Extracts the S3 bucket name from a wagon repository base URL.
   *
   * <p>The URL is expected to follow the pattern {@code s2://bucket-name[/prefix...]}.
   *
   * @param baseUrl the wagon repository base URL
   * @return the bucket name
   * @throws S3WagonException if the URL cannot be parsed
   */
  public static String extractBucketName(String baseUrl) {
    String normalised = normalise(baseUrl);
    // After stripping the scheme the remainder starts with <bucket>[/prefix...]
    int slashIndex = normalised.indexOf('/');
    if (slashIndex < 0) {
      return normalised;
    }
    return normalised.substring(0, slashIndex);
  }

  /**
   * Extracts the optional key prefix from a wagon repository base URL.
   *
   * <p>For {@code s2://bucket/my/prefix} the returned prefix is {@code my/prefix}.
   * Returns an empty string when no prefix is defined.
   *
   * @param baseUrl the wagon repository base URL
   * @return the prefix (never {@code null}), without a leading {@code /}
   */
  public static String extractKeyPrefix(String baseUrl) {
    String normalised = normalise(baseUrl);
    int slashIndex = normalised.indexOf('/');
    if (slashIndex < 0) {
      return "";
    }
    String prefix = normalised.substring(slashIndex + 1);
    // Strip trailing slashes
    while (prefix.endsWith("/")) {
      prefix = prefix.substring(0, prefix.length() - 1);
    }
    return prefix;
  }

  /**
   * Computes the S3 object key for a given Maven resource path and key prefix.
   *
   * @param keyPrefix    the prefix extracted from the base URL (may be empty)
   * @param resourcePath the relative Maven resource path (e.g. {@code com/example/foo/1.0/foo-1.0.jar})
   * @return the fully qualified S3 object key
   */
  public static String resolveKey(String keyPrefix, String resourcePath) {
    // Normalise the resource path – remove any leading slashes
    String resource = resourcePath.startsWith("/")
        ? resourcePath.substring(1)
        : resourcePath;

    if (keyPrefix == null || keyPrefix.isBlank()) {
      return resource;
    }
    return keyPrefix + "/" + resource;
  }

  // -------------------------------------------------------------------------
  // Private helpers
  // -------------------------------------------------------------------------

  /**
   * Strips the {@code s2://} scheme from the URL, returning the host + path portion.
   *
   * @param url the wagon URL
   * @return normalised URL without scheme
   * @throws S3WagonException if the URL does not start with a recognised S3 scheme
   */
  private static String normalise(String url) {
    if (url == null || url.isBlank()) {
      throw new S3WagonException("Wagon URL must not be null or blank");
    }
    // Accept both "s2://" and "s3://" schemes to be flexible
    for (String scheme : new String[]{"s2://", "s3://"}) {
      if (url.startsWith(scheme)) {
        return url.substring(scheme.length());
      }
    }
    throw new S3WagonException(
        "Unsupported wagon URL scheme. Expected 's2://' but got: " + url);
  }
}
