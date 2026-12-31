import dotenv from 'dotenv';
import path from 'node:path';

dotenv.config();

const parsePositiveInt = (value, fallback) => {
  const num = Number.parseInt(String(value ?? ''), 10);
  return Number.isFinite(num) && num > 0 ? num : fallback;
};

const rawMaxMb = parsePositiveInt(process.env.MAX_UPLOAD_MB, 20);
const maxUploadMb = Math.min(rawMaxMb, 20);

export const config = Object.freeze({
  nodeEnv: process.env.NODE_ENV || 'development',
  isProduction: process.env.NODE_ENV === 'production',
  port: parsePositiveInt(process.env.PORT, 3000),
  databasePath: path.resolve(process.cwd(), process.env.DATABASE_PATH || './data/project-memory.db'),
  uploadDir: path.resolve(process.cwd(), process.env.UPLOAD_DIR || './data/uploads'),
  maxUploadMb,
  maxUploadBytes: maxUploadMb * 1024 * 1024,
  maxFilesPerImport: 10,
  corsOrigin: (process.env.CORS_ORIGIN || '').trim(),
  authMode: 'single-user-prototype',
  defaultOwnerId: 'local-owner',
});
