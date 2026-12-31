export class AppError extends Error {
  constructor(statusCode, message, code = 'APP_ERROR', details = undefined) {
    super(message);
    this.name = 'AppError';
    this.statusCode = statusCode;
    this.code = code;
    this.details = details;
  }
}

export function redactSecrets(input) {
  const text = typeof input === 'string' ? input : String(input ?? '');
  return text
    .replace(/Bearer\s+[A-Za-z0-9._\-+/=]+/gi, 'Bearer [REDACTED]')
    .replace(/sk-or-v1-[A-Za-z0-9._-]+/gi, '[REDACTED_KEY]')
    .replace(/sk-[A-Za-z0-9._-]{12,}/g, '[REDACTED_KEY]')
    .replace(/AIza[0-9A-Za-z\-_]{20,}/g, '[REDACTED_KEY]')
    .replace(/(api[_-]?key["']?\s*[:=]\s*["']?)[^\s"',}]+/gi, '$1[REDACTED]');
}

export function safeLogError(context, err) {
  const message = redactSecrets(err?.message || err);
  console.error(`[${context}] ${message}`);
}
