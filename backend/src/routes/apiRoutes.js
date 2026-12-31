import { Router } from 'express';
import rateLimit from 'express-rate-limit';
import { getHealth } from '../controllers/systemController.js';
import { analyzeImportedConversations, importConversations } from '../controllers/conversationController.js';
import {
  handleContinuationPrompt,
  handleCreateProject,
  handleDeleteProject,
  handleGetProject,
  handleGetProjectConversations,
  handleGetProjectLinks,
  handleListProjects,
  handleToggleTask,
  handleUpdateProject,
} from '../controllers/projectController.js';
import { asyncHandler, attachOwnerContext, validate } from '../middleware/security.js';
import { uploadConversations } from '../middleware/upload.js';
import {
  analyzeConversationSchema,
  continuationPromptSchema,
  createProjectSchema,
  projectIdParamSchema,
  taskIdParamSchema,
  updateProjectSchema,
  updateTaskStatusSchema,
} from '../validators/schemas.js';

const apiLimiter = rateLimit({
  windowMs: 15 * 60 * 1000,
  max: 300,
  standardHeaders: true,
  legacyHeaders: false,
  message: { error: 'Too many API requests. Please try again later.', code: 'RATE_LIMITED' },
});

export function createApiRouter() {
  const router = Router();

  router.use(apiLimiter);
  router.use(attachOwnerContext);

  // Health endpoint
  router.get('/health', getHealth);

  // Conversation import & local analysis endpoints
  router.post(
    '/conversations/import',
    uploadConversations.array('files', 10),
    asyncHandler(importConversations)
  );
  router.post(
    '/conversations/analyze',
    validate(analyzeConversationSchema),
    asyncHandler(analyzeImportedConversations)
  );

  // Project CRUD & structured memory endpoints
  router.get('/projects', handleListProjects);
  router.post('/projects', validate(createProjectSchema), handleCreateProject);
  router.get('/projects/:id', validate(projectIdParamSchema, 'params'), handleGetProject);
  router.put(
    '/projects/:id',
    validate(projectIdParamSchema, 'params'),
    validate(updateProjectSchema),
    handleUpdateProject
  );
  router.delete('/projects/:id', validate(projectIdParamSchema, 'params'), handleDeleteProject);
  router.patch(
    '/projects/:id/tasks/:taskId',
    validate(taskIdParamSchema, 'params'),
    validate(updateTaskStatusSchema),
    handleToggleTask
  );
  router.post(
    '/projects/:id/continuation-prompt',
    validate(projectIdParamSchema, 'params'),
    validate(continuationPromptSchema),
    handleContinuationPrompt
  );
  router.get(
    '/projects/:id/conversations',
    validate(projectIdParamSchema, 'params'),
    handleGetProjectConversations
  );
  router.get('/projects/:id/links', validate(projectIdParamSchema, 'params'), handleGetProjectLinks);

  return router;
}
