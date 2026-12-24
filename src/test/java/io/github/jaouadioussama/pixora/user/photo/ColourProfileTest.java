package io.github.jaouadioussama.pixora.user.photo;

import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.srgbProfile;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.withDeclaredSize;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ColourProfileTest {

  @Test
  void shouldAcceptAProfileWhenItIsWhole() {
    assertThat(ColourProfile.isUsable(srgbProfile())).isTrue();
  }

  @Test
  void shouldAcceptAProfileWhenBytesFollowItsDeclaredSize() {
    byte[] padded = Arrays.copyOf(srgbProfile(), srgbProfile().length + 10);

    assertThat(ColourProfile.isUsable(padded)).isTrue();
  }

  @ParameterizedTest
  @ValueSource(ints = {-1, 0, 127, 1024 * 1024 + 1, Integer.MAX_VALUE})
  void shouldRejectAProfileWhenItsDeclaredSizeIsOutOfBounds(int declaredSize) {
    byte[] data = withDeclaredSize(Arrays.copyOf(srgbProfile(), 2 * 1024 * 1024), declaredSize);

    assertThat(ColourProfile.isUsable(data)).isFalse();
  }

  @Test
  void shouldRejectAProfileWhenItDeclaresMoreThanItHolds() {
    byte[] cut = Arrays.copyOf(srgbProfile(), srgbProfile().length - 1);

    assertThat(ColourProfile.isUsable(cut)).isFalse();
  }

  @Test
  void shouldRejectAProfileWhenItIsShorterThanItsHeader() {
    assertThat(ColourProfile.isUsable(new byte[] {0, 0})).isFalse();
  }

  @Test
  void shouldRejectAProfileWhenJavaDoesNotAcceptIt() {
    byte[] zeros = withDeclaredSize(new byte[200], 200);

    assertThat(ColourProfile.isUsable(zeros)).isFalse();
  }
}
