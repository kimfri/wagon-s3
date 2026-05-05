package dev.kimfri.wagon.s3;

/**
 * Custom exception thrown when S3 wagon operations fail.
 * Wraps underlying AWS SDK and I/O exceptions with context-aware messages.
 */
public class S3WagonException extends RuntimeException {

  /** Serial version UID for serialization compatibility. */
  private static final long serialVersionUID = 1L;

  /**
   * Constructs a new exception with the specified detail message.
   *
   * @param message the detail message
   */
  public S3WagonException(String message) {
    super(message);
  }

  /**
   * Constructs a new exception with the specified detail message and cause.
   *
   * @param message the detail message
   * @param cause   the cause of this exception
   */
  public S3WagonException(String message, Throwable cause) {
    super(message, cause);
  }
}
