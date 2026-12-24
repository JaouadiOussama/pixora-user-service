package io.github.jaouadioussama.pixora.user.photo;

import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.iccSegment;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.insertAfterStart;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.photo;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.srgbProfile;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.withDeclaredSize;
import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.junit.jupiter.api.Test;

/**
 * The checked bytes, given to the decoder they protect. Surefire runs the tests with {@code
 * -Xmx512m}, so a decoder that allocates the size declared below fails with an OutOfMemoryError.
 */
class JpegStructureDecodeTest {

  private static final int HUGE = 0x7FFF_FF00;

  @Test
  void shouldBeDecodableWhenTheDroppedProfileDeclaresAHugeSize() throws IOException {
    byte[] file =
        insertAfterStart(photo(false), iccSegment(1, 1, withDeclaredSize(srgbProfile(), HUGE)));

    BufferedImage image = decodeWithTwelveMonkeys(JpegStructure.check(file));

    assertThat(image.getWidth()).isEqualTo(16);
  }

  private static BufferedImage decodeWithTwelveMonkeys(byte[] file) throws IOException {
    ImageReader reader = twelveMonkeysReader();
    try (ImageInputStream input = new MemoryCacheImageInputStream(new ByteArrayInputStream(file))) {
      reader.setInput(input);
      return reader.read(0);
    } finally {
      reader.dispose();
    }
  }

  private static ImageReader twelveMonkeysReader() {
    for (var readers = ImageIO.getImageReadersByFormatName("jpeg"); readers.hasNext(); ) {
      ImageReader reader = readers.next();
      if (reader.getClass().getName().startsWith("com.twelvemonkeys")) {
        return reader;
      }
    }
    throw new AssertionError("The TwelveMonkeys JPEG reader is not registered");
  }
}
