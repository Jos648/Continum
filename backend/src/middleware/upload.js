import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import multer from 'multer';
import { config } from '../config/env.js';
import { AppError } from '../utils/errors.js';

const ALLOWED_EXTENSIONS = new Set(['.pdf', '.json', '.txt', '.md', '.markdown', '.html', '.htm']);

const ALLOWED_MIME_BY_EXT = {
  '.pdf': new Set(['application/pdf', 'application/x-pdf', 'application/octet-stream']),
  '.json': new Set(['application/json', 'text/json', 'text/plain', 'application/octet-stream']),
  '.txt': new Set(['text/plain', 'application/octet-stream']),
  '.md': new Set(['text/markdown', 'text/x-markdown', 'text/plain', 'application/octet-stream']),
  '.markdown': new Set(['text/markdown', 'text/x-markdown', 'text/plain', 'application/octet-stream']),
  '.html': new Set(['text/html', 'application/xhtml+xml', 'text/plain', 'application/octet-stream']),
  '.htm': new Set(['text/html', 'application/xhtml+xml', 'text/plain', 'application/octet-stream']),
};

fs.mkdirSync(config.uploadDir, { recursive: true });

const storage = multer.diskStorage({
  destination: (_req, _file, cb) => {
    try {
      fs.mkdirSync(config.uploadDir, { recursive: true });
      cb(null, config.uploadDir);
    } catch (err) {
      cb(err);
    }
  },
  filename: (_req, file, cb) => {
    const ext = path.extname(file.originalname || '').toLowerCase();
    const safeExt = ALLOWED_EXTENSIONS.has(ext) ? ext : '.bin';
    // Always generate a random UUID filename to eliminate path traversal risks
    cb(null, `${crypto.randomUUID()}${safeExt}`);
  },
});

function fileFilter(_req, file, cb) {
  const originalName = path.basename(String(file.originalname || ''));
  const ext = path.extname(originalName).toLowerCase();
  const mime = String(file.mimetype || '').toLowerCase().split(';')[0].trim();

  if (!ALLOWED_EXTENSIONS.has(ext)) {
    return cb(new AppError(400, `Unsupported file type: ${originalName}. Allowed: PDF, JSON, TXT, MD, Markdown, HTML.`, 'UNSUPPORTED_FILE'));
  }

  const allowedMimes = ALLOWED_MIME_BY_EXT[ext];
  if (mime && allowedMimes && !allowedMimes.has(mime)) {
    return cb(new AppError(400, `Invalid MIME type (${mime}) for file ${originalName}.`, 'INVALID_MIME_TYPE'));
  }

  cb(null, true);
}

export const uploadConversations = multer({
  storage,
  fileFilter,
  limits: {
    fileSize: config.maxUploadBytes,
    files: config.maxFilesPerImport,
  },
});

export function isPathInsideDir(targetPath, baseDir) {
  const resolvedTarget = path.resolve(targetPath);
  const resolvedBase = path.resolve(baseDir);
  return resolvedTarget.startsWith(resolvedBase + path.sep);
}

export async function cleanupUploadedFiles(files) {
  if (!Array.isArray(files) || files.length === 0) return;
  await Promise.all(
    files.map(async (file) => {
      if (!file?.path) return;
      if (!isPathInsideDir(file.path, config.uploadDir)) return;
      try {
        await fs.promises.unlink(file.path);
      } catch {
        // Ignore if already removed
      }
    })
  );
}
