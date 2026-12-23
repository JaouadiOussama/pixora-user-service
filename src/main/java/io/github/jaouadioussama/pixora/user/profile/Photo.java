package io.github.jaouadioussama.pixora.user.profile;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * The {@code Photo} schema of the contract: the two sizes, relative to the app origin (ADR-0030,
 * section 7).
 */
public record Photo(String url, String smallUrl) {

  static @Nullable Photo of(@Nullable UUID photoId) {
    if (photoId == null) {
      return null;
    }
    String folder = "/media/profiles/" + photoId + "/";
    return new Photo(folder + "400.jpg", folder + "128.jpg");
  }
}
