-- One index per list: its filter, then its order, newest follow first. The first one starts with
-- followed_id, so it also covers that foreign key and the follower count.
CREATE INDEX follow_followers_idx ON follow (followed_id, created_at DESC, follower_id DESC);
CREATE INDEX follow_following_idx ON follow (follower_id, created_at DESC, followed_id DESC);

DROP INDEX follow_followed_id_idx;
