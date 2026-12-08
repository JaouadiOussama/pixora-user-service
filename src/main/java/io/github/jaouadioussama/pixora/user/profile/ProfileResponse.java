package io.github.jaouadioussama.pixora.user.profile;

import java.util.UUID;

/** The {@code CurrentUser} schema of the OpenAPI contract. */
record ProfileResponse(UUID id, String username, String email) {}
