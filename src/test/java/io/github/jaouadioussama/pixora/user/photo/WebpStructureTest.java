package io.github.jaouadioussama.pixora.user.photo;

import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.bytes;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.concat;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.srgbProfile;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.withDeclaredSize;
import static io.github.jaouadioussama.pixora.user.photo.WebpBytes.ALPHA;
import static io.github.jaouadioussama.pixora.user.photo.WebpBytes.ANIMATION;
import static io.github.jaouadioussama.pixora.user.photo.WebpBytes.PROFILE;
import static io.github.jaouadioussama.pixora.user.photo.WebpBytes.SIDE;
import static io.github.jaouadioussama.pixora.user.photo.WebpBytes.animation;
import static io.github.jaouadioussama.pixora.user.photo.WebpBytes.chunk;
import static io.github.jaouadioussama.pixora.user.photo.WebpBytes.frame;
import static io.github.jaouadioussama.pixora.user.photo.WebpBytes.image;
import static io.github.jaouadioussama.pixora.user.photo.WebpBytes.vp8x;
import static io.github.jaouadioussama.pixora.user.photo.WebpBytes.webp;
import static io.github.jaouadioussama.pixora.user.photo.WebpBytes.withRiffSize;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.jaouadioussama.pixora.user.config.ProblemException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Random;
import java.util.stream.Stream;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpStatus;

class WebpStructureTest {

  private static final byte[] IMAGE = image();
  private static final byte[] CANVAS = vp8x(0, SIDE, SIDE);
  private static final byte[] ANIMATED = concat(vp8x(ANIMATION, 64, 64), animation());

  /** Only their names matter: a file with one of these chunks is refused before it is read. */
  private static final byte[] LOSSLESS = chunk("VP8L", bytes(0x2F, 0, 0, 0, 0));

  private static final byte[] TRANSPARENCY = chunk("ALPH", bytes(0, 0));
  private static final byte[] IGNORED = chunk("JUNK", bytes(0, 0, 0, 0, 0));

  static Stream<Named<byte[]>> acceptedFiles() {
    return Stream.of(
        Named.of("simple", webp(IMAGE)),
        Named.of("extended", webp(CANVAS, IMAGE)),
        Named.of(
            "with metadata", webp(CANVAS, IMAGE, chunk("EXIF", bytes(1)), chunk("XMP ", bytes()))),
        Named.of("animated", webp(ANIMATED, frame(SIDE, SIDE, IMAGE))),
        Named.of("4000 × 3000", webp(vp8x(0, 4000, 3000), image(4000, 3000))),
        Named.of("alpha flag without ALPH", webp(vp8x(ALPHA, SIDE, SIDE), IMAGE)),
        Named.of("bytes after the RIFF size", concat(webp(CANVAS, IMAGE), LOSSLESS, bytes(1, 2))),
        Named.of("no padding after the last chunk", unpadded()),
        Named.of(
            "lossless and two images in the second frame",
            webp(ANIMATED, frame(SIDE, SIDE, IMAGE), frame(SIDE, SIDE, LOSSLESS, IMAGE, IMAGE))),
        Named.of(
            "a second frame that is cut off",
            webp(ANIMATED, frame(SIDE, SIDE, IMAGE), frame(SIDE, SIDE, bytes(1, 2, 3, 4)))));
  }

  @ParameterizedTest
  @MethodSource("acceptedFiles")
  void shouldPassUnchangedWhenTheImageIsOneLossyChunk(byte[] file) {
    assertThat(WebpStructure.check(file)).isSameAs(file);
  }

  static Stream<Named<byte[]>> lossyOnlyBreaches() {
    byte[] flagged = vp8x(ALPHA, SIDE, SIDE);
    return Stream.of(
        Named.of("lossless, simple", webp(LOSSLESS)),
        Named.of("lossless, extended", webp(CANVAS, LOSSLESS)),
        Named.of("lossless next to the image", webp(CANVAS, IMAGE, LOSSLESS)),
        Named.of("ALPH", webp(flagged, TRANSPARENCY, IMAGE)),
        Named.of("ALPH without the alpha flag", webp(CANVAS, TRANSPARENCY, IMAGE)),
        Named.of("ALPH after the image", webp(CANVAS, IMAGE, TRANSPARENCY)),
        Named.of("lossless in the first frame", animated(frame(SIDE, SIDE, LOSSLESS))),
        Named.of("lossless after the frame's image", animated(frame(SIDE, SIDE, IMAGE, LOSSLESS))),
        Named.of("ALPH in the first frame", animated(frame(SIDE, SIDE, TRANSPARENCY, IMAGE))),
        Named.of(
            "lossless at the top level of an animation",
            webp(ANIMATED, frame(SIDE, SIDE, IMAGE), LOSSLESS)),
        Named.of(
            "ALPH at the top level of an animation",
            webp(ANIMATED, TRANSPARENCY, frame(SIDE, SIDE, IMAGE))),
        Named.of("no image", webp(CANVAS)),
        Named.of("no image in the first frame", animated(frame(SIDE, SIDE))),
        Named.of(
            "image in the second frame only",
            webp(ANIMATED, frame(SIDE, SIDE), frame(SIDE, SIDE, IMAGE))),
        Named.of("two images", webp(CANVAS, IMAGE, IMAGE)),
        Named.of("two images, simple", webp(IMAGE, IMAGE)),
        Named.of("two images in the first frame", animated(frame(SIDE, SIDE, IMAGE, IMAGE))),
        Named.of(
            "image at the top level of an animation",
            webp(ANIMATED, IMAGE, frame(SIDE, SIDE, IMAGE))),
        Named.of(
            "two images, a frame and no animation flag",
            webp(CANVAS, frame(SIDE, SIDE, IMAGE), IMAGE, IMAGE)),
        Named.of("only a frame and no animation flag", webp(CANVAS, frame(SIDE, SIDE, IMAGE))));
  }

  @ParameterizedTest
  @MethodSource("lossyOnlyBreaches")
  void shouldRefuseWhenTheImageIsNotExactlyOneLossyChunk(byte[] file) {
    assertRefused(file);
  }

  /**
   * The reader follows a chunk that starts just before the end of its frame or of the RIFF size, so
   * treating those bytes as padding would let it decode what the check never saw. The last chunk
   * here is a harmless one: only where it ends can get the file refused.
   */
  static Stream<Named<byte[]>> chunksPastTheirEnd() {
    byte[] file = webp(CANVAS, IMAGE, IGNORED);
    int riffSize = file.length - 8;
    byte[] emptyChunk = chunk("JUNK", bytes());
    byte[] endless =
        concat("JUNK".getBytes(StandardCharsets.US_ASCII), bytes(0xFF, 0xFF, 0xFF, 0xFF));
    return Stream.of(
        Named.of("past the RIFF size", withRiffSize(file, riffSize - 4)),
        Named.of("header cut by the RIFF size", withRiffSize(file, riffSize - IGNORED.length + 4)),
        Named.of("past the frame", framedWithoutItsLast8Bytes(chunk("JUNK", emptyChunk))),
        Named.of(
            "header cut by the frame",
            framedWithoutItsLast8Bytes(chunk("JUNK", bytes(0, 0, 0, 0)))),
        Named.of("longer than any file", webp(CANVAS, IMAGE, endless)),
        Named.of("RIFF size past the file", Arrays.copyOf(file, file.length - 2)));
  }

  @ParameterizedTest
  @MethodSource("chunksPastTheirEnd")
  void shouldRefuseWhenAChunkDoesNotEndInsideItsFrameOrTheRiffSize(byte[] file) {
    assertRefused(file);
  }

  static Stream<Named<byte[]>> brokenContainers() {
    byte[] file = webp(IMAGE);
    byte[] notRiff = file.clone();
    notRiff[0] = 'X';
    byte[] notWebp = file.clone();
    notWebp[8] = 'X';
    byte[] canvas = Arrays.copyOfRange(CANVAS, 8, CANVAS.length);
    byte[] interFrame = image(SIDE, SIDE);
    interFrame[8] |= 1;
    return Stream.of(
        Named.of("empty", bytes()),
        Named.of("not RIFF", notRiff),
        Named.of("not WebP", notWebp),
        Named.of("no chunk", webp()),
        Named.of("RIFF size under 4", withRiffSize(file, 0)),
        Named.of(
            "RIFF size that ends before the first chunk",
            withRiffSize(Arrays.copyOf(webp(CANVAS), 20), 4)),
        Named.of("unknown first chunk", webp(chunk("JUNK", canvas), IMAGE)),
        Named.of("short VP8X", webp(chunk("VP8X", Arrays.copyOf(canvas, 9)), IMAGE)),
        Named.of("long VP8X", webp(chunk("VP8X", Arrays.copyOf(canvas, 11)), IMAGE)),
        Named.of("animation flag without a frame", webp(ANIMATED, IMAGE)),
        Named.of("short ANMF", animated(chunk("ANMF", bytes()))),
        Named.of("short image", webp(chunk("VP8 ", new byte[9]))),
        Named.of("image that is not a key frame", webp(CANVAS, interFrame)));
  }

  @ParameterizedTest
  @MethodSource("brokenContainers")
  void shouldRefuseWhenTheContainerIsBroken(byte[] file) {
    assertRefused(file);
  }

  static Stream<Named<byte[]>> otherSizes() {
    return Stream.of(
        Named.of("wider than the canvas", webp(CANVAS, image(SIDE + 1, SIDE))),
        Named.of("higher than the canvas", webp(CANVAS, image(SIDE, SIDE + 1))),
        Named.of("narrower than the canvas", webp(CANVAS, image(SIDE - 1, SIDE))),
        Named.of("lower than the canvas", webp(CANVAS, image(SIDE, SIDE - 1))),
        Named.of("256 wider than the canvas", webp(CANVAS, image(SIDE + 256, SIDE))),
        Named.of("256 higher than the canvas", webp(CANVAS, image(SIDE, SIDE + 256))),
        Named.of("canvas 65,536 wider", webp(vp8x(0, 0x10000 + SIDE, SIDE), IMAGE)),
        Named.of("bigger than the frame", animated(frame(SIDE, SIDE, image(64, 64)))),
        Named.of("smaller than the frame", animated(frame(64, 64, IMAGE))));
  }

  @ParameterizedTest
  @MethodSource("otherSizes")
  void shouldRefuseWhenTheImageSizeDiffersFromTheCanvasOrFrame(byte[] file) {
    assertRefused(file);
  }

  @Test
  void shouldIgnoreTheScalingBitsOfTheImageSize() {
    byte[] file = webp(CANVAS, image(0x4000 | SIDE, 0x8000 | SIDE));

    assertThat(WebpStructure.check(file)).isSameAs(file);
  }

  static Stream<Named<byte[][]>> unusableProfiles() {
    byte[] profile = srgbProfile();
    byte[] huge = chunk("ICCP", withDeclaredSize(profile, 0x7FFF_FF00));
    return Stream.of(
        Named.of("declared size larger than the data", new byte[][] {huge}),
        Named.of("rejected by Java", new byte[][] {chunk("ICCP", new byte[200])}),
        Named.of(
            "a usable profile after an unusable one", new byte[][] {huge, chunk("ICCP", profile)}),
        Named.of("no ICCP chunk", new byte[0][]));
  }

  @ParameterizedTest
  @MethodSource("unusableProfiles")
  void shouldClearTheProfileFlagWhenThereIsNoUsableProfile(byte[][] profiles) {
    byte[] chunks = concat(concat(profiles), IMAGE);
    byte[] file = webp(vp8x(PROFILE | ALPHA, SIDE, SIDE), chunks);
    byte[] original = file.clone();

    byte[] checked = WebpStructure.check(file);

    assertThat(checked).isEqualTo(webp(vp8x(ALPHA, SIDE, SIDE), chunks));
    assertThat(file).isEqualTo(original);
  }

  @Test
  void shouldKeepAUsableProfile() {
    byte[] profile = chunk("ICCP", srgbProfile());
    byte[] file = webp(vp8x(PROFILE, SIDE, SIDE), profile, IMAGE);

    assertThat(WebpStructure.check(file)).isSameAs(file);
  }

  @Test
  void shouldEndInAResultOrARefusalWhenTheFileIsTruncated() {
    byte[] file = sample();

    for (int length = 0; length <= file.length; length++) {
      byte[] cut = Arrays.copyOf(file, length);
      checkOrRefuse(cut);
      if (length >= 8) {
        checkOrRefuse(withRiffSize(cut, length - 8));
      }
    }
  }

  @Test
  void shouldEndInAResultOrARefusalWhenTheFileIsRandom() {
    Random random = new Random(1);
    byte[] sample = sample();
    for (int i = 0; i < 20_000; i++) {
      byte[] mutated = sample.clone();
      for (int change = random.nextInt(8); change >= 0; change--) {
        // Large and small values are where a change to a length matters.
        int value = random.nextBoolean() ? 0xFF * random.nextInt(2) : random.nextInt(256);
        mutated[random.nextInt(mutated.length)] = (byte) value;
      }
      checkOrRefuse(mutated);

      byte[] noise = new byte[random.nextInt(64)];
      random.nextBytes(noise);
      checkOrRefuse(webp(noise));
      checkOrRefuse(webp(CANVAS, noise));
    }
  }

  /** An animation with a profile, so that changes reach every part of the check. */
  private static byte[] sample() {
    return webp(
        vp8x(ANIMATION | PROFILE, SIDE, SIDE),
        chunk("ICCP", srgbProfile()),
        animation(),
        frame(SIDE, SIDE, IMAGE));
  }

  private static byte[] animated(byte[] frame) {
    return webp(ANIMATED, frame);
  }

  /**
   * The first frame's length leaves out the last 8 bytes of its content. The RIFF size covers them,
   * and they read as a chunk at the top level, so only the frame's end can get the file refused.
   */
  private static byte[] framedWithoutItsLast8Bytes(byte[] lastChunk) {
    byte[] frame = frame(SIDE, SIDE, IMAGE, lastChunk);
    frame[4] -= 8;
    return animated(frame);
  }

  /** A file whose last chunk has an odd length and no padding byte. */
  private static byte[] unpadded() {
    byte[] file = webp(CANVAS, IMAGE, chunk("EXIF", bytes(1)));
    return withRiffSize(Arrays.copyOf(file, file.length - 1), file.length - 9);
  }

  private static void checkOrRefuse(byte[] file) {
    try {
      assertThat(WebpStructure.check(file)).isNotNull();
    } catch (ProblemException refusal) {
      assertThat(refusal.code()).isEqualTo("PHOTO_UNSUPPORTED");
    }
  }

  private static void assertRefused(byte[] file) {
    assertThatThrownBy(() -> WebpStructure.check(file))
        .isInstanceOfSatisfying(
            ProblemException.class,
            refusal -> {
              assertThat(refusal.status()).isEqualTo(HttpStatus.BAD_REQUEST);
              assertThat(refusal.code()).isEqualTo("PHOTO_UNSUPPORTED");
              assertThat(refusal.detail()).isEqualTo("The file can't be used as a photo.");
            });
  }
}
