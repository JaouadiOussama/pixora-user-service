package io.github.jaouadioussama.pixora.user.profile;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** The {@code CurrentUser} schema of the OpenAPI contract: unset fields are omitted. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProfileResponse(
    UUID id,
    String username,
    String email,
    @Nullable String displayName,
    @Nullable String bio,
    @Nullable Photo photo) {}
