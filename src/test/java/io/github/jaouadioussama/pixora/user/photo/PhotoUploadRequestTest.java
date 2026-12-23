package io.github.jaouadioussama.pixora.user.photo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.InstanceOfAssertFactories.type;

import io.github.jaouadioussama.pixora.user.config.ValidationFailedException;
import io.github.jaouadioussama.pixora.user.config.ValidationFailedException.FieldError;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.json.JsonMapper;

class PhotoUploadRequestTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  @ParameterizedTest
  @CsvSource({"image/jpeg, 1", "image/png, 2483027", "image/webp, 10485760"})
  void shouldAcceptAPhotoWhenTypeAndSizeAreAllowed(String contentType, long size) {
    PhotoUploadRequest request =
        parse("{\"contentType\":\"%s\",\"size\":%d}".formatted(contentType, size));

    assertThat(request).isEqualTo(new PhotoUploadRequest(contentType, size));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      textBlock =
          """
          {"contentType":"image/gif","size":1} ; contentType ; UNSUPPORTED_TYPE
          {"contentType":"application/pdf","size":1} ; contentType ; UNSUPPORTED_TYPE
          {"contentType":"IMAGE/JPEG","size":1} ; contentType ; UNSUPPORTED_TYPE
          {"contentType":1,"size":1} ; contentType ; INVALID_TYPE
          {"size":1} ; contentType ; INVALID_TYPE
          {"contentType":"image/png","size":10485761} ; size ; TOO_LARGE
          {"contentType":"image/png","size":99999999999999999999} ; size ; TOO_LARGE
          {"contentType":"image/png","size":0} ; size ; INVALID_TYPE
          {"contentType":"image/png","size":-1} ; size ; INVALID_TYPE
          {"contentType":"image/png","size":1.5} ; size ; INVALID_TYPE
          {"contentType":"image/png","size":"1"} ; size ; INVALID_TYPE
          {"contentType":"image/png","size":null} ; size ; INVALID_TYPE
          {"contentType":"image/png"} ; size ; INVALID_TYPE
          {"contentType":"image/png","size":1,"name":"a.png"} ; name ; UNKNOWN_FIELD
          """)
  void shouldNameTheFieldAndCodeWhenAValueIsRefused(String body, String field, String code) {
    assertThatThrownBy(() -> parse(body))
        .asInstanceOf(type(ValidationFailedException.class))
        .extracting(ValidationFailedException::errors)
        .satisfies(
            errors ->
                assertThat(errors)
                    .extracting(FieldError::field, FieldError::code)
                    .containsExactly(tuple(field, code)));
  }

  private static PhotoUploadRequest parse(String body) {
    return PhotoUploadRequest.from(JSON.readTree(body));
  }
}
