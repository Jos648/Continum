import { config } from '../config/env.js';
import { getDatabaseStats } from '../database/db.js';

export function getHealth(_req, res) {
  const dbStats = getDatabaseStats();

  res.json({
    status: 'ok',
    service: 'project-memory-backend',
    version: '1.2.0',
    mode: 'local',
    authMode: config.authMode,
    warning:
      'Private single-user prototype without login enforcement. Do not expose publicly until authentication is enabled.',
    uploads: {
      maxUploadMb: config.maxUploadMb,
      maxFilesPerImport: config.maxFilesPerImport,
      allowedExtensions: ['.pdf', '.json', '.txt', '.md', '.markdown', '.html', '.htm'],
    },
    database: {
      engine: 'sqlite',
      projects: dbStats.projects,
      conversations: dbStats.conversations,
      messages: dbStats.messages,
      lastActivity: dbStats.lastActivity,
      fileSizeBytes: dbStats.fileSizeBytes,
    },
    timestamp: new Date().toISOString(),
  });
}
