package io.github.jaouadioussama.pixora.user.photo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

import io.github.jaouadioussama.pixora.user.AbstractIntegrationTest;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;

/** The cleanup job against a real database and object storage, with user-service's own key. */
@ExtendWith(OutputCaptureExtension.class)
class PhotoCleanupIT extends AbstractIntegrationTest {

  @Autowired private PhotoCleanup cleanup;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private ScheduledTaskHolder scheduled;
  @MockitoSpyBean private S3Client s3;

  @ParameterizedTest
  @ValueSource(strings = {"PENDING", "RETIRED"})
  void shouldDeleteTheThreeFilesAndTheRowWhenAnUnusedRowIsOverAnHourOld(String status) {
    Photo photo = photo(status, 61);

    cleanup.run();

    assertThat(exists(photo.raw())).isFalse();
    assertThat(exists(photo.large())).isFalse();
    assertThat(exists(photo.small())).isFalse();
    assertThat(rows(photo)).isZero();
  }

  @Test
  void shouldDeleteOnlyTheRawFileWhenACurrentRowIsOverAnHourOld() {
    Photo photo = photo("CURRENT", 61);

    cleanup.run();

    assertThat(exists(photo.raw())).isFalse();
    assertThat(exists(photo.large())).isTrue();
    assertThat(exists(photo.small())).isTrue();
    assertThat(rows(photo)).isOne();
    assertThat(rawDeletedAtIsSet(photo)).isTrue();
  }

  @ParameterizedTest
  @ValueSource(strings = {"PENDING", "CURRENT", "RETIRED"})
  void shouldKeepEverythingWhenARowIsUnderAnHourOld(String status) {
    Photo photo = photo(status, 59);

    cleanup.run();

    assertThat(exists(photo.raw())).isTrue();
    assertThat(exists(photo.large())).isTrue();
    assertThat(exists(photo.small())).isTrue();
    assertThat(rows(photo)).isOne();
    assertThat(rawDeletedAtIsSet(photo)).isFalse();
  }

  @Test
  void shouldDeleteTheRowWhenItsFilesAreAlreadyMissing() {
    Photo photo = row("PENDING", 61);

    cleanup.run();

    assertThat(rows(photo)).isZero();
  }

  @Test
  void shouldKeepTheRowUntilTheNextRunWhenDeletingAFileFails(CapturedOutput output) {
    Photo failing = photo("RETIRED", 62);
    Photo other = photo("RETIRED", 61);
    failToDelete(failing.small());

    cleanup.run();

    assertThat(rows(failing)).isOne();
    assertThat(exists(failing.small())).isTrue();
    assertThat(rows(other)).isZero();
    assertThat(output).contains("Cleanup of photo " + failing.id() + " failed");

    reset(s3);
    cleanup.run();

    assertThat(exists(failing.small())).isFalse();
    assertThat(rows(failing)).isZero();
  }

  @Test
  void shouldLeaveRawDeletedAtEmptyUntilTheNextRunWhenDeletingACurrentRawFileFails() {
    Photo photo = photo("CURRENT", 61);
    failToDelete(photo.raw());

    cleanup.run();

    assertThat(rawDeletedAtIsSet(photo)).isFalse();

    reset(s3);
    cleanup.run();

    assertThat(exists(photo.raw())).isFalse();
    assertThat(rawDeletedAtIsSet(photo)).isTrue();
  }

  @Test
  void shouldSucceedWhenTwoRunsCleanTheSameRows(CapturedOutput output) {
    List<Photo> unused = IntStream.range(0, 10).mapToObj(i -> photo("RETIRED", 61)).toList();
    List<Photo> current = IntStream.range(0, 10).mapToObj(i -> photo("CURRENT", 61)).toList();

    CompletableFuture<Void> first = CompletableFuture.runAsync(cleanup::run);
    CompletableFuture<Void> second = CompletableFuture.runAsync(cleanup::run);
    CompletableFuture.allOf(first, second).join();

    assertThat(unused).allSatisfy(photo -> assertThat(rows(photo)).isZero());
    assertThat(current)
        .allSatisfy(photo -> assertThat(rawDeletedAtIsSet(photo)).isTrue())
        .allSatisfy(photo -> assertThat(exists(photo.raw())).isFalse());
    assertThat(output).doesNotContain("Cleanup of photo");
  }

  @Test
  void shouldScheduleTheCleanupEveryHour() {
    assertThat(scheduled.getScheduledTasks())
        .extracting(ScheduledTask::getTask)
        .filteredOn(task -> task.toString().endsWith("PhotoCleanup.run"))
        .singleElement()
        .isInstanceOfSatisfying(
            CronTask.class, task -> assertThat(task.getExpression()).isEqualTo("0 0 * * * *"));
  }

  /** A photo's row and the keys of its three files. */
  private record Photo(UUID id) {
    File raw() {
      return new File("uploads", "profiles/" + id);
    }

    File large() {
      return new File("media", "profiles/" + id + "/400.jpg");
    }

    File small() {
      return new File("media", "profiles/" + id + "/128.jpg");
    }
  }

  private record File(String bucket, String key) {}

  private Photo photo(String status, int minutesOld) {
    Photo photo = row(status, minutesOld);
    for (File file : List.of(photo.raw(), photo.large(), photo.small())) {
      s3.putObject(b -> b.bucket(file.bucket()).key(file.key()), RequestBody.fromString("photo"));
    }
    return photo;
  }

  /** A row of its own user, with no files. */
  private Photo row(String status, int minutesOld) {
    UUID owner = UUID.randomUUID();
    UUID id = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO profile (id, username, email, created_at) VALUES (?, ?, ?, now())",
        owner,
        "cleanup." + owner,
        "cleanup@example.com");
    jdbc.update(
        """
        INSERT INTO profile_photo (id, profile_id, status, created_at, updated_at)
        VALUES (?, ?, ?, now() - make_interval(mins => ?), now())
        """,
        id,
        owner,
        status,
        minutesOld);
    return new Photo(id);
  }

  private void failToDelete(File file) {
    doThrow(SdkClientException.create("storage is down"))
        .when(s3)
        .deleteObject(
            argThat(
                (DeleteObjectRequest request) ->
                    request != null
                        && request.bucket().equals(file.bucket())
                        && request.key().equals(file.key())));
  }

  private boolean exists(File file) {
    try {
      s3.headObject(b -> b.bucket(file.bucket()).key(file.key()));
      return true;
    } catch (NoSuchKeyException e) {
      return false;
    }
  }

  private int rows(Photo photo) {
    return jdbc.queryForList("SELECT id FROM profile_photo WHERE id = ?", photo.id()).size();
  }

  private boolean rawDeletedAtIsSet(Photo photo) {
    return jdbc.queryForMap("SELECT raw_deleted_at FROM profile_photo WHERE id = ?", photo.id())
            .get("raw_deleted_at")
        != null;
  }
}
