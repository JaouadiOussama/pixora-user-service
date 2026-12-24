package io.github.jaouadioussama.pixora.user.photo;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Image I/O finds its plugins through the class loader, and the packaged jar has its own. So this
 * runs {@link Probe} inside the jar, the way {@code java -jar} loads the service.
 */
class PhotoReadersPackagedIT {

  @Test
  void shouldFindTheTwelveMonkeysReadersInThePackagedJar(@TempDir Path dir)
      throws IOException, InterruptedException {
    Path log = dir.resolve("probe.log");
    Process probe =
        new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Dloader.main=" + Probe.class.getName(),
                "-Dloader.path=target/test-classes",
                "-cp",
                Objects.requireNonNull(System.getProperty("packaged.jar")),
                "org.springframework.boot.loader.launch.PropertiesLauncher")
            .redirectErrorStream(true)
            .redirectOutput(log.toFile())
            .start();

    assertThat(probe.waitFor(1, TimeUnit.MINUTES)).isTrue();

    assertThat(Files.readString(log))
        .contains(
            "com.twelvemonkeys.imageio.plugins.jpeg.JPEGImageReader",
            "com.twelvemonkeys.imageio.plugins.webp.WebPImageReader");
    assertThat(probe.exitValue()).isZero();
  }

  static final class Probe {

    public static void main(String[] args) {
      for (PhotoFormat format : PhotoFormat.values()) {
        System.out.println(format.reader(new byte[0]).getClass().getName());
      }
    }
  }
}
