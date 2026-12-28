import { DurableObject } from "cloudflare:workers";

export interface Env {
  DB: D1Database;
  LIVE_CHAT_ROOM: DurableObjectNamespace<LiveChatRoom>;
  KLIPY_API_KEY?: string;
}

interface AttachedAnime {
  id: string;
  title: string;
  posterUrl: string;
  type: string;
  episodeTag?: string | null;
}

interface LiveMessageRow {
  id: string;
  user_id: string;
  author: string;
  avatar_initials: string;
  avatar_url: string | null;
  content: string;
  gif_url: string | null;
  reply_to_id: string | null;
  reply_to_author: string | null;
  reply_to_preview: string | null;
  attached_anime_json: string | null;
  likes: number;
  created_at: number;
}

const MAX_COMMENTS_PER_ANIME = 200;
const TOP_PROTECTED_COUNT = 5;
const FRESH_WINDOW_COUNT = 40;
const MAX_LIVE_MESSAGES = 300;
const COMMENT_COOLDOWN_MS = 10_000;
const LIVE_COOLDOWN_MS = 2_500;
const AUTO_HIDE_REPORT_THRESHOLD = 5;
const MAX_CONTENT_LEN = 500;
const MAX_AUTHOR_LEN = 32;

const ALLOWED_GIF_HOSTS = new Set([
  "nekos.best",
  "api.nekos.best",
  "cdn.otakugifs.xyz",
  "otakugifs.xyz",
  "static.klipy.com",
  "media.klipy.com",
  "klipy.com"
]);

// Strictly SFW reaction endpoints only
const SAFE_NEKOS_CATEGORIES = new Set([
  "happy", "smile", "laugh", "cry", "hug", "wave", "pat", "blush",
  "dance", "clap", "think", "facepalm", "sleep", "wink", "shrug",
  "thumbsup", "nope", "nod", "baka", "bored", "cuddle", "highfive",
  "pout", "smug", "stare", "yawn", "angry", "confused", "cheers",
  "salute", "shame", "lurk", "peck", "poke", "tickle", "yeet"
]);

const SAFE_OTAKU_REACTIONS = new Set([
  "happy", "smile", "laugh", "cry", "hug", "wave", "pat", "blush",
  "dance", "clap", "think", "facepalm", "sleep", "wink", "shrug",
  "thumbsup", "nope", "nod", "celebrate", "confused", "cool", "cheers",
  "excited", "giggle", "glare", "greet", "handhold",
  "mad", "nervous", "no", "ok", "panic", "pout", "proud", "run",
  "sad", "salute", "scared", "shock", "shy", "sigh", "smug", "sorry",
  "stare", "surprised", "sweat", "tired", "yawn", "yes", "yay"
]);

const NSFW_BLOCK_TERMS = [
  "nsfw", "hentai", "ecchi", "porn", "xxx", "nude", "naked", "sex",
  "boob", "tit", "ass", "butt", "pussy", "dick", "cock", "fuck",
  "lewd", "ahegao", "oppai", "gore", "blood", "fetish", "bdsm",
  "cum", "penis", "vagina", "strip", "bikini", "lingerie", "r18", "18+"
];

const ID_REGEX = /^[a-zA-Z0-9_:-]{1,80}$/;
const USER_ID_REGEX = /^[a-zA-Z0-9_-]{8,64}$/;

const JSON_HEADERS = {
  "content-type": "application/json; charset=utf-8",
  "access-control-allow-origin": "*",
  "access-control-allow-methods": "GET, POST, DELETE, OPTIONS",
  "access-control-allow-headers": "content-type, x-user-id"
};

function json(data: unknown, status = 200): Response {
  return new Response(JSON.stringify(data), { status, headers: JSON_HEADERS });
}

function errorJson(message: string, status = 400): Response {
  return json({ error: message }, status);
}

function normalizeProfanityText(raw: string): string {
  return raw
    .toLowerCase()
    .replace(/[@4]/g, "a")
    .replace(/3/g, "e")
    .replace(/[1!|]/g, "i")
    .replace(/0/g, "o")
    .replace(/[$5]/g, "s")
    .replace(/[7+]/g, "t")
    .replace(/[*•#?]+/g, "*");
}

const PROFANITY_PATTERNS: RegExp[] = [
  // Censored / obfuscated variants (e.g. puss*, f*ck, sh*t, b*tch, c*nt, d*ck, n*gg*, a*s)
  /(?<![a-z])p[\W_]*u[\W_]*s[\W_]*s[\W_]*[*y1i]/i,
  /(?<![a-z])p[\W_]*[*][\W_]*s[\W_]*s[\W_]*y/i,
  /(?<![a-z])f[\W_]*[u*][\W_]*c[\W_]*k/i,
  /(?<![a-z])f[\W_]*u[\W_]*[*][\W_]*k/i,
  /(?<![a-z])f[\W_]*c[\W_]*k(?![a-z])/i,
  /(?<![a-z])s[\W_]*h[\W_]*[i*][\W_]*t/i,
  /(?<![a-z])b[\W_]*[i*][\W_]*t[\W_]*c[\W_]*h/i,
  /(?<![a-z])b[\W_]*t[\W_]*c[\W_]*h(?![a-z])/i,
  /(?<![a-z])c[\W_]*[u*][\W_]*n[\W_]*t/i,
  /(?<![a-z])d[\W_]*[i*][\W_]*c[\W_]*k/i,
  /(?<![a-z])n[\W_]*[i*][\W_]*g[\W_]*g[\W_]*[a*e]/i,
  /(?<![a-z])a[\W_]*[*][\W_]*s(?![a-z])/i,
  // Strong curse words & slurs (allow trailing digits/extensions like fuckboy, pussy123)
  /motherfuck/i,
  /bullshit/i,
  /dipshit/i,
  /asshole/i,
  /dumbass/i,
  /jackass/i,
  /fatass/i,
  /dickhead/i,
  /cocksuck/i,
  /blowjob/i,
  /handjob/i,
  /boobjob/i,
  /pornhub/i,
  /hentai/i,
  /ahegao/i,
  /ecchi/i,
  /nsfw/i,
  /onlyfans/i,
  /dildo/i,
  /vibrator/i,
  /orgasm/i,
  /masturbat/i,
  /ejaculat/i,
  /penis/i,
  /vagina/i,
  /clitor/i,
  /testicl/i,
  /nipple/i,
  /boob(?:s|ies|y)?/i,
  /titt(?:y|ies)/i,
  /whore/i,
  /retard/i,
  /faggot/i,
  /nigger/i,
  /nigga/i,
  /pussy/i,
  /bastard/i,
  /porno(?:graphy)?/i,
  /nude(?:s|ity)?(?![a-z])/i,
  /naked(?![a-z])/i,
  /sext(?:ing|s)?/i,
  // Short words bounded strictly by letters so digits (sex69, ass99, cum1) are caught while 'classic', 'title', 'grape', 'document' pass
  /(?<![a-z])fuck(?:s|ed|er|ers|ing|in|tard|boy|face|wit|off)?(?![a-z])/i,
  /(?<![a-z])shit(?:s|ty|ted|ting|head|hole|face)?(?![a-z])/i,
  /(?<![a-z])bitch(?:es|ed|ing|y)?(?![a-z])/i,
  /(?<![a-z])cunt(?:s)?(?![a-z])/i,
  /(?<![a-z])dick(?:s)?(?![a-z])/i,
  /(?<![a-z])cock(?:s)?(?![a-z])/i,
  /(?<![a-z])ass(?:es)?(?![a-z])/i,
  /(?<![a-z])arse(?:s|hole)?(?![a-z])/i,
  /(?<![a-z])sex(?:y|ual)?(?![a-z])/i,
  /(?<![a-z])porn(?![a-z])/i,
  /(?<![a-z])xxx+(?![a-z])/i,
  /(?<![a-z])tit(?:s)?(?![a-z])/i,
  /(?<![a-z])cum(?:s|ming|shot)?(?![a-z])/i,
  /(?<![a-z])jizz(?![a-z])/i,
  /(?<![a-z])anal(?![a-z])/i,
  /(?<![a-z])fap(?:s|ping)?(?![a-z])/i,
  /(?<![a-z])milf(?:s)?(?![a-z])/i,
  /(?<![a-z])rape(?:s|d|ist)?(?![a-z])/i,
  /(?<![a-z])rapist(?:s)?(?![a-z])/i,
  /(?<![a-z])slut(?:s|ty)?(?![a-z])/i,
  /(?<![a-z])hoe(?:s)?(?![a-z])/i,
  /(?<![a-z])fag(?:s)?(?![a-z])/i,
  /(?<![a-z])stfu(?![a-z])/i,
  /(?<![a-z])gtfo(?![a-z])/i,
  /(?<![a-z])kys(?![a-z])/i,
  /(?<![a-z])bdsm(?![a-z])/i,
  /(?<![a-z])fetish(?:es)?(?![a-z])/i,
  /(?<![a-z])horny(?![a-z])/i,
  /(?<![a-z])lewd(?![a-z])/i,
  /(?<![a-z])oppai(?![a-z])/i,
  /(?<![a-z])thot(?:s)?(?![a-z])/i,
  /(?<![a-z])simp(?![a-z])/i,
  /(?<![a-z])r18(?![a-z])/i
];

function containsProfanity(text: string): boolean {
  const clean = text.trim();
  if (!clean) return false;
  const normalized = normalizeProfanityText(clean);
  if (PROFANITY_PATTERNS.some((re) => re.test(clean) || re.test(normalized))) {
    return true;
  }
  // Check collapsed copy to catch spaced/dotted/underscored bypasses like "p.u.s.s.y" or "f u c k"
  const collapsed = normalized.replace(/[\s._-]+/g, "");
  if (collapsed !== normalized) {
    return PROFANITY_PATTERNS.some((re) => re.test(collapsed));
  }
  return false;
}

const RESERVED_AUTHOR_EXACT = new Set([
  "demo", "admin", "administrator", "owner", "mod", "moderator",
  "staff", "dev", "developer", "official", "system", "support",
  "anilab", "founder", "creator", "ceo", "boss", "root", "sysadmin",
  "superuser", "team", "bot", "automod", "manager", "security",
  "verified", "verify", "helpdesk", "gm", "anonymous"
]);

const RESERVED_AUTHOR_PATTERNS: RegExp[] = [
  /admin(?:istrator)?/i,
  /moderator/i,
  /(?<![a-z])owner(?![a-z])/i,
  /(?<![a-z])staff(?![a-z])/i,
  /(?<![a-z])mod(?:s)?(?![a-z])/i,
  /(?<![a-z])dev(?:eloper|s)?(?![a-z])/i,
  /(?<![a-z])official(?![a-z])/i,
  /(?<![a-z])system(?![a-z])/i,
  /(?<![a-z])support(?![a-z])/i,
  /anilab/i,
  /(?<![a-z])founder(?![a-z])/i,
  /(?<![a-z])sysadmin(?![a-z])/i,
  /(?<![a-z])superuser(?![a-z])/i,
  /(?<![a-z])automod(?![a-z])/i,
  /(?<![a-z])security(?![a-z])/i,
  /(?<![a-z])verified(?![a-z])/i
];

function isReservedAuthorName(raw: string): boolean {
  const clean = raw.trim();
  if (!clean) return true;
  const normalized = normalizeProfanityText(clean).replace(/[\s._-]+/g, "");
  if (RESERVED_AUTHOR_EXACT.has(normalized)) return true;
  if (RESERVED_AUTHOR_EXACT.has(clean.toLowerCase())) return true;
  const leetspeak = normalizeProfanityText(clean);
  return RESERVED_AUTHOR_PATTERNS.some((re) => re.test(clean) || re.test(leetspeak));
}

function containsNsfwTerm(text: string): boolean {
  const lower = text.toLowerCase();
  return NSFW_BLOCK_TERMS.some((term) => lower.includes(term));
}

function sanitizeText(raw: unknown, maxLen: number): string {
  if (typeof raw !== "string") return "";
  return raw
    .replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F]/g, "")
    .trim()
    .slice(0, maxLen);
}

const ALLOWED_MAL_AVATAR_HOSTS = new Set([
  "cdn.myanimelist.net",
  "myanimelist.net",
  "s4.anilist.co"
]);

function validateMalAvatarUrl(raw: unknown): string | null {
  if (raw == null || raw === "") return null;
  if (typeof raw !== "string") return null;
  const trimmed = raw.trim();
  if (!trimmed || trimmed.length > 400) return null;
  const lower = trimmed.toLowerCase();
  if (
    lower.includes("questionmark") ||
    lower.includes("apple-touch-icon") ||
    lower.includes("/na.") ||
    lower.includes("/default.")
  ) {
    return null;
  }
  let parsed: URL;
  try {
    parsed = new URL(trimmed);
  } catch {
    return null;
  }
  if (parsed.protocol !== "https:") return null;
  const host = parsed.hostname.toLowerCase();
  const allowed =
    ALLOWED_MAL_AVATAR_HOSTS.has(host) ||
    host.endsWith(".myanimelist.net") ||
    host.endsWith(".anilist.co");
  if (!allowed) return null;
  return parsed.toString();
}

function makeInitials(author: string): string {
  const words = author.trim().split(/\s+/).filter(Boolean);
  if (words.length >= 2) {
    return (words[0][0] + words[1][0]).toUpperCase();
  }
  return author.trim().slice(0, 2).toUpperCase().padEnd(1, "A");
}

function validateSafeGifUrl(raw: unknown): string | null {
  if (raw == null || raw === "") return null;
  if (typeof raw !== "string") return null;
  const trimmed = raw.trim();
  if (!trimmed) return null;
  if (trimmed.length > 500) return null;
  if (containsNsfwTerm(trimmed)) return null;

  let parsed: URL;
  try {
    parsed = new URL(trimmed);
  } catch {
    return null;
  }
  if (parsed.protocol !== "https:") return null;
  const host = parsed.hostname.toLowerCase();
  const isAllowed =
    ALLOWED_GIF_HOSTS.has(host) ||
    host.endsWith(".klipy.com") ||
    host.endsWith(".otakugifs.xyz");
  if (!isAllowed) return null;

  const lowerPath = parsed.pathname.toLowerCase();
  const hasAllowedExt =
    lowerPath.endsWith(".gif") ||
    lowerPath.endsWith(".webp") ||
    lowerPath.endsWith(".png") ||
    lowerPath.endsWith(".jpg") ||
    lowerPath.endsWith(".jpeg");
  if (!hasAllowedExt) return null;

  return parsed.toString();
}

function validateAttachedAnime(raw: unknown): AttachedAnime | null {
  if (!raw || typeof raw !== "object") return null;
  const obj = raw as Record<string, unknown>;
  const id = sanitizeText(obj.id, 80);
  const title = sanitizeText(obj.title, 120);
  if (!id || !ID_REGEX.test(id) || !title) return null;

  let posterUrl = "";
  if (typeof obj.posterUrl === "string" && obj.posterUrl.trim().startsWith("https://")) {
    try {
      const p = new URL(obj.posterUrl.trim());
      if (p.protocol === "https:") {
        posterUrl = p.toString().slice(0, 400);
      }
    } catch {
      posterUrl = "";
    }
  }
  const type = sanitizeText(obj.type, 24) || "TV";
  const episodeTag = sanitizeText(obj.episodeTag, 24) || null;
  return { id, title, posterUrl, type, episodeTag };
}

function formatTimeAgo(createdAtMs: number, nowMs = Date.now()): string {
  const diffSec = Math.max(0, Math.floor((nowMs - createdAtMs) / 1000));
  if (diffSec < 60) return "Just now";
  const min = Math.floor(diffSec / 60);
  if (min < 60) return `${min}m ago`;
  const hr = Math.floor(min / 60);
  if (hr < 24) return `${hr}h ago`;
  const days = Math.floor(hr / 24);
  if (days < 30) return `${days}d ago`;
  const months = Math.floor(days / 30);
  return `${months}mo ago`;
}

async function checkAndSetRateLimit(
  db: D1Database,
  bucketKey: string,
  cooldownMs: number
): Promise<boolean> {
  const now = Date.now();
  const row = await db
    .prepare("SELECT last_post_at FROM rate_limits WHERE bucket_key = ?")
    .bind(bucketKey)
    .first<{ last_post_at: number }>();
  if (row && now - row.last_post_at < cooldownMs) {
    return false;
  }
  await db
    .prepare(
      "INSERT INTO rate_limits (bucket_key, last_post_at) VALUES (?, ?) ON CONFLICT(bucket_key) DO UPDATE SET last_post_at = excluded.last_post_at"
    )
    .bind(bucketKey, now)
    .run();
  return true;
}

/**
 * Smart pruning for anime comments:
 * - Max 200 stored top-level comments per anime.
 * - Top 5 most-loved (likes DESC, created_at DESC) are ALWAYS protected.
 * - Newest 40 comments stay protected so fresh comments can earn likes.
 * - Among the remaining older comments, deletes lowest likes first, then oldest first.
 * - anime_stats.total_comments is NOT decremented so the real lifetime count stays intact.
 */
async function pruneAnimeComments(db: D1Database, animeId: string): Promise<void> {
  const countRow = await db
    .prepare(
      "SELECT COUNT(*) as cnt FROM comments WHERE anime_id = ? AND parent_comment_id IS NULL AND is_hidden = 0"
    )
    .bind(animeId)
    .first<{ cnt: number }>();
  const currentCount = countRow?.cnt ?? 0;
  if (currentCount <= MAX_COMMENTS_PER_ANIME) return;

  const toDeleteCount = currentCount - MAX_COMMENTS_PER_ANIME;

  const top5Rows = await db
    .prepare(
      "SELECT id FROM comments WHERE anime_id = ? AND parent_comment_id IS NULL AND is_hidden = 0 ORDER BY likes DESC, created_at DESC LIMIT ?"
    )
    .bind(animeId, TOP_PROTECTED_COUNT)
    .all<{ id: string }>();

  const freshRows = await db
    .prepare(
      "SELECT id FROM comments WHERE anime_id = ? AND parent_comment_id IS NULL AND is_hidden = 0 ORDER BY created_at DESC LIMIT ?"
    )
    .bind(animeId, FRESH_WINDOW_COUNT)
    .all<{ id: string }>();

  const protectedIds = new Set<string>([
    ...top5Rows.results.map((r) => r.id),
    ...freshRows.results.map((r) => r.id)
  ]);

  // Fetch oldest pool and sort by least popular first (likes ASC, created_at ASC)
  const candidates = await db
    .prepare(
      "SELECT id, likes, created_at FROM comments WHERE anime_id = ? AND parent_comment_id IS NULL AND is_hidden = 0 ORDER BY created_at ASC LIMIT ?"
    )
    .bind(animeId, Math.max(toDeleteCount * 4, 100))
    .all<{ id: string; likes: number; created_at: number }>();

  const deletable = candidates.results
    .filter((row) => !protectedIds.has(row.id))
    .sort((a, b) => {
      if (a.likes !== b.likes) return a.likes - b.likes;
      return a.created_at - b.created_at;
    })
    .slice(0, toDeleteCount);

  if (deletable.length === 0) return;

  const statements = deletable.map((row) =>
    db.prepare("DELETE FROM comments WHERE id = ? AND anime_id = ?").bind(row.id, animeId)
  );
  await db.batch(statements);
}

async function handleGetComments(env: Env, animeId: string, viewerId: string | null): Promise<Response> {
  if (!ID_REGEX.test(animeId)) return errorJson("Invalid animeId");

  const stats = await env.DB
    .prepare("SELECT total_comments FROM anime_stats WHERE anime_id = ?")
    .bind(animeId)
    .first<{ total_comments: number }>();

  const topLevelRes = await env.DB
    .prepare(
      `SELECT id, user_id, author, avatar_initials, avatar_url, content, gif_url, episode_tag, likes, created_at
       FROM comments
       WHERE anime_id = ? AND parent_comment_id IS NULL AND is_hidden = 0
       ORDER BY created_at DESC
       LIMIT ?`
    )
    .bind(animeId, MAX_COMMENTS_PER_ANIME)
    .all<{
      id: string;
      user_id: string;
      author: string;
      avatar_initials: string;
      avatar_url: string | null;
      content: string;
      gif_url: string | null;
      episode_tag: string | null;
      likes: number;
      created_at: number;
    }>();

  const replyRes = await env.DB
    .prepare(
      `SELECT id, parent_comment_id, reply_to_author, user_id, author, avatar_initials, avatar_url, content, gif_url, likes, created_at
       FROM comments
       WHERE anime_id = ? AND parent_comment_id IS NOT NULL AND is_hidden = 0
       ORDER BY created_at ASC
       LIMIT 600`
    )
    .bind(animeId)
    .all<{
      id: string;
      parent_comment_id: string;
      reply_to_author: string | null;
      user_id: string;
      author: string;
      avatar_initials: string;
      avatar_url: string | null;
      content: string;
      gif_url: string | null;
      likes: number;
      created_at: number;
    }>();

  let likedIds = new Set<string>();
  if (viewerId && USER_ID_REGEX.test(viewerId)) {
    const likesRes = await env.DB
      .prepare(
        `SELECT cl.comment_id
         FROM comment_likes cl
         INNER JOIN comments c ON c.id = cl.comment_id
         WHERE c.anime_id = ? AND cl.user_id = ?`
      )
      .bind(animeId, viewerId)
      .all<{ comment_id: string }>();
    likedIds = new Set(likesRes.results.map((r) => r.comment_id));
  }

  const now = Date.now();
  const repliesByParent = new Map<string, unknown[]>();
  for (const r of replyRes.results) {
    const list = repliesByParent.get(r.parent_comment_id) ?? [];
    list.push({
      id: r.id,
      userId: r.user_id,
      author: r.author,
      avatarInitials: r.avatar_initials,
      avatarUrl: r.avatar_url,
      content: r.content,
      gifUrl: r.gif_url,
      replyToAuthor: r.reply_to_author,
      timeAgo: formatTimeAgo(r.created_at, now),
      likes: r.likes,
      createdAtMs: r.created_at
    });
    repliesByParent.set(r.parent_comment_id, list);
  }

  const comments = topLevelRes.results.map((c) => ({
    id: c.id,
    userId: c.user_id,
    author: c.author,
    avatarInitials: c.avatar_initials,
    avatarUrl: c.avatar_url,
    content: c.content,
    gifUrl: c.gif_url,
    episodeTag: c.episode_tag,
    timeAgo: formatTimeAgo(c.created_at, now),
    likes: c.likes,
    createdAtMs: c.created_at,
    replies: repliesByParent.get(c.id) ?? []
  }));

  return json({
    animeId,
    totalCount: Math.max(stats?.total_comments ?? 0, comments.length),
    comments,
    likedCommentIds: Array.from(likedIds)
  });
}

async function handlePostComment(request: Request, env: Env, animeId: string): Promise<Response> {
  if (!ID_REGEX.test(animeId)) return errorJson("Invalid animeId");

  let body: Record<string, unknown>;
  try {
    body = (await request.json()) as Record<string, unknown>;
  } catch {
    return errorJson("Invalid JSON body");
  }

  const userId = sanitizeText(request.headers.get("x-user-id") ?? body.userId, 64);
  if (!USER_ID_REGEX.test(userId)) return errorJson("Invalid userId", 401);

  const author = sanitizeText(body.author, MAX_AUTHOR_LEN);
  if (!author || isReservedAuthorName(author)) {
    return errorJson("Please set a valid username (Admin, Owner, Mod, Demo, etc. are reserved).", 400);
  }
  const avatarUrl = validateMalAvatarUrl(body.avatarUrl);
  const content = sanitizeText(body.content, MAX_CONTENT_LEN);
  if (containsProfanity(content) || containsProfanity(author)) {
    return errorJson("Please keep chat respectful — profanity is not allowed.", 400);
  }
  const rawGifUrl = body.gifUrl;
  const gifUrl = validateSafeGifUrl(rawGifUrl);
  if (rawGifUrl != null && rawGifUrl !== "" && !gifUrl) {
    return errorJson("GIF blocked: only SFW GIFs from approved providers are allowed", 400);
  }
  if (!content && !gifUrl) {
    return errorJson("Comment cannot be empty");
  }

  const parentCommentId = sanitizeText(body.parentCommentId, 80) || null;
  const replyToAuthor = sanitizeText(body.replyToAuthor, MAX_AUTHOR_LEN) || null;
  const episodeTag = sanitizeText(body.episodeTag, 24) || null;

  const ip = request.headers.get("cf-connecting-ip") ?? "unknown";
  const allowed = await checkAndSetRateLimit(
    env.DB,
    `comment:${userId}:${ip}`,
    COMMENT_COOLDOWN_MS
  );
  if (!allowed) {
    return errorJson("Please wait a few seconds before posting again", 429);
  }

  if (parentCommentId) {
    const parentExists = await env.DB
      .prepare("SELECT id FROM comments WHERE id = ? AND anime_id = ? AND parent_comment_id IS NULL AND is_hidden = 0")
      .bind(parentCommentId, animeId)
      .first<{ id: string }>();
    if (!parentExists) return errorJson("Parent comment not found", 404);
  }

  const id = crypto.randomUUID();
  const now = Date.now();
  const initials = makeInitials(author);

  await env.DB.batch([
    env.DB.prepare(
      `INSERT INTO comments
       (id, anime_id, parent_comment_id, reply_to_author, user_id, author, avatar_initials, avatar_url, content, gif_url, episode_tag, likes, created_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?)`
    ).bind(id, animeId, parentCommentId, replyToAuthor, userId, author, initials, avatarUrl, content, gifUrl, episodeTag, now),
    env.DB.prepare(
      `INSERT INTO anime_stats (anime_id, total_comments, updated_at)
       VALUES (?, 1, ?)
       ON CONFLICT(anime_id) DO UPDATE SET total_comments = total_comments + 1, updated_at = excluded.updated_at`
    ).bind(animeId, now)
  ]);

  if (!parentCommentId) {
    await pruneAnimeComments(env.DB, animeId);
  }

  return json({
    id,
    userId,
    author,
    avatarInitials: initials,
    avatarUrl,
    content,
    gifUrl,
    episodeTag,
    replyToAuthor,
    parentCommentId,
    timeAgo: "Just now",
    likes: 0,
    createdAtMs: now,
    replies: []
  }, 201);
}

async function handleToggleLike(request: Request, env: Env, animeId: string, commentId: string): Promise<Response> {
  if (!ID_REGEX.test(animeId) || !ID_REGEX.test(commentId)) return errorJson("Invalid ID");
  const userId = sanitizeText(request.headers.get("x-user-id"), 64);
  if (!USER_ID_REGEX.test(userId)) return errorJson("Invalid userId", 401);

  const comment = await env.DB
    .prepare("SELECT id, likes FROM comments WHERE id = ? AND anime_id = ? AND is_hidden = 0")
    .bind(commentId, animeId)
    .first<{ id: string; likes: number }>();
  if (!comment) return errorJson("Comment not found", 404);

  const existing = await env.DB
    .prepare("SELECT comment_id FROM comment_likes WHERE comment_id = ? AND user_id = ?")
    .bind(commentId, userId)
    .first<{ comment_id: string }>();

  let liked: boolean;
  if (existing) {
    liked = false;
    await env.DB.batch([
      env.DB.prepare("DELETE FROM comment_likes WHERE comment_id = ? AND user_id = ?").bind(commentId, userId),
      env.DB.prepare("UPDATE comments SET likes = MAX(0, likes - 1) WHERE id = ?").bind(commentId)
    ]);
  } else {
    liked = true;
    await env.DB.batch([
      env.DB.prepare("INSERT OR IGNORE INTO comment_likes (comment_id, user_id, created_at) VALUES (?, ?, ?)").bind(commentId, userId, Date.now()),
      env.DB.prepare("UPDATE comments SET likes = likes + 1 WHERE id = ?").bind(commentId)
    ]);
  }

  const updated = await env.DB
    .prepare("SELECT likes FROM comments WHERE id = ?")
    .bind(commentId)
    .first<{ likes: number }>();

  return json({ commentId, liked, likes: updated?.likes ?? 0 });
}

async function handleDeleteComment(request: Request, env: Env, animeId: string, commentId: string): Promise<Response> {
  if (!ID_REGEX.test(animeId) || !ID_REGEX.test(commentId)) return errorJson("Invalid ID");
  const userId = sanitizeText(request.headers.get("x-user-id"), 64);
  if (!USER_ID_REGEX.test(userId)) return errorJson("Invalid userId", 401);

  const owner = await env.DB
    .prepare("SELECT id, parent_comment_id FROM comments WHERE id = ? AND anime_id = ? AND user_id = ?")
    .bind(commentId, animeId, userId)
    .first<{ id: string; parent_comment_id: string | null }>();
  if (!owner) {
    return errorJson("Comment not found or not owned by user", 403);
  }

  const deletedIds: string[] = [commentId];
  if (!owner.parent_comment_id) {
    const repliesRes = await env.DB
      .prepare("SELECT id FROM comments WHERE parent_comment_id = ? AND anime_id = ?")
      .bind(commentId, animeId)
      .all<{ id: string }>();
    for (const r of repliesRes.results ?? []) {
      deletedIds.push(r.id);
    }
    await env.DB.batch([
      env.DB.prepare("DELETE FROM comment_likes WHERE comment_id IN (SELECT id FROM comments WHERE id = ? OR parent_comment_id = ?)").bind(commentId, commentId),
      env.DB.prepare("DELETE FROM comment_reports WHERE comment_id IN (SELECT id FROM comments WHERE id = ? OR parent_comment_id = ?)").bind(commentId, commentId),
      env.DB.prepare("DELETE FROM comments WHERE parent_comment_id = ? AND anime_id = ?").bind(commentId, animeId),
      env.DB.prepare("DELETE FROM comments WHERE id = ? AND anime_id = ? AND user_id = ?").bind(commentId, animeId, userId)
    ]);
  } else {
    await env.DB.batch([
      env.DB.prepare("DELETE FROM comment_likes WHERE comment_id = ?").bind(commentId),
      env.DB.prepare("DELETE FROM comment_reports WHERE comment_id = ?").bind(commentId),
      env.DB.prepare("DELETE FROM comments WHERE id = ? AND anime_id = ? AND user_id = ?").bind(commentId, animeId, userId)
    ]);
  }

  return json({ deleted: true, commentId, deletedIds });
}

async function handleReportComment(request: Request, env: Env, animeId: string, commentId: string): Promise<Response> {
  if (!ID_REGEX.test(animeId) || !ID_REGEX.test(commentId)) return errorJson("Invalid ID");
  const userId = sanitizeText(request.headers.get("x-user-id"), 64);
  if (!USER_ID_REGEX.test(userId)) return errorJson("Invalid userId", 401);

  const exists = await env.DB
    .prepare("SELECT id FROM comments WHERE id = ? AND anime_id = ?")
    .bind(commentId, animeId)
    .first<{ id: string }>();
  if (!exists) return errorJson("Comment not found", 404);

  const ins = await env.DB
    .prepare("INSERT OR IGNORE INTO comment_reports (comment_id, user_id, created_at) VALUES (?, ?, ?)")
    .bind(commentId, userId, Date.now())
    .run();

  if (ins.meta.changes && ins.meta.changes > 0) {
    await env.DB
      .prepare(
        `UPDATE comments
         SET report_count = report_count + 1,
             is_hidden = CASE WHEN report_count + 1 >= ? THEN 1 ELSE is_hidden END
         WHERE id = ?`
      )
      .bind(AUTO_HIDE_REPORT_THRESHOLD, commentId)
      .run();
  }
  return json({ reported: true, commentId });
}

async function handleGetGifs(request: Request, env: Env): Promise<Response> {
  const url = new URL(request.url);
  const query = sanitizeText(url.searchParams.get("q"), 60).toLowerCase();
  const category = sanitizeText(url.searchParams.get("category"), 30).toLowerCase();

  if ((query && containsNsfwTerm(query)) || (category && containsNsfwTerm(category))) {
    return errorJson("NSFW GIF searches are blocked", 400);
  }

  // Optional KLIPY keyword search & trending if the owner configured KLIPY_API_KEY as a Worker secret
  if (env.KLIPY_API_KEY) {
    const endpoint = query ? "search" : "trending";
    const klipyUrl = new URL(`https://api.klipy.com/api/v1/${encodeURIComponent(env.KLIPY_API_KEY)}/gifs/${endpoint}`);
    if (query) klipyUrl.searchParams.set("q", query);
    klipyUrl.searchParams.set("per_page", "24");
    klipyUrl.searchParams.set("limit", "24");
    klipyUrl.searchParams.set("content_filter", "high");
    klipyUrl.searchParams.set("customer_id", "anilab");
    try {
      const resp = await fetch(klipyUrl.toString(), {
        headers: { Accept: "application/json", "User-Agent": "AniLab-Comments-Worker/1.0" }
      });
      if (resp.ok) {
        const payload = (await resp.json()) as {
          data?: { data?: Array<Record<string, unknown>> } | Array<Record<string, unknown>>;
          results?: Array<Record<string, unknown>>;
        };
        const rawList = Array.isArray(payload.data)
          ? payload.data
          : Array.isArray(payload.data?.data)
            ? payload.data.data
            : Array.isArray(payload.results)
              ? payload.results
              : [];
        const items = rawList
          .map((item) => {
            const title = sanitizeText(item.title ?? item.content_description, 80);
            if (containsNsfwTerm(title)) return null;
            const file = item.file as Record<string, Record<string, { url?: string }>> | undefined;
            const mediaFormats = item.media_formats as Record<string, { url?: string }> | undefined;
            const rawUrl =
              file?.sm?.gif?.url ??
              file?.xs?.gif?.url ??
              file?.md?.gif?.url ??
              file?.hd?.gif?.url ??
              file?.sm?.webp?.url ??
              mediaFormats?.tinygif?.url ??
              mediaFormats?.gif?.url ??
              mediaFormats?.nanogif?.url;
            const safeUrl = validateSafeGifUrl(rawUrl);
            if (!safeUrl) return null;
            return { url: safeUrl, label: title || query || "GIF", source: "klipy" };
          })
          .filter(Boolean);
        if (items.length > 0) {
          return json({ source: "klipy", keywordSearchEnabled: true, gifs: items });
        }
      }
    } catch {
      // Fall through to keyless SFW anime GIF providers
    }
  }

  // Keyless SFW anime GIF search (smart-maps keywords to nekos.best + otakugifs.xyz reactions)
  const SEARCH_ALIASES: Record<string, string> = {
    lol: "laugh", funny: "laugh", haha: "laugh", meme: "smug",
    sad: "cry", tear: "cry", hi: "wave", hello: "wave", hey: "wave",
    bye: "wave", love: "hug", cute: "pat", shy: "blush", angry: "mad",
    mad: "angry", wow: "surprised", shock: "shock", ok: "thumbsup",
    nice: "thumbsup", cool: "cool", good: "thumbsup", yes: "yes",
    no: "nope", nah: "nope", sleepy: "sleep", tired: "yawn",
    run: "run", panic: "panic", scary: "scared", party: "dance",
    yay: "celebrate", hype: "excited", cringe: "facepalm", idiot: "baka",
    thinking: "think", idk: "shrug", bravo: "clap", gg: "salute"
  };

  const mappedQuery = query
    .split(/\s+/)
    .map((w) => SEARCH_ALIASES[w] ?? w)
    .find((w) => SAFE_NEKOS_CATEGORIES.has(w) || SAFE_OTAKU_REACTIONS.has(w));
  const chosenCat = mappedQuery || (SAFE_NEKOS_CATEGORIES.has(category) || SAFE_OTAKU_REACTIONS.has(category) ? category : "laugh");
  const nekosCat = SAFE_NEKOS_CATEGORIES.has(chosenCat) ? chosenCat : "happy";
  const otakuCat = SAFE_OTAKU_REACTIONS.has(chosenCat) ? chosenCat : "smile";

  const gifs: Array<{ url: string; label: string; source: string }> = [];
  if (nekosCat) {
    const res = await fetch(`https://nekos.best/api/v2/${encodeURIComponent(nekosCat)}?amount=10`);
    if (res.ok) {
      const data = (await res.json()) as { results?: Array<{ url?: string; anime_name?: string }> };
      for (const r of data.results ?? []) {
        const safeUrl = validateSafeGifUrl(r.url);
        if (safeUrl) {
          gifs.push({
            url: safeUrl,
            label: sanitizeText(r.anime_name, 60) || nekosCat,
            source: "nekos.best"
          });
        }
      }
    }
  }

  if (otakuCat && gifs.length < 15) {
    const calls = Array.from({ length: 6 }, () =>
      fetch(`https://api.otakugifs.xyz/gif?reaction=${encodeURIComponent(otakuCat)}&format=gif`)
        .then((r) => (r.ok ? (r.json() as Promise<{ url?: string }>) : null))
        .catch(() => null)
    );
    const results = await Promise.all(calls);
    const seen = new Set(gifs.map((g) => g.url));
    for (const r of results) {
      const safeUrl = validateSafeGifUrl(r?.url);
      if (safeUrl && !seen.has(safeUrl)) {
        seen.add(safeUrl);
        gifs.push({ url: safeUrl, label: otakuCat, source: "otakugifs" });
      }
    }
  }

  return json({
    source: "keyless",
    keywordSearchEnabled: true,
    gifs
  });
}

/**
 * Durable Object using SQLite storage + WebSocket Hibernation API.
 * Idle connected users consume 0 compute duration; only actual messages count as requests.
 * Keeps the last 300 messages automatically.
 */
export class LiveChatRoom extends DurableObject<Env> {
  private lastPostByUser = new Map<string, number>();

  constructor(ctx: DurableObjectState, env: Env) {
    super(ctx, env);
    this.ctx.blockConcurrencyWhile(async () => {
      this.ctx.storage.sql.exec(`
        CREATE TABLE IF NOT EXISTS live_messages (
          id TEXT PRIMARY KEY,
          user_id TEXT NOT NULL,
          author TEXT NOT NULL,
          avatar_initials TEXT NOT NULL,
          avatar_url TEXT,
          content TEXT NOT NULL,
          gif_url TEXT,
          reply_to_id TEXT,
          reply_to_author TEXT,
          reply_to_preview TEXT,
          attached_anime_json TEXT,
          likes INTEGER NOT NULL DEFAULT 0,
          created_at INTEGER NOT NULL
        );
        CREATE INDEX IF NOT EXISTS idx_live_created ON live_messages(created_at DESC);
        CREATE TABLE IF NOT EXISTS live_likes (
          message_id TEXT NOT NULL,
          user_id TEXT NOT NULL,
          PRIMARY KEY (message_id, user_id)
        );
      `);
      try {
        this.ctx.storage.sql.exec("ALTER TABLE live_messages ADD COLUMN avatar_url TEXT");
      } catch {
        // Column already exists
      }
    });
  }

  private rowToDto(r: LiveMessageRow) {
    let attachedAnime: AttachedAnime | null = null;
    if (r.attached_anime_json) {
      try {
        attachedAnime = JSON.parse(r.attached_anime_json) as AttachedAnime;
      } catch {
        attachedAnime = null;
      }
    }
    return {
      id: r.id,
      userId: r.user_id,
      author: r.author,
      avatarInitials: r.avatar_initials,
      avatarUrl: r.avatar_url ?? null,
      content: r.content,
      gifUrl: r.gif_url,
      replyToId: r.reply_to_id,
      replyToAuthor: r.reply_to_author,
      replyToPreview: r.reply_to_preview,
      attachedAnime,
      likes: r.likes,
      createdAtMs: r.created_at,
      timeAgo: formatTimeAgo(r.created_at)
    };
  }

  private getRecentMessages(limit = 100) {
    const safeLimit = Math.min(Math.max(1, limit), MAX_LIVE_MESSAGES);
    const rows = this.ctx.storage.sql
      .exec<LiveMessageRow>(
        `SELECT * FROM live_messages ORDER BY created_at DESC LIMIT ?`,
        safeLimit
      )
      .toArray();
    return rows.map((r) => this.rowToDto(r));
  }

  private pruneOldMessages() {
    this.ctx.storage.sql.exec(
      `DELETE FROM live_messages
       WHERE id NOT IN (
         SELECT id FROM live_messages ORDER BY created_at DESC LIMIT ?
       )`,
      MAX_LIVE_MESSAGES
    );
    this.ctx.storage.sql.exec(
      `DELETE FROM live_likes
       WHERE message_id NOT IN (SELECT id FROM live_messages)`
    );
  }

  private broadcast(payload: unknown) {
    const serialized = JSON.stringify(payload);
    for (const ws of this.ctx.getWebSockets()) {
      try {
        ws.send(serialized);
      } catch {
        // Ignore broken sockets; runtime cleans them up
      }
    }
  }

  async fetch(request: Request): Promise<Response> {
    const url = new URL(request.url);
    if (request.headers.get("upgrade")?.toLowerCase() === "websocket") {
      const pair = new WebSocketPair();
      const [client, server] = Object.values(pair);
      this.ctx.acceptWebSocket(server);
      const history = this.getRecentMessages(100);
      server.send(JSON.stringify({ type: "history", messages: history, onlineCount: this.ctx.getWebSockets().length }));
      return new Response(null, { status: 101, webSocket: client });
    }

    if (request.method === "GET" && url.pathname.endsWith("/history")) {
      const limit = Number(url.searchParams.get("limit") ?? "100");
      return json({ messages: this.getRecentMessages(limit), onlineCount: this.ctx.getWebSockets().length });
    }

    return errorJson("Not found", 404);
  }

  async webSocketMessage(ws: WebSocket, message: string | ArrayBuffer) {
    if (typeof message !== "string" || message.length > 4000) {
      ws.send(JSON.stringify({ type: "error", message: "Message too large" }));
      return;
    }

    let data: Record<string, unknown>;
    try {
      data = JSON.parse(message) as Record<string, unknown>;
    } catch {
      ws.send(JSON.stringify({ type: "error", message: "Invalid JSON" }));
      return;
    }

    const type = sanitizeText(data.type, 20);
    if (type === "ping") {
      ws.send(JSON.stringify({ type: "pong", onlineCount: this.ctx.getWebSockets().length }));
      return;
    }

    const userId = sanitizeText(data.userId, 64);
    if (!USER_ID_REGEX.test(userId)) {
      ws.send(JSON.stringify({ type: "error", message: "Invalid userId" }));
      return;
    }

    if (type === "send") {
      const now = Date.now();
      const prev = this.lastPostByUser.get(userId) ?? 0;
      if (now - prev < LIVE_COOLDOWN_MS) {
        ws.send(JSON.stringify({ type: "error", message: "Sending too fast — please wait 2 seconds" }));
        return;
      }

      const author = sanitizeText(data.author, MAX_AUTHOR_LEN);
      if (!author || isReservedAuthorName(author)) {
        ws.send(JSON.stringify({ type: "error", message: "Please set a valid username (Admin, Owner, Mod, Demo, etc. are reserved)." }));
        return;
      }
      const avatarUrl = validateMalAvatarUrl(data.avatarUrl);
      const content = sanitizeText(data.content, MAX_CONTENT_LEN);
      if (containsProfanity(content) || containsProfanity(author)) {
        ws.send(JSON.stringify({ type: "error", message: "Please keep chat respectful — profanity is not allowed." }));
        return;
      }
      const rawGif = data.gifUrl;
      const gifUrl = validateSafeGifUrl(rawGif);
      if (rawGif != null && rawGif !== "" && !gifUrl) {
        ws.send(JSON.stringify({ type: "error", message: "GIF blocked: only SFW approved GIFs are allowed" }));
        return;
      }
      if (!content && !gifUrl) {
        ws.send(JSON.stringify({ type: "error", message: "Message cannot be empty" }));
        return;
      }

      const replyToId = sanitizeText(data.replyToId, 80) || null;
      const replyToAuthor = sanitizeText(data.replyToAuthor, MAX_AUTHOR_LEN) || null;
      const replyToPreview = sanitizeText(data.replyToPreview, 90) || null;
      const attachedAnime = validateAttachedAnime(data.attachedAnime);
      const id = crypto.randomUUID();
      const initials = makeInitials(author);

      this.lastPostByUser.set(userId, now);
      this.ctx.storage.sql.exec(
        `INSERT INTO live_messages
         (id, user_id, author, avatar_initials, avatar_url, content, gif_url, reply_to_id, reply_to_author, reply_to_preview, attached_anime_json, likes, created_at)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?)`,
        id, userId, author, initials, avatarUrl, content, gifUrl, replyToId, replyToAuthor, replyToPreview,
        attachedAnime ? JSON.stringify(attachedAnime) : null, now
      );
      this.pruneOldMessages();

      const dto = {
        id,
        userId,
        author,
        avatarInitials: initials,
        avatarUrl,
        content,
        gifUrl,
        replyToId,
        replyToAuthor,
        replyToPreview,
        attachedAnime,
        likes: 0,
        createdAtMs: now,
        timeAgo: "Just now"
      };
      this.broadcast({ type: "message", message: dto, onlineCount: this.ctx.getWebSockets().length });
      return;
    }

    if (type === "like") {
      const msgId = sanitizeText(data.messageId, 80);
      if (!ID_REGEX.test(msgId)) return;
      const existing = this.ctx.storage.sql
        .exec<{ message_id: string }>(
          "SELECT message_id FROM live_likes WHERE message_id = ? AND user_id = ?",
          msgId, userId
        )
        .toArray();
      if (existing.length > 0) {
        this.ctx.storage.sql.exec("DELETE FROM live_likes WHERE message_id = ? AND user_id = ?", msgId, userId);
        this.ctx.storage.sql.exec("UPDATE live_messages SET likes = MAX(0, likes - 1) WHERE id = ?", msgId);
      } else {
        this.ctx.storage.sql.exec("INSERT OR IGNORE INTO live_likes (message_id, user_id) VALUES (?, ?)", msgId, userId);
        this.ctx.storage.sql.exec("UPDATE live_messages SET likes = likes + 1 WHERE id = ?", msgId);
      }
      const updated = this.ctx.storage.sql
        .exec<{ likes: number }>("SELECT likes FROM live_messages WHERE id = ?", msgId)
        .toArray()[0];
      if (updated) {
        this.broadcast({ type: "like", messageId: msgId, likes: updated.likes });
      }
      return;
    }

    if (type === "delete") {
      const msgId = sanitizeText(data.messageId, 80);
      if (!ID_REGEX.test(msgId)) return;
      const target = this.ctx.storage.sql
        .exec<{ id: string }>("SELECT id FROM live_messages WHERE id = ? AND user_id = ?", msgId, userId)
        .toArray();
      if (target.length > 0) {
        // Cascade collect all descendant reply IDs
        const toDelete = new Set<string>([msgId]);
        const queue: string[] = [msgId];
        while (queue.length > 0) {
          const parentId = queue.shift()!;
          const children = this.ctx.storage.sql
            .exec<{ id: string }>("SELECT id FROM live_messages WHERE reply_to_id = ?", parentId)
            .toArray();
          for (const child of children) {
            if (!toDelete.has(child.id)) {
              toDelete.add(child.id);
              queue.push(child.id);
            }
          }
        }
        const deletedIds = Array.from(toDelete);
        for (const id of deletedIds) {
          this.ctx.storage.sql.exec("DELETE FROM live_messages WHERE id = ?", id);
          this.ctx.storage.sql.exec("DELETE FROM live_likes WHERE message_id = ?", id);
        }
        this.broadcast({ type: "delete", messageId: msgId, deletedIds });
      }
    }
  }
}

let d1SchemaReady = false;

async function ensureD1Schema(db: D1Database): Promise<void> {
  if (d1SchemaReady) return;
  await db.batch([
    db.prepare(`
      CREATE TABLE IF NOT EXISTS anime_stats (
        anime_id TEXT PRIMARY KEY,
        total_comments INTEGER NOT NULL DEFAULT 0,
        updated_at INTEGER NOT NULL
      )
    `),
    db.prepare(`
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
        created_at INTEGER NOT NULL
      )
    `),
    db.prepare(`
      CREATE INDEX IF NOT EXISTS idx_comments_anime_parent_created
        ON comments(anime_id, parent_comment_id, is_hidden, created_at DESC)
    `),
    db.prepare(`
      CREATE INDEX IF NOT EXISTS idx_comments_anime_likes
        ON comments(anime_id, parent_comment_id, likes DESC, created_at DESC)
    `),
    db.prepare(`
      CREATE INDEX IF NOT EXISTS idx_comments_parent_created
        ON comments(parent_comment_id, created_at ASC)
    `),
    db.prepare(`
      CREATE TABLE IF NOT EXISTS comment_likes (
        comment_id TEXT NOT NULL,
        user_id TEXT NOT NULL,
        created_at INTEGER NOT NULL,
        PRIMARY KEY (comment_id, user_id)
      )
    `),
    db.prepare(`
      CREATE TABLE IF NOT EXISTS comment_reports (
        comment_id TEXT NOT NULL,
        user_id TEXT NOT NULL,
        created_at INTEGER NOT NULL,
        PRIMARY KEY (comment_id, user_id)
      )
    `),
    db.prepare(`
      CREATE TABLE IF NOT EXISTS rate_limits (
        bucket_key TEXT PRIMARY KEY,
        last_post_at INTEGER NOT NULL
      )
    `)
  ]);
  // Migrate older databases created before avatar_url was added
  try {
    await db.prepare("ALTER TABLE comments ADD COLUMN avatar_url TEXT").run();
  } catch {
    // Column already exists
  }
  d1SchemaReady = true;
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: JSON_HEADERS });
    }

    try {
      const url = new URL(request.url);
      const path = url.pathname;

      if (path === "/health" || path === "/") {
        return json({
          ok: true,
          service: "anilab-comments-worker",
          keywordSearchEnabled: Boolean(env.KLIPY_API_KEY)
        });
      }

      // Live global WebSocket chat
      if (path === "/ws/live" || path === "/api/live/history") {
        const id = env.LIVE_CHAT_ROOM.idFromName("global-live-chat");
        const stub = env.LIVE_CHAT_ROOM.get(id);
        return stub.fetch(request);
      }

      // SFW GIF proxy (keyless nekos.best + otakugifs.xyz, optional KLIPY keyword search)
      if (path === "/api/gifs" && request.method === "GET") {
        return handleGetGifs(request, env);
      }

      // Anime-specific comments CRUD (auto-initializes D1 schema if missing)
      if (path.startsWith("/api/comments/")) {
        await ensureD1Schema(env.DB);
      }

      const commentMatch = path.match(/^\/api\/comments\/([^/]+)$/);
      if (commentMatch) {
        const animeId = decodeURIComponent(commentMatch[1]);
        if (request.method === "GET") {
          const viewerId = url.searchParams.get("viewerId") ?? request.headers.get("x-user-id");
          return await handleGetComments(env, animeId, viewerId);
        }
        if (request.method === "POST") {
          return await handlePostComment(request, env, animeId);
        }
      }

      const likeMatch = path.match(/^\/api\/comments\/([^/]+)\/([^/]+)\/like$/);
      if (likeMatch && request.method === "POST") {
        return await handleToggleLike(request, env, decodeURIComponent(likeMatch[1]), decodeURIComponent(likeMatch[2]));
      }

      const reportMatch = path.match(/^\/api\/comments\/([^/]+)\/([^/]+)\/report$/);
      if (reportMatch && request.method === "POST") {
        return await handleReportComment(request, env, decodeURIComponent(reportMatch[1]), decodeURIComponent(reportMatch[2]));
      }

      const deleteMatch = path.match(/^\/api\/comments\/([^/]+)\/([^/]+)$/);
      if (deleteMatch && request.method === "DELETE") {
        return await handleDeleteComment(request, env, decodeURIComponent(deleteMatch[1]), decodeURIComponent(deleteMatch[2]));
      }

      return errorJson("Route not found", 404);
    } catch (err) {
      const message = err instanceof Error ? err.message : "Internal server error";
      return errorJson(`Comments service error: ${message}`, 500);
    }
  }
};
