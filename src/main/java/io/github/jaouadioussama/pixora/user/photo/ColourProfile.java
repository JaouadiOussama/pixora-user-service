package io.github.jaouadioussama.pixora.user.photo;

import java.awt.color.CMMException;
import java.awt.color.ICC_Profile;
import java.nio.ByteBuffer;
import java.util.Arrays;
import org.jspecify.annotations.Nullable;

/**
 * Whether a photo's colour profile can be used (ADR-0032, section 2). An unusable one is dropped,
 * so a decoder never sees it: some allocate whatever size a profile declares.
 */
final class ColourProfile {

  private static final int HEADER_BYTES = 128;
  static final int MAX_BYTES = 1024 * 1024;

  private ColourProfile() {}

  /**
   * @param data the bytes of the profile that are really there
   */
  static boolean isUsable(byte[] data) {
    return usable(data) != null;
  }

  /**
   * @param data the bytes of the profile that are really there
   * @return the profile, or {@code null} if it can't be used
   */
  static @Nullable ICC_Profile usable(byte[] data) {
    if (data.length < HEADER_BYTES) {
      return null;
    }
    int declaredSize = ByteBuffer.wrap(data).getInt();
    if (declaredSize < HEADER_BYTES || declaredSize > MAX_BYTES || declaredSize > data.length) {
      return null;
    }
    try {
      return ICC_Profile.getInstance(Arrays.copyOf(data, declaredSize));
    } catch (IllegalArgumentException | CMMException e) {
      return null;
    }
  }
}
