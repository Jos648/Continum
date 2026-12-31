import { AppError } from '../utils/errors.js';
import {
  createProject,
  deleteProject,
  getProjectById,
  getProjectConversations,
  getProjectLinks,
  listProjects,
  updateProject,
  updateTaskStatus,
} from '../database/projectRepository.js';
import { buildContinuationPrompt } from '../services/continuationPromptService.js';

export function handleListProjects(req, res) {
  const projects = listProjects(req.ownerId);
  res.json({ projects, count: projects.length });
}

export function handleCreateProject(req, res) {
  const project = createProject(req.ownerId, req.body);
  res.status(201).json({ project });
}

export function handleGetProject(req, res) {
  const project = getProjectById(req.ownerId, req.params.id);
  if (!project) throw new AppError(404, 'Project not found.', 'PROJECT_NOT_FOUND');
  res.json({ project });
}

export function handleUpdateProject(req, res) {
  const project = updateProject(req.ownerId, req.params.id, req.body);
  if (!project) throw new AppError(404, 'Project not found.', 'PROJECT_NOT_FOUND');
  res.json({ project });
}

export function handleDeleteProject(req, res) {
  const deleted = deleteProject(req.ownerId, req.params.id);
  if (!deleted) throw new AppError(404, 'Project not found.', 'PROJECT_NOT_FOUND');
  res.json({ deleted: true, id: req.params.id });
}

export function handleToggleTask(req, res) {
  const project = updateTaskStatus(req.ownerId, req.params.id, req.params.taskId, req.body.status);
  if (!project) throw new AppError(404, 'Project or task not found.', 'TASK_NOT_FOUND');
  res.json({ project });
}

export function handleContinuationPrompt(req, res) {
  const project = getProjectById(req.ownerId, req.params.id);
  if (!project) throw new AppError(404, 'Project not found.', 'PROJECT_NOT_FOUND');

  const prompt = buildContinuationPrompt(project, req.body);
  res.json({
    projectId: project.id,
    projectName: project.name,
    targetAi: req.body.targetAi,
    prompt,
    generatedAt: new Date().toISOString(),
  });
}

export function handleGetProjectConversations(req, res) {
  const conversations = getProjectConversations(req.ownerId, req.params.id);
  if (conversations === null) throw new AppError(404, 'Project not found.', 'PROJECT_NOT_FOUND');
  res.json({ projectId: req.params.id, conversations, count: conversations.length });
}

export function handleGetProjectLinks(req, res) {
  const links = getProjectLinks(req.ownerId, req.params.id);
  if (links === null) throw new AppError(404, 'Project not found.', 'PROJECT_NOT_FOUND');
  res.json({ projectId: req.params.id, links, count: links.length });
}
