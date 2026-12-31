package io.github.jaouadioussama.pixora.user.photo;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.jaouadioussama.pixora.user.config.ProblemException;
import org.junit.jupiter.api.Test;

/** The two refusals of the uploaded file that {@link PhotoSaveEndpointIT} doesn't send. */
class PhotoRefusalsTest {

  @Test
  void shouldNameAMissingFileAndATooLargeOneAsTheCatalogDoes() {
    assertCatalogued(PhotoRefusals.fileMissing(), "upload-file-missing", "No file uploaded");
    assertCatalogued(PhotoRefusals.fileTooLarge(), "upload-file-too-large", "File too large");
  }

  private static void assertCatalogued(ProblemException refusal, String anchor, String title) {
    assertThat(refusal.type()).asString().endsWith("/problem-types.md#" + anchor);
    assertThat(refusal.title()).isEqualTo(title);
  }
}
