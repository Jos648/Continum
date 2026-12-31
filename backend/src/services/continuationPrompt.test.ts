import test from 'node:test';
import assert from 'node:assert/strict';
import { buildContinuationPrompt } from './continuationPromptService.js';

test('buildContinuationPrompt builds full structured prompt from real project data', () => {
  const prompt = buildContinuationPrompt(
    {
      name: 'Project Memory',
      description: 'Conversation continuity tool',
      context: 'Node.js + SQLite backend',
      goals: [{ goal_text: 'Preserve project decisions across AIs', priority: 'high' }],
      decisions: [{ decision_text: 'Use OpenRouter API', rationale: 'Single gateway' }],
      completedTasks: [{ title: 'Schema setup', details: '9 SQLite tables' }],
      pendingTasks: [{ title: 'Add user auth', details: null }],
      problems: ['API key not configured in dev'],
      codeReferences: [{ title: 'db.js', language: 'js', file_path: 'backend/src/database/db.js', snippet: 'initDatabase()' }],
      links: [{ title: 'OpenRouter', category: 'API / Service', url: 'https://openrouter.ai', source_message_index: 4 }],
      conversations: [{ title: 'Initial Spec', source_tool: 'ChatGPT', message_count: 14 }],
      last_working_position: 'Testing import endpoint',
    },
    { targetAi: 'Claude', includeCodeSnippets: true, includeLinks: true }
  );

  assert.ok(prompt.includes('Continue this project in Claude.'));
  assert.ok(prompt.includes('# Project: Project Memory'));
  assert.ok(prompt.includes('DO NOT REDO'));
  assert.ok(prompt.includes('Schema setup'));
  assert.ok(prompt.includes('Add user auth'));
  assert.ok(prompt.includes('API key not configured in dev'));
  assert.ok(prompt.includes('Testing import endpoint'));
  assert.ok(prompt.includes('https://openrouter.ai'));
});

test('buildContinuationPrompt omits code and links when disabled', () => {
  const prompt = buildContinuationPrompt(
    {
      name: 'Minimal',
      description: null,
      context: null,
      goals: [],
      decisions: [],
      completedTasks: [],
      pendingTasks: [],
      problems: [],
      codeReferences: [{ title: 'x.js', language: 'js', snippet: 'const x = 1;' }],
      links: [{ title: 'Docs', category: 'Documentation', url: 'https://example.com' }],
      conversations: [],
      last_working_position: null,
    },
    { targetAi: 'Gemini', includeCodeSnippets: false, includeLinks: false }
  );

  assert.ok(!prompt.includes('const x = 1;'));
  assert.ok(!prompt.includes('https://example.com'));
});
