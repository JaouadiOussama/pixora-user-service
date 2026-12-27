package io.github.jaouadioussama.pixora.user.follow;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.jaouadioussama.pixora.user.profile.UserSummary;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** The {@code UserPage} schema of the contract: no {@code nextCursor} on the last page. */
@JsonInclude(JsonInclude.Include.NON_NULL)
record UserPage(List<UserSummary> items, @Nullable String nextCursor) {}
