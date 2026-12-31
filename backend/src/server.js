import fs from 'node:fs';
import path from 'node:path';
import express from 'express';
import { config } from './config/env.js';
import { createApp } from './app.js';
import { closeDatabase } from './database/db.js';

const frontendDir = path.resolve(process.cwd(), 'frontend');
const htmlEntry = path.join(frontendDir, 'AILIMIT.html');

const app = createApp({
  attachFrontend: (expressApp) => {
    if (fs.existsSync(htmlEntry)) {
      expressApp.use('/frontend', express.static(frontendDir));
      expressApp.get('/', (_req, res) => res.sendFile(htmlEntry));
    }
  },
});

const server = app.listen(config.port, '0.0.0.0', () => {
  console.log(`Project Memory backend listening on http://localhost:${config.port}`);
  console.log(`Auth mode: ${config.authMode} (private prototype — do not expose publicly)`);
});

function shutdown() {
  server.close(() => {
    closeDatabase();
    process.exit(0);
  });
}

process.on('SIGTERM', shutdown);
process.on('SIGINT', shutdown);
