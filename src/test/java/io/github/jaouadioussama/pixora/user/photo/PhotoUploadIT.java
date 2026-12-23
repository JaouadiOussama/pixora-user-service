package io.github.jaouadioussama.pixora.user.photo;

import static io.github.jaouadioussama.pixora.user.config.TestJwtDecoderConfig.TOKENS;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import io.github.jaouadioussama.pixora.user.AbstractIntegrationTest;
import io.github.jaouadioussama.pixora.user.config.TestJwtDecoderConfig;
import io.github.jaouadioussama.pixora.user.contract.ContractValidator;
import java.net.URI;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

/** {@code POST /v1/users/me/photo/uploads} against a real database and object storage. */
@AutoConfigureMockMvc
@Import(TestJwtDecoderConfig.class)
class PhotoUploadIT extends AbstractIntegrationTest {

  private static final String PUBLIC_PATH = "/api/v1/me/photo/uploads";
  private static final byte[] PHOTO = "the bytes of a photo".getBytes(UTF_8);
  private static final String JPEG =
      "{\"contentType\":\"image/jpeg\",\"size\":%d}".formatted(PHOTO.length);
  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final ContractValidator contract = ContractValidator.forUserService();

  @Autowired private MockMvc mockMvc;
  @Autowired private JdbcTemplate jdbc;
  @MockitoSpyBean private PhotoStorage storage;

  private final UUID sub = UUID.randomUUID();
  private final String token = tokenOf(sub);

  @Test
  void shouldGiveTheCallerAUrlThatStorageAcceptsAndKeepAPendingRow() throws Exception {
    MockHttpServletResponse response = request(token, JPEG);

    assertThat(response.getStatus()).isEqualTo(200);
    contract.assertConforms("POST", PUBLIC_PATH, response);
    var upload = JSON.readTree(response.getContentAsString());
    UUID uploadId = UUID.fromString(upload.get("uploadId").stringValue());
    assertThat(uploadId.version()).isEqualTo(7);
    assertThat(uploads(sub))
        .singleElement()
        .satisfies(
            row ->
                assertThat(row)
                    .containsEntry("id", uploadId)
                    .containsEntry("status", "PENDING")
                    .containsEntry("raw_deleted_at", null));
    URI url = URI.create(upload.get("url").stringValue());
    assertThat(url.getPath()).isEqualTo("/uploads/profiles/" + uploadId);
    assertThat(PhotoStorageIT.put(url, "image/jpeg", PHOTO)).isEqualTo(200);
  }

  @ParameterizedTest
  @CsvSource({
    "image/gif, 100, UNSUPPORTED_TYPE",
    "application/pdf, 100, UNSUPPORTED_TYPE",
    "image/jpeg, 10485761, TOO_LARGE",
    "image/jpeg, 0, INVALID_TYPE"
  })
  void shouldStoreNothingWhenTheDeclaredFileIsRefused(String contentType, long size, String code)
      throws Exception {
    MockHttpServletResponse response =
        request(token, "{\"contentType\":\"%s\",\"size\":%d}".formatted(contentType, size));

    assertThat(response.getStatus()).isEqualTo(400);
    contract.assertConforms("POST", PUBLIC_PATH, response);
    assertThat(response.getContentAsString()).contains("VALIDATION_FAILED", code);
    assertThat(uploads(sub)).isEmpty();
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          400 | application/json             | []
          400 | application/json             | not json
          415 | application/merge-patch+json | {}
          415 | text/plain                   | {}
          """)
  void shouldMatchTheContractWhenTheBodyIsNotAJsonObject(
      int status, String contentType, String body) throws Exception {
    MockHttpServletResponse response = request(token, contentType, body);

    assertThat(response.getStatus()).isEqualTo(status);
    contract.assertConforms("POST", PUBLIC_PATH, response);
  }

  @Test
  void shouldAnswer401WhenThereIsNoToken() throws Exception {
    MockHttpServletResponse response =
        mockMvc
            .perform(
                post("/v1/users/me/photo/uploads")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(JPEG))
            .andReturn()
            .getResponse();

    assertThat(response.getStatus()).isEqualTo(401);
    contract.assertConforms("POST", PUBLIC_PATH, response);
  }

  @Test
  void shouldAnswer429WithRetryAfterWhenTenUploadsWereRequestedInTheLastHour() throws Exception {
    request(token, JPEG); // creates the profile
    insertUploads(sub, 9, 50);

    MockHttpServletResponse response = request(token, JPEG);

    assertThat(response.getStatus()).isEqualTo(429);
    contract.assertConforms("POST", PUBLIC_PATH, response);
    assertThat(response.getContentAsString()).contains("\"code\":\"RATE_LIMITED\"");
    // The oldest of the ten leaves the hour in 10 minutes.
    assertThat(Long.parseLong(response.getHeader(HttpHeaders.RETRY_AFTER))).isBetween(540L, 600L);
    assertThat(uploads(sub)).hasSize(10);
  }

  @Test
  void shouldNotCountUploadsOlderThanAnHourOrOfAnotherUser() throws Exception {
    UUID other = UUID.randomUUID();
    request(token, JPEG);
    request(tokenOf(other), JPEG);
    insertUploads(sub, 20, 61);
    insertUploads(other, 9, 1);

    assertThat(request(token, JPEG).getStatus()).isEqualTo(200);
    assertThat(request(tokenOf(other), JPEG).getStatus()).isEqualTo(429);
  }

  // A user with no profile yet, so the parallel requests also race to create it.
  @Test
  void shouldGiveExactlyTenUrlsWhenTwentyRequestsRunInParallel() {
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      List<Integer> statuses =
          IntStream.range(0, 20)
              .mapToObj(
                  i ->
                      CompletableFuture.supplyAsync(
                          () -> {
                            try {
                              return request(token, JPEG).getStatus();
                            } catch (Exception e) {
                              throw new IllegalStateException(e);
                            }
                          },
                          executor))
              .toList()
              .stream()
              .map(CompletableFuture::join)
              .toList();

      assertThat(Collections.frequency(statuses, 200)).isEqualTo(10);
      assertThat(Collections.frequency(statuses, 429)).isEqualTo(10);
    }
    assertThat(uploads(sub)).hasSize(10);
  }

  @Test
  void shouldKeepNoRowWhenTheUrlCannotBeSigned() throws Exception {
    doThrow(new IllegalStateException("no signature"))
        .when(storage)
        .presignUpload(any(), any(), anyLong());

    MockHttpServletResponse response = request(token, JPEG);

    assertThat(response.getStatus()).isEqualTo(500);
    assertThat(uploads(sub)).isEmpty();
  }

  private MockHttpServletResponse request(String bearer, String body) throws Exception {
    return request(bearer, MediaType.APPLICATION_JSON_VALUE, body);
  }

  private MockHttpServletResponse request(String bearer, String contentType, String body)
      throws Exception {
    return mockMvc
        .perform(
            post("/v1/users/me/photo/uploads")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer)
                .contentType(contentType)
                .content(body))
        .andReturn()
        .getResponse();
  }

  private List<Map<String, Object>> uploads(UUID owner) {
    return jdbc.queryForList("SELECT * FROM profile_photo WHERE profile_id = ?", owner);
  }

  private void insertUploads(UUID owner, int count, int minutesAgo) {
    for (int i = 0; i < count; i++) {
      jdbc.update(
          """
          INSERT INTO profile_photo (id, profile_id, status, created_at, updated_at)
          VALUES (gen_random_uuid(), ?, 'RETIRED',
                  now() - make_interval(mins => ?), now())
          """,
          owner,
          minutesAgo);
    }
  }

  private static String tokenOf(UUID id) {
    return TOKENS.valid(id.toString(), "photo." + id, "photo@example.com");
  }
}
