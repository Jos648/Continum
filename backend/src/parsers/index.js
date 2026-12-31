import crypto from 'node:crypto';
import fs from 'node:fs/promises';
import path from 'node:path';
import { PDFParse } from 'pdf-parse';
import { AppError } from '../utils/errors.js';
import {
  detectSourceTool,
  extractCodeBlocksFromMessages,
  extractLinksFromMessages,
  formatFileNameToTitle,
  normalizeRole,
} from '../utils/extractors.js';

function decodeHtmlEntities(str) {
  return String(str || '')
    .replace(/&nbsp;/gi, ' ')
    .replace(/&amp;/gi, '&')
    .replace(/&lt;/gi, '<')
    .replace(/&gt;/gi, '>')
    .replace(/&quot;/gi, '"')
    .replace(/&#39;/gi, "'")
    .replace(/&#(\d+);/g, (_, code) => {
      const n = Number.parseInt(code, 10);
      return Number.isFinite(n) ? String.fromCharCode(n) : '';
    });
}

export function parsePlainTextConversation(text) {
  const normalized = String(text || '').replace(/\r\n/g, '\n').trim();
  if (!normalized) return [];

  const roleHeaderRegex =
    /^(?:#{1,4}\s*)?(?:\*\*)?(User|Human|Assistant|AI|ChatGPT|Claude|Gemini|System|Developer|Model|Me|Prompt|Response)(?:\*\*)?\s*:\s*/gim;

  const matches = [...normalized.matchAll(roleHeaderRegex)];
  if (matches.length === 0) {
    return [
      {
        message_index: 1,
        role: 'unknown',
        content: normalized,
        timestamp_raw: null,
      },
    ];
  }

  const messages = [];
  if (matches[0].index > 0) {
    const preface = normalized.slice(0, matches[0].index).trim();
    if (preface) {
      messages.push({
        message_index: 1,
        role: 'unknown',
        content: preface,
        timestamp_raw: null,
      });
    }
  }

  for (let i = 0; i < matches.length; i += 1) {
    const current = matches[i];
    const start = current.index + current[0].length;
    const end = i + 1 < matches.length ? matches[i + 1].index : normalized.length;
    const content = normalized.slice(start, end).trim();
    if (!content) continue;
    messages.push({
      message_index: messages.length + 1,
      role: normalizeRole(current[1]),
      content,
      timestamp_raw: null,
    });
  }

  return messages;
}

function extractTextFromContentField(content) {
  if (typeof content === 'string') return content.trim();
  if (Array.isArray(content)) {
    return content
      .map((part) => {
        if (typeof part === 'string') return part;
        if (part && typeof part === 'object') {
          if (typeof part.text === 'string') return part.text;
          if (typeof part.content === 'string') return part.content;
        }
        return '';
      })
      .filter(Boolean)
      .join('\n')
      .trim();
  }
  if (content && typeof content === 'object') {
    if (Array.isArray(content.parts)) return extractTextFromContentField(content.parts);
    if (typeof content.text === 'string') return content.text.trim();
  }
  return '';
}

function parseChatGptMapping(mapping) {
  const nodes = Object.values(mapping).filter(
    (node) => node && typeof node === 'object' && node.message && typeof node.message === 'object'
  );
  nodes.sort((a, b) => (a.message.create_time || 0) - (b.message.create_time || 0));

  const messages = [];
  for (const node of nodes) {
    const m = node.message;
    const text = extractTextFromContentField(m.content);
    if (!text) continue;
    messages.push({
      message_index: messages.length + 1,
      role: normalizeRole(m.author?.role),
      content: text,
      timestamp_raw: m.create_time ? new Date(m.create_time * 1000).toISOString() : null,
    });
  }
  return messages;
}

export function parseJsonConversation(rawText) {
  let parsed;
  try {
    parsed = JSON.parse(rawText);
  } catch {
    throw new AppError(400, 'Invalid JSON file format.', 'INVALID_JSON');
  }

  let title = null;
  let messages = [];

  if (Array.isArray(parsed)) {
    const looksLikeMessages = parsed.some(
      (item) => item && typeof item === 'object' && ('role' in item || 'sender' in item || 'author' in item)
    );
    if (looksLikeMessages) {
      messages = parsed
        .map((item, idx) => {
          const content = extractTextFromContentField(item.content ?? item.text ?? item.message ?? item.parts);
          if (!content) return null;
          return {
            message_index: idx + 1,
            role: normalizeRole(item.role ?? item.sender ?? item.author?.role ?? item.author),
            content,
            timestamp_raw: item.created_at || item.timestamp || null,
          };
        })
        .filter(Boolean);
    } else if (parsed.length > 0 && parsed[0]?.mapping) {
      // Array of ChatGPT export conversations
      title = parsed[0].title || null;
      for (const conv of parsed) {
        if (conv && conv.mapping) {
          messages.push(...parseChatGptMapping(conv.mapping));
        }
      }
      messages = messages.map((m, idx) => ({ ...m, message_index: idx + 1 }));
    }
  } else if (parsed && typeof parsed === 'object') {
    title = parsed.title || parsed.name || null;

    if (parsed.mapping && typeof parsed.mapping === 'object') {
      messages = parseChatGptMapping(parsed.mapping);
    } else if (Array.isArray(parsed.chat_messages)) {
      messages = parsed.chat_messages
        .map((item, idx) => {
          const content = extractTextFromContentField(item.text ?? item.content);
          if (!content) return null;
          return {
            message_index: idx + 1,
            role: normalizeRole(item.sender ?? item.role),
            content,
            timestamp_raw: item.created_at || null,
          };
        })
        .filter(Boolean);
    } else if (Array.isArray(parsed.messages)) {
      messages = parsed.messages
        .map((item, idx) => {
          const content = extractTextFromContentField(item.content ?? item.text ?? item.parts);
          if (!content) return null;
          return {
            message_index: idx + 1,
            role: normalizeRole(item.role ?? item.sender ?? item.author?.role ?? item.author),
            content,
            timestamp_raw: item.timestamp || item.created_at || null,
          };
        })
        .filter(Boolean);
    }
  }

  if (messages.length === 0) {
    const serialized = JSON.stringify(parsed, null, 2);
    if (!serialized || serialized === '{}' || serialized === '[]') {
      throw new AppError(400, 'JSON file does not contain any readable content.', 'EMPTY_CONTENT');
    }
    messages = [{ message_index: 1, role: 'unknown', content: serialized, timestamp_raw: null }];
  }

  return { title, messages };
}

export function parseHtmlConversation(rawHtml) {
  const html = String(rawHtml || '');
  const titleMatch = html.match(/<title[^>]*>([\s\S]*?)<\/title>/i);
  const title = titleMatch ? decodeHtmlEntities(titleMatch[1]).replace(/\s+/g, ' ').trim() : null;

  // Strip executable and non-content elements safely without DOM execution
  let cleaned = html
    .replace(/<script\b[^>]*>[\s\S]*?<\/script>/gi, '\n')
    .replace(/<style\b[^>]*>[\s\S]*?<\/style>/gi, '\n')
    .replace(/<noscript\b[^>]*>[\s\S]*?<\/noscript>/gi, '\n')
    .replace(/<!--[\s\S]*?-->/g, '\n');

  // Preserve anchor href URLs alongside anchor text
  cleaned = cleaned.replace(/<a\b[^>]*href=["'](https?:\/\/[^"']+)["'][^>]*>([\s\S]*?)<\/a>/gi, (_, url, label) => {
    const cleanLabel = label.replace(/<[^>]+>/g, '').trim();
    return cleanLabel && cleanLabel !== url ? `${cleanLabel} (${url})` : url;
  });

  // Preserve code blocks as markdown fences
  cleaned = cleaned.replace(/<pre\b[^>]*>\s*<code(?:\s+class=["'][^"']*language-([a-zA-Z0-9_+#.-]+)[^"']*["'])?[^>]*>([\s\S]*?)<\/code>\s*<\/pre>/gi, (_, lang, code) => {
    return `\n\`\`\`${lang || ''}\n${decodeHtmlEntities(code)}\n\`\`\`\n`;
  });

  // Add newlines at block boundaries
  cleaned = cleaned
    .replace(/<\/?(?:p|div|section|article|br|li|tr|h[1-6]|header|footer|blockquote)[^>]*>/gi, '\n')
    .replace(/<[^>]+>/g, '');

  const text = decodeHtmlEntities(cleaned)
    .split('\n')
    .map((line) => line.replace(/[ \t]+/g, ' ').trimEnd())
    .join('\n')
    .replace(/\n{3,}/g, '\n\n')
    .trim();

  if (!text) {
    throw new AppError(400, 'HTML file does not contain readable text.', 'EMPTY_CONTENT');
  }

  return {
    title,
    messages: parsePlainTextConversation(text),
  };
}

export async function parsePdfBuffer(buffer) {
  let parser;
  try {
    parser = new PDFParse({ data: buffer });
    const result = await parser.getText();
    const text = String(result?.text || '').trim();
    if (!text) {
      throw new AppError(400, 'PDF contains no extractable text (it may be scanned or image-only).', 'EMPTY_PDF');
    }
    return {
      title: null,
      messages: parsePlainTextConversation(text),
      rawText: text,
    };
  } catch (err) {
    if (err instanceof AppError) throw err;
    throw new AppError(400, 'Unable to read PDF file. Ensure it is a valid, unencrypted PDF.', 'INVALID_PDF');
  } finally {
    if (parser && typeof parser.destroy === 'function') {
      await parser.destroy().catch(() => {});
    }
  }
}

export async function parseUploadedFile({ filePath, originalName, mimeType, fileSize }) {
  const ext = path.extname(originalName || '').toLowerCase();
  const buffer = await fs.readFile(filePath);
  const sha256 = crypto.createHash('sha256').update(buffer).digest('hex');

  let parsed = { title: null, messages: [] };
  let rawText = '';

  if (ext === '.pdf') {
    const pdfRes = await parsePdfBuffer(buffer);
    parsed = { title: pdfRes.title, messages: pdfRes.messages };
    rawText = pdfRes.rawText;
  } else if (ext === '.json') {
    rawText = buffer.toString('utf8');
    parsed = parseJsonConversation(rawText);
  } else if (ext === '.html' || ext === '.htm') {
    rawText = buffer.toString('utf8');
    parsed = parseHtmlConversation(rawText);
  } else if (ext === '.txt' || ext === '.md' || ext === '.markdown') {
    rawText = buffer.toString('utf8').trim();
    if (!rawText) {
      throw new AppError(400, 'Text file is empty.', 'EMPTY_CONTENT');
    }
    parsed = { title: null, messages: parsePlainTextConversation(rawText) };
  } else {
    throw new AppError(400, `Unsupported file extension: ${ext || 'unknown'}`, 'UNSUPPORTED_FILE');
  }

  const normalizedMessages = parsed.messages.map((m, idx) => ({
    message_index: idx + 1,
    role: m.role || 'unknown',
    content: String(m.content || '').trim(),
    timestamp_raw: m.timestamp_raw || null,
  })).filter((m) => m.content.length > 0);

  if (normalizedMessages.length === 0) {
    throw new AppError(400, 'No readable messages were found in the uploaded file.', 'EMPTY_CONTENT');
  }

  const combinedText = normalizedMessages.map((m) => `[#${m.message_index} ${m.role}]: ${m.content}`).join('\n\n');
  const extractedLinks = extractLinksFromMessages(normalizedMessages);
  const extractedCodeBlocks = extractCodeBlocksFromMessages(normalizedMessages);
  const sourceTool = detectSourceTool(rawText, originalName);

  return {
    title: parsed.title || formatFileNameToTitle(originalName),
    sourceTool,
    sourceFilename: path.basename(originalName || 'conversation'),
    mimeType: mimeType || 'application/octet-stream',
    fileSize: fileSize || buffer.length,
    rawCharCount: combinedText.length,
    sha256,
    messages: normalizedMessages,
    preview: combinedText.slice(0, 600),
    extractedLinks,
    extractedCodeBlocks,
  };
}
