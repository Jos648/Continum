export interface HealthResponse {
  status: string;
  service: string;
  version: string;
  mode: 'local';
  authMode: string;
  warning: string;
  uploads: {
    maxUploadMb: number;
    maxFilesPerImport: number;
    allowedExtensions: string[];
  };
  database: {
    engine: string;
    projects: number;
    conversations: number;
    messages: number;
    lastActivity: string | null;
    fileSizeBytes: number;
  };
  timestamp: string;
}

export interface ProjectSummary {
  id: number;
  name: string;
  description: string | null;
  context: string | null;
  progress: number;
  last_working_position: string | null;
  problems: string[];
  status: string;
  created_at: string;
  updated_at: string;
  conversation_count: number;
  completed_tasks_count: number;
  pending_tasks_count: number;
  links_count: number;
}

export interface MemoryGoal {
  id: number;
  goal_text: string;
  priority: string;
  source_message_index: number | null;
}

export interface MemoryDecision {
  id: number;
  decision_text: string;
  rationale: string | null;
  source_message_index: number | null;
}

export interface MemoryTask {
  id: number;
  title: string;
  details: string | null;
  status: 'completed' | 'pending';
  source_message_index: number | null;
}

export interface MemoryCodeRef {
  id: number;
  title: string;
  language: string;
  file_path: string | null;
  snippet: string;
  source_message_index: number | null;
}

export interface MemoryLink {
  id: number;
  title: string;
  url: string;
  domain: string;
  category: string;
  source_message_index: number | null;
  note: string | null;
}

export interface MemoryConversation {
  id: number;
  title: string;
  source_tool: string;
  source_filename: string | null;
  mime_type: string | null;
  file_size: number;
  raw_char_count: number;
  message_count: number;
  created_at: string;
}

export interface AnalysisStage {
  name: string;
  status: 'pending' | 'running' | 'completed' | 'skipped' | 'failed';
  detail?: string;
}

export interface ProjectDetail {
  id: number;
  name: string;
  description: string | null;
  context: string | null;
  progress: number;
  last_working_position: string | null;
  problems: string[];
  status: string;
  created_at: string;
  updated_at: string;
  goals: MemoryGoal[];
  decisions: MemoryDecision[];
  completedTasks: MemoryTask[];
  pendingTasks: MemoryTask[];
  codeReferences: MemoryCodeRef[];
  links: MemoryLink[];
  conversations: MemoryConversation[];
}

export interface ImportedConversationPayload {
  title: string;
  sourceTool: string;
  sourceFilename: string | null;
  mimeType: string;
  fileSize: number;
  rawCharCount: number;
  sha256: string | null;
  messages: Array<{
    message_index: number;
    role: string;
    content: string;
    timestamp_raw: string | null;
  }>;
  extractedLinks?: unknown[];
  extractedCodeBlocks?: unknown[];
}

export interface AnalyzeResponse {
  status: 'completed' | 'partial';
  mode: string;
  modelUsed: string | null;
  chunksProcessed: number;
  projectId: number;
  conversationId: number;
  analysisRunId: number;
  stages: AnalysisStage[];
  project: ProjectDetail;
}
