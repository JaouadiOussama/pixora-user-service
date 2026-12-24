package io.github.jaouadioussama.pixora.user.photo;

import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.srgbProfile;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.withDeclaredSize;
import static io.github.jaouadioussama.pixora.user.photo.WebpBytes.ANIMATION;
import static io.github.jaouadioussama.pixora.user.photo.WebpBytes.PROFILE;
import static io.github.jaouadioussama.pixora.user.photo.WebpBytes.SIDE;
import static io.github.jaouadioussama.pixora.user.photo.WebpBytes.animation;
import static io.github.jaouadioussama.pixora.user.photo.WebpBytes.chunk;
import static io.github.jaouadioussama.pixora.user.photo.WebpBytes.frame;
import static io.github.jaouadioussama.pixora.user.photo.WebpBytes.image;
import static io.github.jaouadioussama.pixora.user.photo.WebpBytes.vp8x;
import static io.github.jaouadioussama.pixora.user.photo.WebpBytes.webp;
import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The checked bytes, given to the decoder they protect. Surefire runs the tests with {@code
 * -Xmx512m}, so a decoder that allocates the size declared below fails with an OutOfMemoryError.
 */
class WebpStructureDecodeTest {

  static Stream<Named<byte[]>> files() {
    byte[] huge = chunk("ICCP", withDeclaredSize(srgbProfile(), 0x7FFF_FF00));
    return Stream.of(
        Named.of("simple", webp(image())),
        Named.of("extended", webp(vp8x(0, SIDE, SIDE), image())),
        Named.of(
            "animated", webp(vp8x(ANIMATION, SIDE, SIDE), animation(), frame(SIDE, SIDE, image()))),
        Named.of(
            "with a usable profile",
            webp(vp8x(PROFILE, SIDE, SIDE), chunk("ICCP", srgbProfile()), image())),
        Named.of(
            "with a profile that declares a huge size",
            webp(vp8x(PROFILE, SIDE, SIDE), huge, image())));
  }

  @ParameterizedTest
  @MethodSource("files")
  void shouldDecodeThePhotoFromTheCheckedBytes(byte[] file) throws IOException {
    ImageReader reader = ImageIO.getImageReadersByFormatName("webp").next();
    try (ImageInputStream input =
        new MemoryCacheImageInputStream(new ByteArrayInputStream(WebpStructure.check(file)))) {
      reader.setInput(input);

      assertThat(reader.getWidth(0)).isEqualTo(SIDE);
      BufferedImage photo = reader.read(0);

      Color middle = new Color(photo.getRGB(SIDE / 2, SIDE / 2));
      assertThat(middle.getRed()).isGreaterThan(150);
      assertThat(middle.getGreen()).isLessThan(80);
    } finally {
      reader.dispose();
    }
  }
}
