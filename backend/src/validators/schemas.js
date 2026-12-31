import { z } from 'zod';

export const projectIdParamSchema = z.object({
  id: z.coerce.number().int().positive(),
});

export const taskIdParamSchema = z.object({
  id: z.coerce.number().int().positive(),
  taskId: z.coerce.number().int().positive(),
});

export const createProjectSchema = z.object({
  name: z.string().trim().min(1, 'Project name is required').max(120),
  description: z.string().trim().max(2000).nullable().optional(),
  context: z.string().trim().max(6000).nullable().optional(),
  lastWorkingPosition: z.string().trim().max(1000).nullable().optional(),
  problems: z.array(z.string().trim().min(1).max(500)).max(100).optional(),
  progress: z.number().min(0).max(100).optional(),
  status: z.enum(['active', 'paused', 'archived']).optional(),
});

export const updateProjectSchema = z
  .object({
    name: z.string().trim().min(1).max(120).optional(),
    description: z.string().trim().max(2000).nullable().optional(),
    context: z.string().trim().max(6000).nullable().optional(),
    lastWorkingPosition: z.string().trim().max(1000).nullable().optional(),
    problems: z.array(z.string().trim().min(1).max(500)).max(100).optional(),
    progress: z.number().min(0).max(100).optional(),
    status: z.enum(['active', 'paused', 'archived']).optional(),
  })
  .refine((obj) => Object.keys(obj).length > 0, {
    message: 'At least one field must be provided for update.',
  });

export const updateTaskStatusSchema = z.object({
  status: z.enum(['completed', 'pending']),
});

export const continuationPromptSchema = z.object({
  targetAi: z.enum(['ChatGPT', 'Claude', 'Gemini', 'Custom AI']).default('ChatGPT'),
  customInstructions: z.string().trim().max(2000).optional(),
  includeCodeSnippets: z.boolean().optional().default(true),
  includeLinks: z.boolean().optional().default(true),
});

const messageInputSchema = z.object({
  message_index: z.number().int().positive(),
  role: z.enum(['user', 'assistant', 'system', 'tool', 'unknown']).default('unknown'),
  content: z.string().min(1).max(200000),
  timestamp_raw: z.string().nullable().optional(),
});

const conversationInputSchema = z.object({
  title: z.string().trim().min(1).max(200),
  sourceTool: z.string().trim().max(60).optional().default('Other AI'),
  sourceFilename: z.string().trim().max(255).nullable().optional(),
  mimeType: z.string().trim().max(120).optional(),
  fileSize: z.number().int().nonnegative().optional(),
  rawCharCount: z.number().int().nonnegative().optional(),
  sha256: z.string().max(128).nullable().optional(),
  messages: z.array(messageInputSchema).min(1).max(5000),
});

export const analyzeConversationSchema = z
  .object({
    projectId: z.coerce.number().int().positive().nullable().optional(),
    projectName: z.string().trim().min(1).max(120).optional(),
    mode: z.enum(['local', 'parse-only']).optional().default('local'),
    conversations: z.array(conversationInputSchema).min(1).max(10).optional(),
    rawText: z.string().trim().min(1).max(500000).optional(),
    title: z.string().trim().min(1).max(200).optional(),
  })
  .refine((val) => (val.conversations && val.conversations.length > 0) || Boolean(val.rawText), {
    message: 'Provide either imported conversations or rawText to analyze.',
  });
