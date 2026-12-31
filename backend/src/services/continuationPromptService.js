/**
 * Generates structured continuation prompts from real persisted project memory.
 */
export function buildContinuationPrompt(
  project,
  { targetAi = 'ChatGPT', customInstructions = '', includeCodeSnippets = true, includeLinks = true } = {}
) {
  const sections = [];

  sections.push(
    `Continue this project in ${targetAi}. Treat the following structured memory as the authoritative state of our work so far.`
  );
  sections.push(`# Project: ${project.name}`);

  if (project.description) {
    sections.push(`## Project Overview\n${project.description}`);
  }
  if (project.context) {
    sections.push(`## Context\n${project.context}`);
  }

  if (Array.isArray(project.goals) && project.goals.length > 0) {
    sections.push(
      `## Main Objectives\n${project.goals.map((g) => `- ${g.goal_text}${g.priority ? ` (${g.priority})` : ''}`).join('\n')}`
    );
  }

  if (Array.isArray(project.decisions) && project.decisions.length > 0) {
    sections.push(
      `## Important Decisions\n${project.decisions
        .map((d) => `- ${d.decision_text}${d.rationale ? ` — ${d.rationale}` : ''}`)
        .join('\n')}`
    );
  }

  if (Array.isArray(project.completedTasks) && project.completedTasks.length > 0) {
    sections.push(
      `## Completed Tasks (DO NOT REDO)\n${project.completedTasks
        .map((t) => `- [x] ${t.title}${t.details ? `: ${t.details}` : ''}`)
        .join('\n')}`
    );
  }

  if (Array.isArray(project.pendingTasks) && project.pendingTasks.length > 0) {
    sections.push(
      `## Pending Tasks\n${project.pendingTasks
        .map((t) => `- [ ] ${t.title}${t.details ? `: ${t.details}` : ''}`)
        .join('\n')}`
    );
  }

  if (Array.isArray(project.problems) && project.problems.length > 0) {
    sections.push(`## Unresolved Problems & Blockers\n${project.problems.map((p) => `- ${p}`).join('\n')}`);
  }

  if (includeCodeSnippets && Array.isArray(project.codeReferences) && project.codeReferences.length > 0) {
    const codeLines = project.codeReferences.slice(0, 12).map((ref) => {
      const header = ref.file_path ? `### ${ref.title} (${ref.file_path})` : `### ${ref.title}`;
      const snippet = String(ref.snippet || '').slice(0, 1000);
      return `${header}\n\`\`\`${ref.language || ''}\n${snippet}\n\`\`\``;
    });
    sections.push(`## Code References\n${codeLines.join('\n\n')}`);
  }

  if (includeLinks && Array.isArray(project.links) && project.links.length > 0) {
    sections.push(
      `## Important Links\n${project.links
        .slice(0, 20)
        .map((l) => `- ${l.title} (${l.category}) — ${l.url}${l.source_message_index ? ` [msg #${l.source_message_index}]` : ''}`)
        .join('\n')}`
    );
  }

  if (Array.isArray(project.conversations) && project.conversations.length > 0) {
    sections.push(
      `## Conversation History\n${project.conversations
        .map((c) => `- ${c.title} (${c.source_tool}, ${c.message_count} messages)`)
        .join('\n')}`
    );
  }

  if (project.last_working_position) {
    sections.push(`## Last Working Position\n${project.last_working_position}`);
  }

  const instructions = [
    'Continue strictly from the last working position.',
    'Do not redo completed tasks or contradict recorded decisions unless asked.',
    'If a required detail is missing above, ask before assuming.',
  ];
  if (customInstructions && customInstructions.trim()) {
    instructions.push(`Additional guidance: ${customInstructions.trim()}`);
  }
  sections.push(`## Instructions\n${instructions.map((line) => `- ${line}`).join('\n')}`);

  return sections.join('\n\n');
}
