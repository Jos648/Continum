import type {
  AnalyzeResponse,
  AnalysisStage,
  HealthResponse,
  ImportedConversationPayload,
  ProjectDetail,
  ProjectSummary,
} from '../types/memory';

export class ApiError extends Error {
  status: number;
  code: string;
  details?: {
    stages?: AnalysisStage[];
    parsedSummary?: {
      messageCount: number;
      codeBlocksFound: number;
      linksFound: number;
    };
  };

  constructor(
    status: number,
    message: string,
    code = 'API_ERROR',
    details?: ApiError['details']
  ) {
    super(message);
    this.status = status;
    this.code = code;
    this.details = details;
  }
}

async function requestJson<T>(url: string, options: RequestInit = {}): Promise<T> {
  const response = await fetch(url, {
    ...options,
    headers: {
      ...(options.body instanceof FormData ? {} : { 'Content-Type': 'application/json' }),
      ...(options.headers || {}),
    },
  });

  const contentType = response.headers.get('content-type') || '';
  const text = await response.text();
  let data: any = null;
  let parsedJson = false;
  if (text) {
    try {
      data = JSON.parse(text);
      parsedJson = true;
    } catch {
      data = null;
    }
  }

  if (!response.ok) {
    throw new ApiError(
      response.status,
      data?.error || data?.message || `Request failed (${response.status})`,
      data?.code || 'HTTP_ERROR',
      data?.details
    );
  }

  if (!parsedJson || data === null || typeof data !== 'object') {
    const looksHtml = /text\/html/i.test(contentType) || /^\s*</.test(text);
    const reason = looksHtml
      ? 'The server returned an HTML page instead of JSON. Ensure the API backend is running.'
      : text
      ? 'The server returned an invalid non-JSON response.'
      : 'The server returned an empty response.';
    throw new ApiError(response.status, `${reason} (HTTP ${response.status})`, 'INVALID_RESPONSE');
  }

  return data as T;
}

export function getHealth(): Promise<HealthResponse> {
  return requestJson<HealthResponse>('/api/health');
}

export function fetchProjects(): Promise<{ projects: ProjectSummary[]; count: number }> {
  return requestJson('/api/projects');
}

export function createProject(payload: {
  name: string;
  description?: string;
}): Promise<{ project: ProjectDetail }> {
  return requestJson('/api/projects', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function fetchProjectDetail(id: number): Promise<{ project: ProjectDetail }> {
  return requestJson(`/api/projects/${id}`);
}

export function updateProject(
  id: number,
  payload: { name?: string; description?: string | null; lastWorkingPosition?: string | null }
): Promise<{ project: ProjectDetail }> {
  return requestJson(`/api/projects/${id}`, {
    method: 'PUT',
    body: JSON.stringify(payload),
  });
}

export function deleteProject(id: number): Promise<{ deleted: boolean; id: number }> {
  return requestJson(`/api/projects/${id}`, {
    method: 'DELETE',
  });
}

export function toggleTaskStatus(
  projectId: number,
  taskId: number,
  status: 'completed' | 'pending'
): Promise<{ project: ProjectDetail }> {
  return requestJson(`/api/projects/${projectId}/tasks/${taskId}`, {
    method: 'PATCH',
    body: JSON.stringify({ status }),
  });
}

export function generateContinuationPrompt(
  projectId: number,
  payload: {
    targetAi: 'ChatGPT' | 'Claude' | 'Gemini' | 'Custom AI';
    includeCodeSnippets?: boolean;
    includeLinks?: boolean;
  }
): Promise<{ prompt: string; targetAi: string; projectName: string }> {
  return requestJson(`/api/projects/${projectId}/continuation-prompt`, {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function importConversationFiles(files: File[]): Promise<{
  count: number;
  conversations: ImportedConversationPayload[];
  summary: {
    totalMessages: number;
    totalCharacters: number;
    totalCodeBlocks: number;
    totalLinks: number;
  };
}> {
  const formData = new FormData();
  files.forEach((f) => formData.append('files', f));
  return requestJson('/api/conversations/import', {
    method: 'POST',
    body: formData,
  });
}

export function analyzeConversations(payload: {
  projectId?: number | null;
  mode?: 'local' | 'parse-only';
  conversations: ImportedConversationPayload[];
}): Promise<AnalyzeResponse> {
  return requestJson('/api/conversations/analyze', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function isSafeHttpUrl(url: string): boolean {
  try {
    const parsed = new URL(url);
    return parsed.protocol === 'http:' || parsed.protocol === 'https:';
  } catch {
    return false;
  }
}
