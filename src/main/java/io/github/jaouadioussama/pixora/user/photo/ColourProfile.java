package io.github.jaouadioussama.pixora.user.photo;

import java.awt.color.CMMException;
import java.awt.color.ICC_Profile;
import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * Whether a photo's colour profile can be used (ADR-0032, section 2). An unusable one is dropped, so
 * a decoder never sees it: some allocate whatever size a profile declares.
 */
final class ColourProfile {

  private static final int HEADER_BYTES = 128;
  private static final int MAX_BYTES = 1024 * 1024;

  private ColourProfile() {}

  /**
   * @param data the bytes of the profile that are really there
   */
  static boolean isUsable(byte[] data) {
    if (data.length < HEADER_BYTES) {
      return false;
    }
    int declaredSize = ByteBuffer.wrap(data).getInt();
    if (declaredSize < HEADER_BYTES || declaredSize > MAX_BYTES || declaredSize > data.length) {
      return false;
    }
    try {
      ICC_Profile.getInstance(Arrays.copyOf(data, declaredSize));
      return true;
    } catch (IllegalArgumentException | CMMException e) {
      return false;
    }
  }
}
