import test from 'node:test';
import assert from 'node:assert/strict';
import {
  parseHtmlConversation,
  parseJsonConversation,
  parsePlainTextConversation,
} from './index.js';

test('parsePlainTextConversation splits User and Assistant roles', () => {
  const text = `User: Build a SQLite backend for Project Memory.
Assistant: Sure, we will use Express and Zod validation.
User: Also include PDF parsing.`;
  const messages = parsePlainTextConversation(text);
  assert.equal(messages.length, 3);
  assert.equal(messages[0].role, 'user');
  assert.equal(messages[1].role, 'assistant');
  assert.equal(messages[2].message_index, 3);
});

test('parseJsonConversation supports ChatGPT mapping export format', () => {
  const payload = JSON.stringify({
    title: 'Shop App Chat',
    mapping: {
      a: {
        message: {
          author: { role: 'user' },
          create_time: 1700000000,
          content: { parts: ['Design checkout flow'] },
        },
      },
      b: {
        message: {
          author: { role: 'assistant' },
          create_time: 1700000010,
          content: { parts: ['We should validate card fields first.'] },
        },
      },
    },
  });
  const result = parseJsonConversation(payload);
  assert.equal(result.title, 'Shop App Chat');
  assert.equal(result.messages.length, 2);
  assert.equal(result.messages[0].role, 'user');
  assert.equal(result.messages[1].role, 'assistant');
});

test('parseJsonConversation supports Claude chat_messages export format', () => {
  const payload = JSON.stringify({
    name: 'Claude Session',
    chat_messages: [
      { sender: 'human', text: 'Use SQLite WAL mode' },
      { sender: 'assistant', text: 'Enabled PRAGMA journal_mode = WAL.' },
    ],
  });
  const result = parseJsonConversation(payload);
  assert.equal(result.title, 'Claude Session');
  assert.equal(result.messages.length, 2);
});

test('parseHtmlConversation strips scripts safely and preserves anchor links', () => {
  const html = `<!doctype html><html><head><title>Exported Thread</title><script>alert("xss")</script></head>
  <body><p>User: Check <a href="https://developer.mozilla.org/en-US/">MDN Docs</a></p>
  <p>Assistant: Looks good.</p></body></html>`;
  const result = parseHtmlConversation(html);
  assert.equal(result.title, 'Exported Thread');
  const joined = result.messages.map((m) => m.content).join('\n');
  assert.ok(!joined.includes('alert("xss")'));
  assert.ok(joined.includes('https://developer.mozilla.org/en-US/'));
});
