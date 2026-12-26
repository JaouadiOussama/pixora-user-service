package io.github.jaouadioussama.pixora.user.follow;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.util.UUID;

@Embeddable
record FollowId(
    @Column(name = "follower_id") UUID followerId, @Column(name = "followed_id") UUID followedId) {}
