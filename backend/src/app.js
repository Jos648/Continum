import cors from 'cors';
import express from 'express';
import helmet from 'helmet';
import { config } from './config/env.js';
import { initDatabase } from './database/db.js';
import { errorHandler, notFoundHandler } from './middleware/security.js';
import { createApiRouter } from './routes/apiRoutes.js';

export function createApp({ dbPath, attachFrontend } = {}) {
  initDatabase(dbPath || config.databasePath);

  const app = express();
  app.set('trust proxy', 1);

  // Security headers compatible with iframe previews
  app.use(
    helmet({
      contentSecurityPolicy: false,
      crossOriginEmbedderPolicy: false,
      frameguard: false,
    })
  );

  // CORS allowlist: allow same-origin (no Origin header) or configured CORS_ORIGIN
  const allowedOrigins = config.corsOrigin
    ? config.corsOrigin.split(',').map((o) => o.trim()).filter(Boolean)
    : [];

  app.use(
    cors({
      origin: (origin, cb) => {
        if (!origin) return cb(null, true);
        if (allowedOrigins.length === 0) return cb(null, true);
        if (allowedOrigins.includes(origin)) return cb(null, true);
        return cb(null, false);
      },
      methods: ['GET', 'POST', 'PUT', 'PATCH', 'DELETE', 'OPTIONS'],
      allowedHeaders: ['Content-Type', 'Authorization'],
    })
  );

  app.use(express.json({ limit: '15mb' }));
  app.use(express.urlencoded({ extended: false, limit: '2mb' }));

  // Mount API routes
  app.use('/api', createApiRouter());

  // 404 handler strictly for unknown /api/* routes
  app.use('/api', notFoundHandler);

  // Optional frontend mount (Vite dev middleware or static dist / AILIMIT.html)
  if (typeof attachFrontend === 'function') {
    attachFrontend(app);
  }

  app.use(errorHandler);
  return app;
}
