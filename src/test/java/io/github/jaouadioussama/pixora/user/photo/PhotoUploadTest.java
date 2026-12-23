package io.github.jaouadioussama.pixora.user.photo;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PhotoUploadTest {

  // Spring MVC prints response bodies when its debug logging is on.
  @Test
  void shouldLeaveTheUrlOutWhenPrinted() {
    UUID uploadId = UUID.randomUUID();
    PhotoUpload upload =
        new PhotoUpload(uploadId, URI.create("http://storage/uploads/x?X-Amz-Signature=abc123"));

    assertThat(upload.toString()).contains(uploadId.toString()).doesNotContain("abc123", "storage");
  }
}
