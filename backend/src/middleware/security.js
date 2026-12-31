import { config } from '../config/env.js';
import { AppError, redactSecrets, safeLogError } from '../utils/errors.js';

/**
 * Auth-ready owner middleware.
 * In this private single-user prototype, all queries remain scoped to defaultOwnerId.
 * Replace this middleware with verified session/JWT extraction before multi-user deployment.
 */
export function attachOwnerContext(req, _res, next) {
  req.ownerId = config.defaultOwnerId;
  req.authMode = config.authMode;
  next();
}

export function validate(schema, source = 'body') {
  return (req, _res, next) => {
    const result = schema.safeParse(req[source]);
    if (!result.success) {
      return next(
        new AppError(
          400,
          result.error.issues.map((i) => `${i.path.join('.') || 'input'}: ${i.message}`).join('; '),
          'VALIDATION_ERROR',
          result.error.issues
        )
      );
    }
    req[source] = result.data;
    next();
  };
}

export function asyncHandler(fn) {
  return (req, res, next) => {
    Promise.resolve(fn(req, res, next)).catch(next);
  };
}

export function notFoundHandler(req, res) {
  res.status(404).json({
    error: `Endpoint not found: ${req.method} ${req.originalUrl}`,
    code: 'NOT_FOUND',
  });
}

export function errorHandler(err, _req, res, _next) {
  if (err?.code === 'LIMIT_FILE_SIZE') {
    return res.status(413).json({
      error: `File exceeds the maximum allowed size of ${config.maxUploadMb} MB.`,
      code: 'FILE_TOO_LARGE',
    });
  }
  if (err?.code === 'LIMIT_FILE_COUNT') {
    return res.status(400).json({
      error: `Too many files. Maximum ${config.maxFilesPerImport} files per import.`,
      code: 'TOO_MANY_FILES',
    });
  }
  if (err?.type === 'entity.too.large') {
    return res.status(413).json({
      error: 'Request payload is too large.',
      code: 'PAYLOAD_TOO_LARGE',
    });
  }
  if (err instanceof SyntaxError && err.status === 400 && 'body' in err) {
    return res.status(400).json({
      error: 'Invalid JSON request body.',
      code: 'INVALID_JSON',
    });
  }

  const statusCode = err instanceof AppError ? err.statusCode : 500;
  const code = err instanceof AppError ? err.code : 'INTERNAL_ERROR';
  const safeMessage =
    statusCode >= 500 && config.isProduction && !(err instanceof AppError)
      ? 'An internal server error occurred.'
      : redactSecrets(err?.message || 'An unexpected error occurred.');

  if (statusCode >= 500) {
    safeLogError(code, err);
  }

  const body = { error: safeMessage, code };
  if (err instanceof AppError && err.details !== undefined) {
    body.details = err.details;
  }
  res.status(statusCode).json(body);
}
