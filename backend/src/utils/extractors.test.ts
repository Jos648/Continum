import test from 'node:test';
import assert from 'node:assert/strict';
import {
  calculateProjectProgress,
  categorizeLink,
  chunkMessages,
  extractCodeBlocksFromMessages,
  extractLinksFromMessages,
  normalizeRole,
  sanitizeHttpUrl,
} from './extractors.js';

test('normalizeRole maps AI and user aliases cleanly', () => {
  assert.equal(normalizeRole('Human'), 'user');
  assert.equal(normalizeRole('Developer'), 'user');
  assert.equal(normalizeRole('Claude'), 'assistant');
  assert.equal(normalizeRole('ChatGPT'), 'assistant');
  assert.equal(normalizeRole('SYSTEM'), 'system');
  assert.equal(normalizeRole('custom-speaker'), 'unknown');
});

test('sanitizeHttpUrl allows only safe http/https URLs', () => {
  assert.equal(sanitizeHttpUrl('https://developer.mozilla.org/en-US/docs.'), 'https://developer.mozilla.org/en-US/docs');
  assert.equal(sanitizeHttpUrl('javascript:alert(1)'), null);
  assert.equal(sanitizeHttpUrl('data:text/html,<h1>x</h1>'), null);
  assert.equal(sanitizeHttpUrl('http://localhost'), null);
});

test('extractLinksFromMessages extracts and categorizes deduplicated URLs', () => {
  const links = extractLinksFromMessages([
    { message_index: 1, role: 'user', content: 'See https://developer.mozilla.org/en-US/ and https://github.com/org/repo' },
    { message_index: 2, role: 'assistant', content: 'Again https://github.com/org/repo and javascript:void(0)' },
  ]);
  assert.equal(links.length, 2);
  assert.equal(links[0].category, 'Documentation');
  assert.equal(links[0].source_message_index, 1);
  assert.equal(links[1].category, 'Repository');
  assert.equal(categorizeLink('https://www.figma.com/file/abc'), 'Design');
});

test('extractCodeBlocksFromMessages extracts fenced blocks and infers symbol titles', () => {
  const blocks = extractCodeBlocksFromMessages([
    {
      message_index: 3,
      role: 'assistant',
      content: 'Here is the helper:\n```js\n// cart.js\nexport function addItem(item) {\n  return item;\n}\n```',
    },
  ]);
  assert.equal(blocks.length, 1);
  assert.equal(blocks[0].language, 'js');
  assert.equal(blocks[0].file_path, 'cart.js');
  assert.equal(blocks[0].title, 'cart.js -> addItem');
  assert.equal(blocks[0].source_message_index, 3);
});

test('chunkMessages preserves all messages with overlap context', () => {
  const messages = Array.from({ length: 12 }, (_, idx) => ({
    message_index: idx + 1,
    role: idx % 2 === 0 ? 'user' : 'assistant',
    content: `Message ${idx + 1} `.repeat(60),
  }));
  const chunks = chunkMessages(messages, 2600, 1);
  assert.ok(chunks.length >= 2);
  assert.equal(chunks[0].startMessageIndex, 1);
  assert.equal(chunks[chunks.length - 1].endMessageIndex, 12);
});

test('calculateProjectProgress returns bounded percentages', () => {
  assert.equal(calculateProjectProgress(0, 0), 0);
  assert.equal(calculateProjectProgress(2, 2), 50);
  assert.equal(calculateProjectProgress(3, 0), 100);
});
