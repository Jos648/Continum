import { getDatabase, runInTransaction } from './db.js';
import { calculateProjectProgress } from '../utils/extractors.js';

function safeParseJsonArray(raw) {
  try {
    const parsed = JSON.parse(raw || '[]');
    return Array.isArray(parsed) ? parsed : [];
  } catch {
    return [];
  }
}

export function listProjects(ownerId, db = getDatabase()) {
  const rows = db
    .prepare(
      `SELECT
        p.id, p.owner_id, p.name, p.description, p.context, p.progress,
        p.last_working_position, p.problems_json, p.status, p.created_at, p.updated_at,
        (SELECT COUNT(*) FROM conversations c WHERE c.project_id = p.id) AS conversation_count,
        (SELECT COUNT(*) FROM tasks t WHERE t.project_id = p.id AND t.status = 'completed') AS completed_tasks_count,
        (SELECT COUNT(*) FROM tasks t WHERE t.project_id = p.id AND t.status = 'pending') AS pending_tasks_count,
        (SELECT COUNT(*) FROM links l WHERE l.project_id = p.id) AS links_count
      FROM projects p
      WHERE p.owner_id = ?
      ORDER BY p.updated_at DESC, p.id DESC`
    )
    .all(ownerId);

  return rows.map((row) => ({
    ...row,
    problems: safeParseJsonArray(row.problems_json),
  }));
}

export function createProject(ownerId, data, db = getDatabase()) {
  const now = new Date().toISOString();
  const stmt = db.prepare(
    `INSERT INTO projects (owner_id, name, description, context, progress, last_working_position, problems_json, status, created_at, updated_at)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`
  );
  const result = stmt.run(
    ownerId,
    data.name.trim(),
    data.description ?? null,
    data.context ?? null,
    Number.isFinite(data.progress) ? Math.max(0, Math.min(100, Math.round(data.progress))) : 0,
    data.lastWorkingPosition ?? null,
    JSON.stringify(Array.isArray(data.problems) ? data.problems : []),
    data.status || 'active',
    now,
    now
  );
  return getProjectById(ownerId, Number(result.lastInsertRowid), db);
}

export function getProjectRow(ownerId, projectId, db = getDatabase()) {
  return db
    .prepare('SELECT * FROM projects WHERE id = ? AND owner_id = ?')
    .get(projectId, ownerId);
}

export function getProjectById(ownerId, projectId, db = getDatabase()) {
  const project = getProjectRow(ownerId, projectId, db);
  if (!project) return null;

  const goals = db
    .prepare('SELECT id, conversation_id, goal_text, priority, source_message_index, created_at FROM project_goals WHERE project_id = ? ORDER BY id ASC')
    .all(projectId);
  const decisions = db
    .prepare('SELECT id, conversation_id, decision_text, rationale, source_message_index, created_at FROM decisions WHERE project_id = ? ORDER BY id ASC')
    .all(projectId);
  const completedTasks = db
    .prepare("SELECT id, conversation_id, title, details, status, source_message_index, created_at, updated_at FROM tasks WHERE project_id = ? AND status = 'completed' ORDER BY id ASC")
    .all(projectId);
  const pendingTasks = db
    .prepare("SELECT id, conversation_id, title, details, status, source_message_index, created_at, updated_at FROM tasks WHERE project_id = ? AND status = 'pending' ORDER BY id ASC")
    .all(projectId);
  const codeReferences = db
    .prepare('SELECT id, conversation_id, title, language, file_path, snippet, source_message_index, created_at FROM code_references WHERE project_id = ? ORDER BY id ASC')
    .all(projectId);
  const links = db
    .prepare('SELECT id, conversation_id, title, url, domain, category, source_message_index, note, created_at FROM links WHERE project_id = ? ORDER BY id ASC')
    .all(projectId);
  const conversations = db
    .prepare('SELECT id, title, source_tool, source_filename, mime_type, file_size, raw_char_count, message_count, created_at FROM conversations WHERE project_id = ? ORDER BY id DESC')
    .all(projectId);
  const analysisRuns = db
    .prepare('SELECT id, conversation_id, status, mode, model, stage, progress_percent, chunks_total, chunks_completed, error_message, started_at, completed_at FROM analysis_runs WHERE project_id = ? ORDER BY id DESC LIMIT 10')
    .all(projectId);

  return {
    id: project.id,
    owner_id: project.owner_id,
    name: project.name,
    description: project.description,
    context: project.context,
    progress: project.progress,
    last_working_position: project.last_working_position,
    problems: safeParseJsonArray(project.problems_json),
    status: project.status,
    created_at: project.created_at,
    updated_at: project.updated_at,
    goals,
    decisions,
    completedTasks,
    pendingTasks,
    codeReferences,
    links,
    conversations,
    analysisRuns,
  };
}

export function updateProject(ownerId, projectId, updates, db = getDatabase()) {
  const existing = getProjectRow(ownerId, projectId, db);
  if (!existing) return null;

  const now = new Date().toISOString();
  const nextName = updates.name !== undefined ? updates.name.trim() : existing.name;
  const nextDesc = updates.description !== undefined ? updates.description : existing.description;
  const nextContext = updates.context !== undefined ? updates.context : existing.context;
  const nextProgress =
    updates.progress !== undefined
      ? Math.max(0, Math.min(100, Math.round(updates.progress)))
      : existing.progress;
  const nextPosition =
    updates.lastWorkingPosition !== undefined
      ? updates.lastWorkingPosition
      : existing.last_working_position;
  const nextProblems =
    updates.problems !== undefined
      ? JSON.stringify(updates.problems)
      : existing.problems_json;
  const nextStatus = updates.status !== undefined ? updates.status : existing.status;

  db.prepare(
    `UPDATE projects
     SET name = ?, description = ?, context = ?, progress = ?, last_working_position = ?, problems_json = ?, status = ?, updated_at = ?
     WHERE id = ? AND owner_id = ?`
  ).run(
    nextName,
    nextDesc,
    nextContext,
    nextProgress,
    nextPosition,
    nextProblems,
    nextStatus,
    now,
    projectId,
    ownerId
  );

  return getProjectById(ownerId, projectId, db);
}

export function deleteProject(ownerId, projectId, db = getDatabase()) {
  const result = db
    .prepare('DELETE FROM projects WHERE id = ? AND owner_id = ?')
    .run(projectId, ownerId);
  return result.changes > 0;
}

export function getProjectConversations(ownerId, projectId, db = getDatabase()) {
  const existing = getProjectRow(ownerId, projectId, db);
  if (!existing) return null;

  const conversations = db
    .prepare(
      'SELECT id, title, source_tool, source_filename, mime_type, file_size, raw_char_count, message_count, created_at FROM conversations WHERE project_id = ? ORDER BY id DESC'
    )
    .all(projectId);

  const msgStmt = db.prepare(
    'SELECT id, message_index, role, content, timestamp_raw FROM messages WHERE conversation_id = ? ORDER BY message_index ASC'
  );

  return conversations.map((c) => ({
    ...c,
    messages: msgStmt.all(c.id),
  }));
}

export function getProjectLinks(ownerId, projectId, db = getDatabase()) {
  const existing = getProjectRow(ownerId, projectId, db);
  if (!existing) return null;

  return db
    .prepare(
      'SELECT id, conversation_id, title, url, domain, category, source_message_index, note, created_at FROM links WHERE project_id = ? ORDER BY id ASC'
    )
    .all(projectId);
}

export function persistConversationMemory(
  { ownerId, projectId, conversation, messages, memory, analysisRun },
  db = getDatabase()
) {
  return runInTransaction(db, () => {
    const now = new Date().toISOString();
    let targetProjectId = projectId;

    if (targetProjectId) {
      const existing = getProjectRow(ownerId, targetProjectId, db);
      if (!existing) {
        return null;
      }
    } else {
      const created = db
        .prepare(
          `INSERT INTO projects (owner_id, name, description, context, progress, last_working_position, problems_json, status, created_at, updated_at)
           VALUES (?, ?, ?, ?, 0, ?, ?, 'active', ?, ?)`
        )
        .run(
          ownerId,
          memory.projectName || conversation.title || 'Imported Project',
          memory.projectDescription ?? null,
          memory.projectContext ?? null,
          memory.lastWorkingPosition ?? null,
          JSON.stringify(memory.problems || []),
          now,
          now
        );
      targetProjectId = Number(created.lastInsertRowid);
    }

    const convResult = db
      .prepare(
        `INSERT INTO conversations (project_id, title, source_tool, source_filename, mime_type, file_size, raw_char_count, message_count, sha256, created_at)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`
      )
      .run(
        targetProjectId,
        conversation.title,
        conversation.sourceTool || 'Other AI',
        conversation.sourceFilename || null,
        conversation.mimeType || 'text/plain',
        conversation.fileSize || 0,
        conversation.rawCharCount || 0,
        messages.length,
        conversation.sha256 || null,
        now
      );
    const conversationId = Number(convResult.lastInsertRowid);

    const insertMsg = db.prepare(
      `INSERT INTO messages (conversation_id, project_id, message_index, role, content, timestamp_raw, created_at)
       VALUES (?, ?, ?, ?, ?, ?, ?)`
    );
    for (const msg of messages) {
      insertMsg.run(
        conversationId,
        targetProjectId,
        msg.message_index,
        msg.role,
        msg.content,
        msg.timestamp_raw || null,
        now
      );
    }

    // Deduplicate against existing project entries to prevent repeats when importing follow-up chats
    const existingGoals = new Set(
      db.prepare('SELECT LOWER(goal_text) AS g FROM project_goals WHERE project_id = ?').all(targetProjectId).map((r) => r.g)
    );
    const insertGoal = db.prepare(
      `INSERT INTO project_goals (project_id, conversation_id, goal_text, priority, source_message_index, created_at)
       VALUES (?, ?, ?, ?, ?, ?)`
    );
    for (const goal of memory.goals || []) {
      const text = typeof goal === 'string' ? goal : goal.text;
      if (!text || existingGoals.has(text.toLowerCase())) continue;
      existingGoals.add(text.toLowerCase());
      insertGoal.run(targetProjectId, conversationId, text, goal.priority || 'medium', goal.source_message_index ?? null, now);
    }

    const existingDecisions = new Set(
      db.prepare('SELECT LOWER(decision_text) AS d FROM decisions WHERE project_id = ?').all(targetProjectId).map((r) => r.d)
    );
    const insertDecision = db.prepare(
      `INSERT INTO decisions (project_id, conversation_id, decision_text, rationale, source_message_index, created_at)
       VALUES (?, ?, ?, ?, ?, ?)`
    );
    for (const dec of memory.decisions || []) {
      const text = typeof dec === 'string' ? dec : dec.text;
      if (!text || existingDecisions.has(text.toLowerCase())) continue;
      existingDecisions.add(text.toLowerCase());
      insertDecision.run(targetProjectId, conversationId, text, dec.rationale ?? null, dec.source_message_index ?? null, now);
    }

    const existingTasks = new Set(
      db.prepare('SELECT LOWER(title) AS t FROM tasks WHERE project_id = ?').all(targetProjectId).map((r) => r.t)
    );
    const insertTask = db.prepare(
      `INSERT INTO tasks (project_id, conversation_id, title, details, status, source_message_index, created_at, updated_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?)`
    );
    for (const task of memory.completedTasks || []) {
      const title = typeof task === 'string' ? task : task.title;
      if (!title || existingTasks.has(title.toLowerCase())) continue;
      existingTasks.add(title.toLowerCase());
      insertTask.run(targetProjectId, conversationId, title, task.details ?? null, 'completed', task.source_message_index ?? null, now, now);
    }
    for (const task of memory.pendingTasks || []) {
      const title = typeof task === 'string' ? task : task.title;
      if (!title || existingTasks.has(title.toLowerCase())) continue;
      existingTasks.add(title.toLowerCase());
      insertTask.run(targetProjectId, conversationId, title, task.details ?? null, 'pending', task.source_message_index ?? null, now, now);
    }

    const existingCode = new Set(
      db.prepare("SELECT LOWER(title) || ':' || SUBSTR(snippet, 1, 80) AS k FROM code_references WHERE project_id = ?").all(targetProjectId).map((r) => r.k)
    );
    const insertCode = db.prepare(
      `INSERT INTO code_references (project_id, conversation_id, title, language, file_path, snippet, source_message_index, created_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?)`
    );
    for (const ref of memory.codeReferences || []) {
      if (!ref?.snippet) continue;
      const key = `${String(ref.title || '').toLowerCase()}:${ref.snippet.slice(0, 80)}`;
      if (existingCode.has(key)) continue;
      existingCode.add(key);
      insertCode.run(
        targetProjectId,
        conversationId,
        ref.title || 'Code reference',
        ref.language || 'text',
        ref.file_path ?? null,
        ref.snippet,
        ref.source_message_index ?? null,
        now
      );
    }

    const existingLinks = new Set(
      db.prepare('SELECT url FROM links WHERE project_id = ?').all(targetProjectId).map((r) => r.url)
    );
    const insertLink = db.prepare(
      `INSERT INTO links (project_id, conversation_id, title, url, domain, category, source_message_index, note, created_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)`
    );
    for (const link of memory.links || []) {
      if (!link?.url || existingLinks.has(link.url)) continue;
      existingLinks.add(link.url);
      insertLink.run(
        targetProjectId,
        conversationId,
        link.title || link.domain,
        link.url,
        link.domain,
        link.category || 'Reference',
        link.source_message_index ?? null,
        link.note || 'Not read, access not checked',
        now
      );
    }

    // Recompute project metadata & progress
    const projRow = getProjectRow(ownerId, targetProjectId, db);
    const completedCount = db.prepare("SELECT COUNT(*) AS c FROM tasks WHERE project_id = ? AND status = 'completed'").get(targetProjectId).c;
    const pendingCount = db.prepare("SELECT COUNT(*) AS c FROM tasks WHERE project_id = ? AND status = 'pending'").get(targetProjectId).c;
    const progress = calculateProjectProgress(completedCount, pendingCount);

    const existingProblems = safeParseJsonArray(projRow.problems_json);
    const mergedProblems = [...new Set([...existingProblems, ...(memory.problems || [])])];

    db.prepare(
      `UPDATE projects
       SET description = COALESCE(NULLIF(description, ''), ?),
           context = COALESCE(NULLIF(context, ''), ?),
           last_working_position = COALESCE(?, last_working_position),
           problems_json = ?,
           progress = ?,
           updated_at = ?
       WHERE id = ? AND owner_id = ?`
    ).run(
      memory.projectDescription ?? null,
      memory.projectContext ?? null,
      memory.lastWorkingPosition ?? null,
      JSON.stringify(mergedProblems),
      progress,
      now,
      targetProjectId,
      ownerId
    );

    const runResult = db
      .prepare(
        `INSERT INTO analysis_runs (project_id, conversation_id, status, mode, model, stage, progress_percent, chunks_total, chunks_completed, error_message, raw_summary_json, started_at, completed_at)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`
      )
      .run(
        targetProjectId,
        conversationId,
        analysisRun.status,
        analysisRun.mode,
        analysisRun.model || null,
        analysisRun.stage,
        analysisRun.progressPercent ?? 100,
        analysisRun.chunksTotal ?? 1,
        analysisRun.chunksCompleted ?? 1,
        analysisRun.errorMessage || null,
        JSON.stringify(analysisRun.summary || {}),
        analysisRun.startedAt || now,
        now
      );

    return {
      projectId: targetProjectId,
      conversationId,
      analysisRunId: Number(runResult.lastInsertRowid),
      project: getProjectById(ownerId, targetProjectId, db),
    };
  });
}

export function createStandaloneAnalysisRun({ projectId = null, mode, model, stage = 'Reading conversation' }, db = getDatabase()) {
  const now = new Date().toISOString();
  const res = db
    .prepare(
      `INSERT INTO analysis_runs (project_id, status, mode, model, stage, progress_percent, started_at)
       VALUES (?, 'running', ?, ?, ?, 0, ?)`
    )
    .run(projectId, mode, model || null, stage, now);
  return Number(res.lastInsertRowid);
}

export function updateTaskStatus(ownerId, projectId, taskId, status, db = getDatabase()) {
  const proj = getProjectRow(ownerId, projectId, db);
  if (!proj) return null;
  const now = new Date().toISOString();
  const res = db
    .prepare('UPDATE tasks SET status = ?, updated_at = ? WHERE id = ? AND project_id = ?')
    .run(status, now, taskId, projectId);
  if (res.changes === 0) return null;
  const completedCount = db.prepare("SELECT COUNT(*) AS c FROM tasks WHERE project_id = ? AND status = 'completed'").get(projectId).c;
  const pendingCount = db.prepare("SELECT COUNT(*) AS c FROM tasks WHERE project_id = ? AND status = 'pending'").get(projectId).c;
  db.prepare('UPDATE projects SET progress = ?, updated_at = ? WHERE id = ?').run(
    calculateProjectProgress(completedCount, pendingCount),
    now,
    projectId
  );
  return getProjectById(ownerId, projectId, db);
}
