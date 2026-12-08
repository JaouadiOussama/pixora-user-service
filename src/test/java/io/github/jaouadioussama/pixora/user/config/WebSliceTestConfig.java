package io.github.jaouadioussama.pixora.user.config;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;

/** What a {@code @WebMvcTest} of another feature needs to run behind the real security rules. */
@TestConfiguration
@Import({SecurityConfig.class, ProblemExceptionHandler.class, TestJwtDecoderConfig.class})
public class WebSliceTestConfig {}
