package io.github.jaouadioussama.pixora.user.photo;

import java.net.URI;
import java.time.Duration;
import java.util.UUID;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/** The photo files in object storage, under user-service's {@code profiles/} prefix (ADR-0030). */
@Component
class PhotoStorage {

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

  /** Deletes the file the browser uploaded. Succeeds if there is none. */
  void deleteUpload(UUID photoId) {
    delete(uploadsBucket, key(photoId));
  }

  /** Deletes the two sizes made from it. Succeeds if there are none. */
  void deleteMedia(UUID photoId) {
    delete(mediaBucket, key(photoId) + "/400.jpg");
    delete(mediaBucket, key(photoId) + "/128.jpg");
  }

  private void delete(String bucket, String key) {
    s3.deleteObject(request -> request.bucket(bucket).key(key));
  }

  private static String key(UUID photoId) {
    return "profiles/" + photoId;
  }
}
