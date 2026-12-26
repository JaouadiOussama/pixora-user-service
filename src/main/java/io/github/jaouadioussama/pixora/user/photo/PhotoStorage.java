package io.github.jaouadioussama.pixora.user.photo;

import java.net.URI;
import java.time.Duration;
import java.util.UUID;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/** The photo files in object storage, under user-service's {@code profiles/} prefix (ADR-0030). */
@Component
class PhotoStorage {

  /** The largest photo a user can upload. */
  static final int MAX_UPLOAD_BYTES = 10 * 1024 * 1024;

  private static final Duration UPLOAD_URL_LIFETIME = Duration.ofMinutes(5);

  private final S3Client s3;
  private final S3Presigner presigner;
  private final String uploadsBucket;
  private final String mediaBucket;

  PhotoStorage(S3Client s3, S3Presigner presigner, PhotoStorageProperties storage) {
    this.s3 = s3;
    this.presigner = presigner;
    this.uploadsBucket = storage.uploadsBucket();
    this.mediaBucket = storage.mediaBucket();
  }

  /**
   * A URL that lets its holder {@code PUT} one file of exactly this type and length. Keep it out of
   * logs.
   */
  URI presignUpload(UUID photoId, String contentType, long contentLength) {
    return URI.create(
        presigner
            .presignPutObject(
                request ->
                    request
                        .signatureDuration(UPLOAD_URL_LIFETIME)
                        .putObjectRequest(
                            put ->
                                put.bucket(uploadsBucket)
                                    .key(key(photoId))
                                    .contentType(contentType)
                                    .contentLength(contentLength)))
            .url()
            .toExternalForm());
  }

  /**
   * The file the browser uploaded. The presigned URL can still replace it, so its size is checked
   * again on the answer to the read.
   *
   * @throws io.github.jaouadioussama.pixora.user.config.ProblemException {@code
   *     UPLOAD_FILE_MISSING} or {@code UPLOAD_FILE_TOO_LARGE}
   */
  byte[] readUpload(UUID photoId) {
    try {
      long size =
          s3.headObject(request -> request.bucket(uploadsBucket).key(key(photoId))).contentLength();
      if (size > MAX_UPLOAD_BYTES) {
        throw PhotoRefusals.fileTooLarge();
      }
      // Read inside the call: the client's time limits stop counting once getObject returns.
      byte[] file =
          s3.getObject(
              request -> request.bucket(uploadsBucket).key(key(photoId)),
              (response, body) -> {
                if (response.contentLength() > MAX_UPLOAD_BYTES) {
                  body.abort(); // Closing alone would read the rest of the file.
                  return null;
                }
                return body.readNBytes(MAX_UPLOAD_BYTES);
              });
      if (file == null) {
        throw PhotoRefusals.fileTooLarge(); // Not inside the call: the SDK would wrap it.
      }
      return file;
    } catch (NoSuchKeyException e) {
      throw PhotoRefusals.fileMissing();
    }
  }

  /** Stores the two sizes made from it. */
  void storeMedia(UUID photoId, PhotoRenderer.ProfileJpegs jpegs) {
    put(largeKey(photoId), jpegs.large());
    put(smallKey(photoId), jpegs.small());
  }

  /** Deletes the file the browser uploaded. Succeeds if there is none. */
  void deleteUpload(UUID photoId) {
    delete(uploadsBucket, key(photoId));
  }

  /** Deletes the two sizes made from it. Succeeds if there are none. */
  void deleteMedia(UUID photoId) {
    delete(mediaBucket, largeKey(photoId));
    delete(mediaBucket, smallKey(photoId));
  }

  private void put(String key, byte[] jpeg) {
    s3.putObject(
        request -> request.bucket(mediaBucket).key(key).contentType("image/jpeg"),
        RequestBody.fromBytes(jpeg));
  }

  private void delete(String bucket, String key) {
    s3.deleteObject(request -> request.bucket(bucket).key(key));
  }

  private static String key(UUID photoId) {
    return "profiles/" + photoId;
  }

  private static String largeKey(UUID photoId) {
    return key(photoId) + "/400.jpg";
  }

  private static String smallKey(UUID photoId) {
    return key(photoId) + "/128.jpg";
  }
}
