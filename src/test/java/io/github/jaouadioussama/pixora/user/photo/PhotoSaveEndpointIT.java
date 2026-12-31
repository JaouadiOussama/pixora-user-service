package io.github.jaouadioussama.pixora.user.photo;

import static io.github.jaouadioussama.pixora.user.config.TestJwtDecoderConfig.TOKENS;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import io.github.jaouadioussama.pixora.user.AbstractIntegrationTest;
import io.github.jaouadioussama.pixora.user.config.TestJwtDecoderConfig;
import io.github.jaouadioussama.pixora.user.contract.ContractValidator;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The answers of {@code PUT /v1/users/me/photo}. What a save does is proven in {@link PhotoSaveIT}.
 */
@AutoConfigureMockMvc
@Import(TestJwtDecoderConfig.class)
// On its own thread, so that a test stuck on held work still fails.
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class PhotoSaveEndpointIT extends AbstractIntegrationTest {

  private static final String PUBLIC_PATH = "/api/v1/me/photo";
  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final ContractValidator contract = ContractValidator.forUserService();

  @Autowired private MockMvc mockMvc;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private PhotoProcessing processing;
  @Autowired private S3Client s3;
  @MockitoSpyBean private PhotoStorage storage;

  private final String token = tokenOf(UUID.randomUUID());

  @BeforeEach
  void createTheProfile() throws Exception {
    send(get("/v1/users/me"), token);
  }

  @Test
  void shouldAnswerTheProfileWithItsPhotoAndANewETag() throws Exception {
    String before = send(get("/v1/users/me"), token).getHeader(HttpHeaders.ETAG);
    UUID photo = upload(png());

    MockHttpServletResponse response = save(photo);

    assertThat(response.getStatus()).isEqualTo(200);
    contract.assertConforms("PUT", PUBLIC_PATH, response);
    assertThat(json(response).get("photo").get("url").stringValue())
        .isEqualTo("/media/profiles/" + photo + "/400.jpg");
    assertThat(response.getHeader(HttpHeaders.ETAG))
        .isNotNull()
        .isNotEqualTo(before)
        .isEqualTo(send(get("/v1/users/me"), token).getHeader(HttpHeaders.ETAG));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          {} | uploadId:INVALID_TYPE crop:INVALID_TYPE
          {"uploadId":"1-2-3-4-5","crop":[]} | uploadId:INVALID_TYPE crop:INVALID_TYPE
          {"uploadId":7,"crop":{}} | uploadId:INVALID_TYPE crop.x:INVALID_TYPE crop.y:INVALID_TYPE crop.size:INVALID_TYPE
          {"uploadId":"01932b6e-8f0a-7c41-a2d5-6b9e0f1a2c3d","crop":{"x":"0","y":1.5,"size":null}} | crop.x:INVALID_TYPE crop.y:INVALID_TYPE crop.size:INVALID_TYPE
          {"uploadId":"01932b6e-8f0a-7c41-a2d5-6b9e0f1a2c3d","crop":{"x":0,"y":0,"size":1,"depth":2},"z":1} | crop.depth:UNKNOWN_FIELD z:UNKNOWN_FIELD
          """)
  void shouldRefuseABadBodyWithTheCodeOfEachBadField(String body, String expected)
      throws Exception {
    MockHttpServletResponse response = save(MediaType.APPLICATION_JSON_VALUE, body);

    assertRefused(response, 400, "VALIDATION_FAILED");
    assertThat(json(response).get("errors").values())
        .extracting(
            error -> error.get("field").stringValue() + ":" + error.get("code").stringValue())
        .containsExactlyInAnyOrder(expected.split(" "));
  }

  @ParameterizedTest
  @CsvSource({"[]", "not json"})
  void shouldAnswerBadRequestWhenTheBodyIsNotAJsonObject(String body) throws Exception {
    assertRefused(save(MediaType.APPLICATION_JSON_VALUE, body), 400, "BAD_REQUEST");
  }

  // A JSON converter would read the merge patch: only the mapping refuses it.
  @Test
  void shouldAnswer415ForAnotherContentTypeAnd401WithoutAToken() throws Exception {
    MockHttpServletResponse patch = save("application/merge-patch+json", "{}");
    MockHttpServletResponse anonymous =
        mockMvc
            .perform(
                put("/v1/users/me/photo").contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andReturn()
            .getResponse();

    assertRefused(patch, 415, "UNSUPPORTED_MEDIA_TYPE");
    assertRefused(anonymous, 401, "UNAUTHENTICATED");
  }

  /** Cut to 32 bits, the first is 0, which fits. So are the other two cut to 64 bits. */
  @ParameterizedTest
  @CsvSource({"4294967296", "18446744073709551616", "-18446744073709551616"})
  void shouldAnswerCropInvalidForIntegersTooLargeForTheirType(String x) throws Exception {
    UUID photo = upload(png());

    MockHttpServletResponse response = save(photo, x);

    assertRefused(response, 400, "PHOTO_CROP_INVALID", "Invalid crop");
  }

  @Test
  void shouldAnswerSomeoneElsesUploadExactlyLikeAnUnknownOne() throws Exception {
    UUID theirs = request(tokenOf(UUID.randomUUID()));

    MockHttpServletResponse response = save(theirs);
    MockHttpServletResponse unknown = save(UUID.randomUUID());

    assertRefused(response, 404, "UPLOAD_NOT_FOUND", "Upload not found");
    assertThat(response.getContentAsString()).isEqualTo(unknown.getContentAsString());
  }

  @Test
  void shouldAnswer409ForAnExpiredUploadAnd400ForARefusedFile() throws Exception {
    UUID old = upload(png());
    jdbc.update(
        "UPDATE profile_photo SET created_at = now() - make_interval(mins => 30) WHERE id = ?",
        old);
    UUID text = upload("not a photo".getBytes(UTF_8));

    assertRefused(save(old), 409, "UPLOAD_EXPIRED", "Upload expired");
    assertRefused(save(text), 400, "PHOTO_UNSUPPORTED", "Unsupported photo");
  }

  @Test
  void shouldAnswer503WithRetryAfterWhenThePermitIsBusy() throws Exception {
    UUID photo = upload(png());
    var busy = new CompletableFuture<String>();
    var finish = new CompletableFuture<String>();
    Thread.ofVirtual()
        .start(
            () ->
                processing.run(
                    () -> {
                      busy.complete("busy");
                      return finish.join();
                    }));
    busy.join();

    try {
      MockHttpServletResponse response = save(photo);

      assertRefused(response, 503, "SERVICE_UNAVAILABLE");
      assertThat(response.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("2");
    } finally {
      finish.complete("finished");
      // Other test classes share this context and its one permit.
      await().ignoreExceptions().until(() -> processing.run(() -> true));
    }
  }

  @Test
  void shouldAnswer503WithoutRetryAfterWhenStorageFails() throws Exception {
    UUID photo = upload(png());
    doThrow(SdkClientException.create("storage is down")).when(storage).storeMedia(any(), any());

    MockHttpServletResponse response = save(photo);

    assertRefused(response, 503, "SERVICE_UNAVAILABLE");
    assertThat(response.getHeader(HttpHeaders.RETRY_AFTER)).isNull();
  }

  private UUID request(String bearer) throws Exception {
    var response =
        send(
            post("/v1/users/me/photo/uploads")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"contentType\":\"image/png\",\"size\":100}"),
            bearer);
    return UUID.fromString(json(response).get("uploadId").stringValue());
  }

  /** As the browser does with the presigned URL. */
  private UUID upload(byte[] file) throws Exception {
    UUID photo = request(token);
    s3.putObject(r -> r.bucket("uploads").key("profiles/" + photo), RequestBody.fromBytes(file));
    return photo;
  }

  private MockHttpServletResponse save(UUID photo) throws Exception {
    return save(photo, "0");
  }

  private MockHttpServletResponse save(UUID photo, String x) throws Exception {
    return save(
        MediaType.APPLICATION_JSON_VALUE,
        "{\"uploadId\":\"%s\",\"crop\":{\"x\":%s,\"y\":0,\"size\":10}}".formatted(photo, x));
  }

  private MockHttpServletResponse save(String contentType, String body) throws Exception {
    return send(put("/v1/users/me/photo").contentType(contentType).content(body), token);
  }

  private MockHttpServletResponse send(MockHttpServletRequestBuilder request, String bearer)
      throws Exception {
    return mockMvc
        .perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer))
        .andReturn()
        .getResponse();
  }

  private void assertRefused(MockHttpServletResponse response, int status, String code)
      throws Exception {
    assertThat(response.getStatus()).isEqualTo(status);
    contract.assertConforms("PUT", PUBLIC_PATH, response);
    assertThat(json(response).get("code").stringValue()).isEqualTo(code);
  }

  /** The contract has {@code type} and {@code title} only as examples: its validator skips them. */
  private void assertRefused(
      MockHttpServletResponse response, int status, String code, String title) throws Exception {
    assertRefused(response, status, code);
    assertThat(json(response).get("type").stringValue())
        .endsWith("/problem-types.md#" + code.toLowerCase(Locale.ROOT).replace('_', '-'));
    assertThat(json(response).get("title").stringValue()).isEqualTo(title);
  }

  private static JsonNode json(MockHttpServletResponse response) throws IOException {
    return JSON.readTree(response.getContentAsByteArray());
  }

  private static byte[] png() throws IOException {
    var file = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(20, 20, BufferedImage.TYPE_INT_RGB), "png", file);
    return file.toByteArray();
  }

  private static String tokenOf(UUID sub) {
    return TOKENS.valid(sub.toString(), "user." + sub, sub + "@example.com");
  }
}
