import {
  deduplicateStrings,
  detectSourceTool,
  extractCodeBlocksFromMessages,
  extractLinksFromMessages,
} from '../utils/extractors.js';
import { AppError } from '../utils/errors.js';
import { parsePlainTextConversation } from '../parsers/index.js';
import { persistConversationMemory } from '../database/projectRepository.js';

export const ANALYSIS_STAGES = [
  'Reading conversation',
  'Extracting messages',
  'Identifying decisions',
  'Extracting code and links',
  'Detecting completed tasks',
  'Detecting pending tasks',
  'Building project memory',
];

const FENCE_RE = /```[A-Za-z0-9_+.#\-/]*[ \t]*\r?\n[\s\S]*?```/g;

const GOAL_RE =
  /\b(goal|objective|aim|we want to|build a|create a|məqsəd|hədəf|istəyirik|hedef|amaç|цель|хотим создать)\b/i;
const DECISION_RE =
  /\b(decided|decision|let's use|we will use|switched to|chose|selected|qərar|seçdik|istifadə edəcəyik|karar|seçtik|kullanacağız|решили|выбрали|будем использовать)\b/i;
const COMPLETED_RE =
  /\b(completed|finished|done|implemented|fixed|added|created|resolved|hazırdır|tamamlandı|bitdi|düzəldildi|əlavə edildi|tamamlandı|bitti|eklendi|düzeltildi|готово|выполнено|исправлено|добавлено|реализовано)\b/i;
const PENDING_RE =
  /\b(todo|to-do|pending|next step|need to|remaining|should add|will add|not yet|qalan|lazımdır|növbəti|hələ|yapılacak|kalan|gerekli|sonraki|нужно|осталось|следующий шаг|пока не)\b/i;
const PROBLEM_RE =
  /\b(error|bug|issue|problem|failed|failure|crash|exception|blocker|broken|xəta|problem|işləmir|çökmə|hata|sorun|çalışmıyor|ошибка|проблема|не работает|сбой)\b/i;
const NEGATED_RE = /\b(not|never|no|didn't|don't|yox|deyil|değil|не|нет)\b/i;

function stripCodeBlocks(text) {
  return String(text || '').replace(FENCE_RE, ' ');
}

function splitSentences(text) {
  return stripCodeBlocks(text)
    .split(/\r?\n|(?<=[.!?])\s+/)
    .map((line) => line.replace(/^[-*•\d.)\s]+/, '').trim())
    .filter((line) => line.length >= 12 && line.length <= 320);
}

function extractStructuredMemoryLocally(messages, title, projectNameOverride, convCode, convLinks) {
  const goals = [];
  const decisions = [];
  const completedTasks = [];
  const pendingTasks = [];
  const problems = [];

  const goalKeys = new Set();
  const decisionKeys = new Set();
  const taskKeys = new Set();

  let lastWorkingPosition = null;

  for (const msg of messages) {
    const idx = msg.message_index ?? null;
    const sentences = splitSentences(msg.content);

    for (const sentence of sentences) {
      const key = sentence.toLowerCase();

      if (GOAL_RE.test(sentence) && goals.length < 25 && !goalKeys.has(key)) {
        goalKeys.add(key);
        goals.push({ text: sentence, priority: 'medium', source_message_index: idx });
      }

      if (DECISION_RE.test(sentence) && decisions.length < 30 && !decisionKeys.has(key)) {
        if (!NEGATED_RE.test(sentence) || /\b(will not|won't|do not|don't|yox|deyil)\b/i.test(sentence)) {
          decisionKeys.add(key);
          decisions.push({ text: sentence, rationale: null, source_message_index: idx });
        }
      }

      if (PROBLEM_RE.test(sentence) && problems.length < 30) {
        problems.push(sentence);
      }

      if (COMPLETED_RE.test(sentence) && completedTasks.length < 40 && !taskKeys.has(key)) {
        if (!PENDING_RE.test(sentence)) {
          taskKeys.add(key);
          completedTasks.push({ title: sentence, details: null, source_message_index: idx });
        }
      } else if (PENDING_RE.test(sentence) && pendingTasks.length < 40 && !taskKeys.has(key)) {
        taskKeys.add(key);
        pendingTasks.push({ title: sentence, details: null, source_message_index: idx });
      }

      if (msg.role === 'user' || msg.role === 'assistant') {
        lastWorkingPosition = sentence;
      }
    }
  }

  return {
    projectName: projectNameOverride || title,
    projectDescription: null,
    projectContext: `Imported ${messages.length} message(s). Analyzed locally using deterministic parsing and rule-based extraction.`,
    goals,
    decisions,
    completedTasks,
    pendingTasks,
    codeReferences: convCode,
    links: convLinks,
    problems: deduplicateStrings(problems),
    lastWorkingPosition,
  };
}

export async function analyzeConversations({ ownerId, payload }) {
  const startedAt = new Date().toISOString();
  const requestedMode = payload.mode === 'parse-only' ? 'parse-only' : 'local';

  const conversations =
    payload.conversations && payload.conversations.length > 0
      ? payload.conversations
      : [
          {
            title: payload.title || 'Pasted Conversation',
            sourceTool: detectSourceTool(payload.rawText),
            sourceFilename: null,
            mimeType: 'text/plain',
            fileSize: Buffer.byteLength(payload.rawText || '', 'utf8'),
            rawCharCount: (payload.rawText || '').length,
            sha256: null,
            messages: parsePlainTextConversation(payload.rawText || ''),
          },
        ];

  const totalMessages = conversations.reduce((sum, c) => sum + c.messages.length, 0);
  const allCode = [];
  const allLinks = [];

  for (const conv of conversations) {
    allCode.push(...extractCodeBlocksFromMessages(conv.messages));
    allLinks.push(...extractLinksFromMessages(conv.messages));
  }

  let targetProjectId = payload.projectId || null;
  let lastResult = null;

  for (const conv of conversations) {
    const convCode = extractCodeBlocksFromMessages(conv.messages);
    const convLinks = extractLinksFromMessages(conv.messages);

    const memory =
      requestedMode === 'parse-only'
        ? {
            projectName: payload.projectName || conv.title,
            projectDescription: null,
            projectContext: `Imported ${conv.messages.length} message(s) from ${conv.sourceTool}. Stored via local parsing.`,
            goals: [],
            decisions: [],
            completedTasks: [],
            pendingTasks: [],
            codeReferences: convCode,
            links: convLinks,
            problems: [],
            lastWorkingPosition: null,
          }
        : extractStructuredMemoryLocally(conv.messages, conv.title, payload.projectName, convCode, convLinks);

    const persisted = persistConversationMemory({
      ownerId,
      projectId: targetProjectId,
      conversation: conv,
      messages: conv.messages,
      memory,
      analysisRun: {
        status: 'completed',
        mode: requestedMode,
        model: null,
        stage: 'Building project memory',
        progressPercent: 100,
        chunksTotal: 1,
        chunksCompleted: 1,
        errorMessage: null,
        startedAt,
        summary: {
          mode: requestedMode,
          messages: conv.messages.length,
          goals: memory.goals.length,
          decisions: memory.decisions.length,
          completedTasks: memory.completedTasks.length,
          pendingTasks: memory.pendingTasks.length,
          codeReferences: memory.codeReferences.length,
          links: memory.links.length,
          problems: memory.problems.length,
        },
      },
    });

    if (!persisted) {
      throw new AppError(404, 'Target project not found.', 'PROJECT_NOT_FOUND');
    }

    targetProjectId = persisted.projectId;
    lastResult = persisted;
  }

  const finalProject = lastResult.project;
  const stages = [
    { name: 'Reading conversation', status: 'completed', detail: `${conversations.length} conversation(s) loaded` },
    { name: 'Extracting messages', status: 'completed', detail: `${totalMessages} message(s) identified` },
    {
      name: 'Identifying decisions',
      status: requestedMode === 'parse-only' ? 'skipped' : 'completed',
      detail: `${finalProject.decisions.length} decision(s)`,
    },
    {
      name: 'Extracting code and links',
      status: 'completed',
      detail: `${allCode.length} code block(s), ${allLinks.length} link(s)`,
    },
    {
      name: 'Detecting completed tasks',
      status: requestedMode === 'parse-only' ? 'skipped' : 'completed',
      detail: `${finalProject.completedTasks.length} completed`,
    },
    {
      name: 'Detecting pending tasks',
      status: requestedMode === 'parse-only' ? 'skipped' : 'completed',
      detail: `${finalProject.pendingTasks.length} pending`,
    },
    {
      name: 'Building project memory',
      status: 'completed',
      detail: `Project memory saved (${finalProject.goals.length} goal(s))`,
    },
  ];

  return {
    status: 'completed',
    mode: requestedMode,
    modelUsed: null,
    chunksProcessed: conversations.length,
    projectId: finalProject.id,
    conversationId: lastResult.conversationId,
    analysisRunId: lastResult.analysisRunId,
    stages,
    project: finalProject,
  };
}
