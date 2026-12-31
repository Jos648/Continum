import { config } from '../config/env.js';
import { AppError } from '../utils/errors.js';
import { parseUploadedFile } from '../parsers/index.js';
import { cleanupUploadedFiles, isPathInsideDir } from '../middleware/upload.js';
import { analyzeConversations } from '../services/analysisService.js';

export async function importConversations(req, res) {
  const files = Array.isArray(req.files) ? req.files : [];
  if (files.length === 0) {
    throw new AppError(400, 'Please upload at least one supported file (PDF, JSON, TXT, MD, Markdown, HTML).', 'NO_FILES');
  }

  try {
    const parsedResults = [];
    for (const file of files) {
      if (!isPathInsideDir(file.path, config.uploadDir)) {
        throw new AppError(400, 'Invalid upload path detected.', 'INVALID_UPLOAD_PATH');
      }
      const parsed = await parseUploadedFile({
        filePath: file.path,
        originalName: file.originalname,
        mimeType: file.mimetype,
        fileSize: file.size,
      });
      parsedResults.push(parsed);
    }

    res.status(200).json({
      count: parsedResults.length,
      conversations: parsedResults,
      summary: {
        totalMessages: parsedResults.reduce((s, c) => s + c.messages.length, 0),
        totalCharacters: parsedResults.reduce((s, c) => s + c.rawCharCount, 0),
        totalCodeBlocks: parsedResults.reduce((s, c) => s + c.extractedCodeBlocks.length, 0),
        totalLinks: parsedResults.reduce((s, c) => s + c.extractedLinks.length, 0),
      },
    });
  } finally {
    // Always delete temporary uploaded files right after processing
    await cleanupUploadedFiles(files);
  }
}

export async function analyzeImportedConversations(req, res) {
  const result = await analyzeConversations({
    ownerId: req.ownerId,
    payload: req.body,
  });
  res.status(200).json(result);
}
