package io.github.jaouadioussama.pixora.user.photo;

import java.net.URI;
import java.time.Duration;
import java.util.UUID;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/** The photo files in object storage, under user-service's {@code profiles/} prefix (ADR-0030). */
@Component
class PhotoStorage {

  private static final Duration UPLOAD_URL_LIFETIME = Duration.ofMinutes(5);

  private final S3Presigner presigner;
  private final String uploadsBucket;

  PhotoStorage(S3Presigner presigner, PhotoStorageProperties storage) {
    this.presigner = presigner;
    this.uploadsBucket = storage.uploadsBucket();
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
                                    .key("profiles/" + photoId)
                                    .contentType(contentType)
                                    .contentLength(contentLength)))
            .url()
            .toExternalForm());
  }
}
