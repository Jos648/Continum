/**
 * Pure deterministic extractors for Project Memory.
 * All functions are side-effect free and safe on untrusted input.
 */

const URL_REGEX = /https?:\/\/[^\s<>"'`)\]]+/gi;
const FENCED_CODE_REGEX = /```([a-zA-Z0-9_+#.-]*)\s*\r?\n([\s\S]*?)```/g;

const LINK_CATEGORIES = [
  { category: 'Documentation', pattern: /docs\.|developer\.mozilla|mdn|readme|wiki|spec|guide|manual/i },
  { category: 'Repository', pattern: /github\.com|gitlab\.com|bitbucket\.org|npmjs\.com|pypi\.org/i },
  { category: 'Design', pattern: /figma\.com|dribbble\.com|behance\.net|miro\.com/i },
  { category: 'API / Service', pattern: /api\.|openrouter\.ai|openai\.com|anthropic\.com|cloud\.google|vercel\.com|supabase/i },
  { category: 'Video / Media', pattern: /youtube\.com|youtu\.be|vimeo\.com|loom\.com/i },
];

export function normalizeRole(rawRole) {
  const value = String(rawRole || '').trim().toLowerCase();
  if (!value) return 'unknown';
  if (['user', 'human', 'prompt', 'me', 'developer', 'author'].includes(value)) return 'user';
  if (['assistant', 'ai', 'bot', 'model', 'chatgpt', 'claude', 'gemini', 'gpt', 'response'].includes(value)) {
    return 'assistant';
  }
  if (['system', 'instruction', 'instructions'].includes(value)) return 'system';
  if (['tool', 'function'].includes(value)) return 'tool';
  return 'unknown';
}

export function sanitizeHttpUrl(rawUrl) {
  if (!rawUrl || typeof rawUrl !== 'string') return null;
  const cleaned = rawUrl.trim().replace(/[.,;:!?)]+$/, '');
  try {
    const parsed = new URL(cleaned);
    if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') return null;
    if (!parsed.hostname || !parsed.hostname.includes('.')) return null;
    return parsed.toString();
  } catch {
    return null;
  }
}

export function categorizeLink(url) {
  for (const rule of LINK_CATEGORIES) {
    if (rule.pattern.test(url)) return rule.category;
  }
  return 'Reference';
}

export function extractLinksFromMessages(messages) {
  const seen = new Set();
  const links = [];

  for (const msg of messages) {
    const text = String(msg.content || '');
    const matches = text.match(URL_REGEX) || [];
    for (const raw of matches) {
      const url = sanitizeHttpUrl(raw);
      if (!url || seen.has(url)) continue;
      seen.add(url);
      let domain = '';
      try {
        domain = new URL(url).hostname;
      } catch {
        continue;
      }
      links.push({
        title: domain,
        url,
        domain,
        category: categorizeLink(url),
        source_message_index: msg.message_index,
        note: 'Not read, access not checked',
      });
    }
  }
  return links;
}

export function inferFilePathFromCode(snippet) {
  const firstLine = String(snippet || '').trim().split(/\r?\n/)[0] || '';
  const commentMatch = firstLine.match(/^(?:\/\/|#|\/\*|<!--)\s*([A-Za-z0-9_./-]+\.[A-Za-z0-9]{1,8})\b/);
  if (commentMatch) return commentMatch[1];
  return null;
}

export function inferCodeTitle(snippet, language) {
  const text = String(snippet || '').trim();
  const filePath = inferFilePathFromCode(text);
  const fnMatch = text.match(
    /(?:export\s+)?(?:async\s+)?(?:function|class|const|let|def|interface|type)\s+([A-Za-z_][A-Za-z0-9_]*)/
  );
  if (filePath && fnMatch) return `${filePath} -> ${fnMatch[1]}`;
  if (filePath) return filePath;
  if (fnMatch) return fnMatch[1];
  return language ? `${language} snippet` : 'Code snippet';
}

export function extractCodeBlocksFromMessages(messages) {
  const seen = new Set();
  const blocks = [];

  for (const msg of messages) {
    const text = String(msg.content || '');
    FENCED_CODE_REGEX.lastIndex = 0;
    let match;
    while ((match = FENCED_CODE_REGEX.exec(text)) !== null) {
      const language = (match[1] || 'text').trim().toLowerCase() || 'text';
      const snippet = (match[2] || '').trim();
      if (!snippet || snippet.length < 4) continue;
      const key = `${language}:${snippet.slice(0, 120)}`;
      if (seen.has(key)) continue;
      seen.add(key);

      blocks.push({
        title: inferCodeTitle(snippet, language),
        language,
        file_path: inferFilePathFromCode(snippet),
        snippet: snippet.length > 4000 ? `${snippet.slice(0, 4000)}\n... [truncated]` : snippet,
        source_message_index: msg.message_index,
      });
    }
  }
  return blocks;
}

export function detectSourceTool(rawText, fileName = '') {
  const sample = `${fileName}\n${String(rawText || '').slice(0, 3000)}`.toLowerCase();
  if (sample.includes('chatgpt') || sample.includes('openai') || sample.includes('"mapping"')) return 'ChatGPT';
  if (sample.includes('claude') || sample.includes('anthropic') || sample.includes('"chat_messages"')) return 'Claude';
  if (sample.includes('gemini') || sample.includes('google ai')) return 'Gemini';
  return 'Other AI';
}

export function chunkMessages(messages, maxChars = 18000, overlapMessages = 2) {
  if (!Array.isArray(messages) || messages.length === 0) return [];
  const safeMax = Math.max(2000, maxChars);
  const safeOverlap = Math.max(0, Math.min(overlapMessages, 4));
  const chunks = [];

  let cursor = 0;
  while (cursor < messages.length) {
    const start = cursor;
    const chunk = [];
    let chars = 0;

    while (cursor < messages.length) {
      const msg = messages[cursor];
      const formatted = `[#${msg.message_index} ${msg.role}]: ${msg.content}\n`;
      if (chunk.length > 0 && chars + formatted.length > safeMax) {
        break;
      }
      chunk.push(msg);
      chars += formatted.length;
      cursor += 1;

      if (formatted.length > safeMax && chunk.length === 1) {
        // Keep oversized single messages intact rather than dropping them; split metadata notes start/end
        break;
      }
    }

    chunks.push({
      chunkIndex: chunks.length,
      startMessageIndex: chunk[0].message_index,
      endMessageIndex: chunk[chunk.length - 1].message_index,
      messages: chunk,
      text: chunk.map((m) => `[#${m.message_index} ${m.role}]: ${m.content}`).join('\n\n'),
    });

    if (cursor < messages.length && safeOverlap > 0 && chunk.length > safeOverlap) {
      const rewind = cursor - safeOverlap;
      if (rewind > start) {
        cursor = rewind;
      }
    }
  }

  return chunks;
}

export function calculateProjectProgress(completedCount, pendingCount) {
  const done = Math.max(0, Number(completedCount) || 0);
  const pending = Math.max(0, Number(pendingCount) || 0);
  const total = done + pending;
  if (total === 0) return 0;
  return Math.round((done / total) * 100);
}

export function formatFileNameToTitle(fileName) {
  const base = String(fileName || 'Imported Conversation')
    .replace(/\.[^.]+$/, '')
    .replace(/[_-]+/g, ' ')
    .trim();
  return base.slice(0, 80) || 'Imported Conversation';
}

export function deduplicateStrings(items) {
  const seen = new Set();
  const out = [];
  for (const raw of items || []) {
    const val = String(raw || '').trim();
    if (!val) continue;
    const key = val.toLowerCase();
    if (seen.has(key)) continue;
    seen.add(key);
    out.push(val);
  }
  return out;
}
