import { useState } from 'react';
import { isSafeHttpUrl } from '../services/api';
import type { ProjectDetail } from '../types/memory';

interface ProjectDetailProps {
  project: ProjectDetail | null;
  loading: boolean;
  error: string | null;
  t: (k: string) => string;
  onBack: () => void;
  onRetry: () => void;
  onOpenPrompt: () => void;
  onToggleTask: (taskId: number, nextStatus: 'completed' | 'pending') => void;
  onDeleteRequest: () => void;
  onImportToProject: () => void;
}

export function ProjectDetailView({
  project,
  loading,
  error,
  t,
  onBack,
  onRetry,
  onOpenPrompt,
  onToggleTask,
  onDeleteRequest,
  onImportToProject,
}: ProjectDetailProps) {
  const [expandedCode, setExpandedCode] = useState<number | null>(null);

  if (loading) {
    return (
      <section className="scr white">
        <button type="button" className="pill" onClick={onBack}>
          {t('Back')}
        </button>
        <div className="card">{t('Loading…')}</div>
      </section>
    );
  }

  if (error || !project) {
    return (
      <section className="scr white">
        <button type="button" className="pill" onClick={onBack}>
          {t('Back')}
        </button>
        <div className="card card-err">{error || 'Project not found.'}</div>
        <button type="button" className="btn" onClick={onRetry}>
          {t('Retry')}
        </button>
      </section>
    );
  }

  const hasAnyExtracted =
    project.goals.length > 0 ||
    project.decisions.length > 0 ||
    project.completedTasks.length > 0 ||
    project.pendingTasks.length > 0 ||
    project.codeReferences.length > 0 ||
    project.links.length > 0 ||
    project.problems.length > 0 ||
    project.conversations.length > 0;

  return (
    <section className="scr white">
      <div className="row">
        <button type="button" className="pill" onClick={onBack}>
          {t('Back')}
        </button>
        <button
          type="button"
          className="pill"
          aria-label={t('Import Conversation')}
          onClick={onImportToProject}
        >
          + {t('Import')}
        </button>
      </div>

      <h1 className="pm-h1">{project.name}</h1>

      <h2 className="pm-h2">{t('Project Overview')}</h2>
      <div className="card">
        <div className="row">
          <span>{project.description || project.context || 'No project overview yet.'}</span>
          <strong>{project.progress}%</strong>
        </div>
        <div className="bar">
          <i style={{ width: `${project.progress}%` }} />
        </div>
      </div>

      {!hasAnyExtracted && (
        <div className="card">
          <p className="sm">{t('No extracted items yet.')}</p>
        </div>
      )}

      {project.goals.length > 0 && (
        <>
          <h2 className="pm-h2">{t('Main Objectives')}</h2>
          {project.goals.map((g) => (
            <div className="card" key={g.id}>
              <div>{g.goal_text}</div>
              <small className="sm">
                Priority: {g.priority}
                {g.source_message_index ? ` · message #${g.source_message_index}` : ''}
              </small>
            </div>
          ))}
        </>
      )}

      {project.decisions.length > 0 && (
        <>
          <h2 className="pm-h2">{t('Important Decisions')}</h2>
          {project.decisions.map((d) => (
            <div className="card" key={d.id}>
              <div>{d.decision_text}</div>
              {d.rationale && <small className="sm">{d.rationale}</small>}
              {d.source_message_index && (
                <div>
                  <small className="sm">message #{d.source_message_index}</small>
                </div>
              )}
            </div>
          ))}
        </>
      )}

      {project.completedTasks.length > 0 && (
        <>
          <h2 className="pm-h2">{t('Completed Tasks')}</h2>
          {project.completedTasks.map((task) => (
            <button
              type="button"
              className="task-row"
              key={task.id}
              onClick={() => onToggleTask(task.id, 'pending')}
              aria-label={`Mark "${task.title}" pending`}
            >
              <span aria-hidden="true">✓</span>
              <span>
                <strong>{task.title}</strong>
                {task.details && (
                  <>
                    <br />
                    <small className="sm">{task.details}</small>
                  </>
                )}
              </span>
            </button>
          ))}
        </>
      )}

      {project.pendingTasks.length > 0 && (
        <>
          <h2 className="pm-h2">{t('Pending Tasks')}</h2>
          {project.pendingTasks.map((task) => (
            <button
              type="button"
              className="task-row"
              key={task.id}
              onClick={() => onToggleTask(task.id, 'completed')}
              aria-label={`Mark "${task.title}" completed`}
            >
              <span aria-hidden="true">○</span>
              <span>
                <strong>{task.title}</strong>
                {task.details && (
                  <>
                    <br />
                    <small className="sm">{task.details}</small>
                  </>
                )}
              </span>
            </button>
          ))}
        </>
      )}

      {project.problems.length > 0 && (
        <>
          <h2 className="pm-h2">{t('Problems & Unresolved Issues')}</h2>
          {project.problems.map((prob, idx) => (
            <div className="card card-warn" key={`${idx}-${prob.slice(0, 20)}`}>
              {prob}
            </div>
          ))}
        </>
      )}

      {project.codeReferences.length > 0 && (
        <>
          <h2 className="pm-h2">{t('Code References')}</h2>
          {project.codeReferences.map((ref) => (
            <div className="card" key={ref.id}>
              <div className="row">
                <strong>{ref.title}</strong>
                <button
                  type="button"
                  className="sm pm-btn-reset"
                  onClick={() => setExpandedCode(expandedCode === ref.id ? null : ref.id)}
                >
                  {expandedCode === ref.id ? t('Hide') : ref.language}
                </button>
              </div>
              {ref.file_path && <small className="sm">{ref.file_path}</small>}
              {expandedCode === ref.id && <pre className="code-pre">{ref.snippet}</pre>}
            </div>
          ))}
        </>
      )}

      {project.links.length > 0 && (
        <>
          <h2 className="pm-h2">{t('Important Links')}</h2>
          {project.links.map((link) => (
            <div className="card" key={link.id}>
              {isSafeHttpUrl(link.url) ? (
                <a
                  href={link.url}
                  target="_blank"
                  rel="noopener noreferrer"
                  style={{ color: '#0a72d9', fontWeight: 600 }}
                >
                  {link.title}
                </a>
              ) : (
                <strong>{link.title}</strong>
              )}
              <div>
                <small className="sm">
                  {link.domain} · {link.category}
                  {link.source_message_index ? ` · ${t('message')} #${link.source_message_index}` : ''}
                  {link.note ? ` · ${link.note}` : ''}
                </small>
              </div>
            </div>
          ))}
        </>
      )}

      {project.conversations.length > 0 && (
        <>
          <h2 className="pm-h2">{t('Conversation History')}</h2>
          {project.conversations.map((conv) => (
            <div className="card" key={conv.id}>
              <strong>{conv.title}</strong>
              <div>
                <small className="sm">
                  {conv.source_tool} · {conv.message_count} {t('messages')}
                  {conv.source_filename ? ` · ${conv.source_filename}` : ''}
                </small>
              </div>
            </div>
          ))}
        </>
      )}

      {project.last_working_position && (
        <>
          <h2 className="pm-h2">{t('Last Position')}</h2>
          <div className="card">{project.last_working_position}</div>
        </>
      )}

      <button type="button" className="btn" onClick={onOpenPrompt}>
        {t('Continuation Prompt')}
      </button>

      <button type="button" className="pill pill-block" onClick={onDeleteRequest}>
        {t('Delete Project')}
      </button>
    </section>
  );
}
