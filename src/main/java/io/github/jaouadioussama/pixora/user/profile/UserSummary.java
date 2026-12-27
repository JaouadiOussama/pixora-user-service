package io.github.jaouadioussama.pixora.user.profile;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * The {@code UserSummary} schema of the contract: what a list shows of a user. Unset fields are
 * omitted.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record UserSummary(
    UUID id, String username, @Nullable String displayName, @Nullable Photo photo) {}
