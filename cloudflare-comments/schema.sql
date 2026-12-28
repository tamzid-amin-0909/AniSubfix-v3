-- AniLab Cloudflare D1 Schema
-- Keeps lifetime total_comments count intact even after old unpopular comments are auto-pruned.

CREATE TABLE IF NOT EXISTS anime_stats (
  anime_id TEXT PRIMARY KEY,
  total_comments INTEGER NOT NULL DEFAULT 0,
  updated_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS comments (
  id TEXT PRIMARY KEY,
  anime_id TEXT NOT NULL,
  parent_comment_id TEXT,
  reply_to_author TEXT,
  user_id TEXT NOT NULL,
  author TEXT NOT NULL,
  avatar_initials TEXT NOT NULL,
  avatar_url TEXT,
  content TEXT NOT NULL,
  gif_url TEXT,
  episode_tag TEXT,
  likes INTEGER NOT NULL DEFAULT 0,
  report_count INTEGER NOT NULL DEFAULT 0,
  is_hidden INTEGER NOT NULL DEFAULT 0,
  created_at INTEGER NOT NULL,
  FOREIGN KEY (parent_comment_id) REFERENCES comments(id) ON DELETE CASCADE
);

-- Fast lookups for anime threads, Top 5 protected comments, and oldest-unpopular pruning
CREATE INDEX IF NOT EXISTS idx_comments_anime_parent_created
  ON comments(anime_id, parent_comment_id, is_hidden, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_comments_anime_likes
  ON comments(anime_id, parent_comment_id, likes DESC, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_comments_parent_created
  ON comments(parent_comment_id, created_at ASC);

CREATE TABLE IF NOT EXISTS comment_likes (
  comment_id TEXT NOT NULL,
  user_id TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  PRIMARY KEY (comment_id, user_id),
  FOREIGN KEY (comment_id) REFERENCES comments(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS comment_reports (
  comment_id TEXT NOT NULL,
  user_id TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  PRIMARY KEY (comment_id, user_id),
  FOREIGN KEY (comment_id) REFERENCES comments(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS rate_limits (
  bucket_key TEXT PRIMARY KEY,
  last_post_at INTEGER NOT NULL
);
