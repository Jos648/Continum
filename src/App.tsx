import { useCallback, useEffect, useRef, useState, type ChangeEvent } from 'react';
import { NavIcon } from './components/Icons';
import { ProjectDetailView } from './components/ProjectDetailView';
import { PromptView } from './components/PromptView';
import { isRtlLang, LANGS, translate } from './i18n/translations';
import {
  analyzeConversations,
  createProject,
  deleteProject,
  fetchProjectDetail,
  fetchProjects,
  getHealth,
  importConversationFiles,
  toggleTaskStatus,
} from './services/api';
import type {
  AnalysisStage,
  HealthResponse,
  ImportedConversationPayload,
  ProjectDetail,
  ProjectSummary,
} from './types/memory';

type ViewName = 'home' | 'projects' | 'detail' | 'prompt' | 'import' | 'analysis' | 'settings';

interface UserPrefs {
  lang: string;
}

const DEFAULT_PREFS: UserPrefs = {
  lang: 'en',
};

const ANALYSIS_STAGE_NAMES = [
  'Reading conversation',
  'Extracting messages',
  'Identifying decisions',
  'Extracting code and links',
  'Detecting completed tasks',
  'Detecting pending tasks',
  'Building project memory',
];

function loadPrefs(): UserPrefs {
  try {
    const raw = JSON.parse(localStorage.getItem('pm_prefs') || '{}');
    return {
      lang: typeof raw.lang === 'string' && LANGS[raw.lang] ? raw.lang : 'en',
    };
  } catch {
    return DEFAULT_PREFS;
  }
}

export default function App() {
  const [prefs, setPrefs] = useState<UserPrefs>(() => loadPrefs());
  const [view, setView] = useState<ViewName>('home');

  // Backend health state
  const [health, setHealth] = useState<HealthResponse | null>(null);
  const [healthError, setHealthError] = useState<string | null>(null);

  // Projects state from SQLite
  const [projects, setProjects] = useState<ProjectSummary[]>([]);
  const [projectsLoading, setProjectsLoading] = useState(false);
  const [projectsError, setProjectsError] = useState<string | null>(null);

  // Selected project detail
  const [selectedProjectId, setSelectedProjectId] = useState<number | null>(null);
  const [projectDetail, setProjectDetail] = useState<ProjectDetail | null>(null);
  const [detailLoading, setDetailLoading] = useState(false);
  const [detailError, setDetailError] = useState<string | null>(null);

  // Import & local analysis state
  const [files, setFiles] = useState<File[]>([]);
  const [targetProjectId, setTargetProjectId] = useState<string>('');
  const [analysisStages, setAnalysisStages] = useState<AnalysisStage[]>([]);
  const [analysisState, setAnalysisState] = useState<'idle' | 'running' | 'completed' | 'partial' | 'error'>('idle');
  const [analysisError, setAnalysisError] = useState<string | null>(null);
  const [analysisResultProjectId, setAnalysisResultProjectId] = useState<number | null>(null);
  const [analysisPercent, setAnalysisPercent] = useState(0);

  // UI overlays
  const [toast, setToast] = useState<string | null>(null);
  const toastTimer = useRef<number | null>(null);
  const [langModalOpen, setLangModalOpen] = useState(false);
  const [langQuery, setLangQuery] = useState('');
  const [newProjectModalOpen, setNewProjectModalOpen] = useState(false);
  const [newProjectName, setNewProjectName] = useState('');
  const [newProjectDesc, setNewProjectDesc] = useState('');
  const [creatingProject, setCreatingProject] = useState(false);
  const [deleteModalOpen, setDeleteModalOpen] = useState(false);
  const [deletingProject, setDeletingProject] = useState(false);

  const t = useCallback((key: string) => translate(prefs.lang, key), [prefs.lang]);

  const showToast = useCallback((msg: string) => {
    setToast(msg);
    if (toastTimer.current) window.clearTimeout(toastTimer.current);
    toastTimer.current = window.setTimeout(() => setToast(null), 2600);
  }, []);

  useEffect(() => {
    try {
      localStorage.setItem('pm_prefs', JSON.stringify(prefs));
    } catch {
      // ignore storage quota errors
    }
    document.documentElement.lang = prefs.lang;
    document.documentElement.dir = isRtlLang(prefs.lang) ? 'rtl' : 'ltr';
  }, [prefs]);

  const refreshHealth = useCallback(async () => {
    try {
      setHealthError(null);
      const data = await getHealth();
      setHealth(data);
    } catch (err: any) {
      setHealthError(err?.message || 'Backend unavailable');
    }
  }, []);

  const refreshProjects = useCallback(async () => {
    setProjectsLoading(true);
    setProjectsError(null);
    try {
      const data = await fetchProjects();
      setProjects(Array.isArray(data?.projects) ? data.projects : []);
    } catch (err: any) {
      setProjectsError(err?.message || 'Failed to load projects.');
    } finally {
      setProjectsLoading(false);
    }
  }, []);

  const loadProjectDetail = useCallback(async (id: number) => {
    setSelectedProjectId(id);
    setView('detail');
    setDetailLoading(true);
    setDetailError(null);
    try {
      const data = await fetchProjectDetail(id);
      if (!data?.project) {
        throw new Error('Failed to load project memory.');
      }
      setProjectDetail(data.project);
    } catch (err: any) {
      setProjectDetail(null);
      setDetailError(err?.message || 'Failed to load project memory.');
    } finally {
      setDetailLoading(false);
    }
  }, []);

  useEffect(() => {
    refreshHealth();
    refreshProjects();
  }, [refreshHealth, refreshProjects]);

  const handleFileSelect = (event: ChangeEvent<HTMLInputElement>) => {
    const selected = Array.from(event.target.files || []);
    const accepted: File[] = [];
    for (const file of selected) {
      const validExt = /\.(pdf|json|txt|md|markdown|html?)$/i.test(file.name);
      if (validExt && file.size <= 20 * 1024 * 1024) {
        accepted.push(file);
      } else {
        showToast(t('Unsupported or too large (max 20 MB)'));
      }
    }
    if (accepted.length > 0) {
      setFiles((prev) => [...prev, ...accepted]);
    }
    event.target.value = '';
  };

  const runAnalysis = async (mode: 'local' | 'parse-only' = 'local') => {
    setView('analysis');
    setAnalysisState('running');
    setAnalysisError(null);
    setAnalysisResultProjectId(null);
    setAnalysisPercent(14);
    setAnalysisStages(
      ANALYSIS_STAGE_NAMES.map((name, idx) => ({
        name,
        status: idx === 0 ? 'running' : 'pending',
      }))
    );

    try {
      const imported = await importConversationFiles(files);
      if (!imported || !Array.isArray(imported.conversations) || imported.conversations.length === 0) {
        throw new Error('Import response did not include any conversations.');
      }
      const conversations: ImportedConversationPayload[] = imported.conversations;
      setAnalysisPercent(45);
      setAnalysisStages(
        ANALYSIS_STAGE_NAMES.map((name, idx) => ({
          name,
          status: idx <= 1 ? 'completed' : idx === 2 ? 'running' : 'pending',
          detail:
            idx === 0
              ? `${imported.count ?? conversations.length} file(s)`
              : idx === 1
              ? `${imported.summary?.totalMessages ?? 0} message(s)`
              : undefined,
        }))
      );

      const result = await analyzeConversations({
        projectId: targetProjectId ? Number(targetProjectId) : null,
        mode,
        conversations,
      });
      if (!result || !result.project) {
        throw new Error('Analysis response did not include a saved project.');
      }

      setAnalysisStages(result.stages || []);
      setAnalysisPercent(100);
      setAnalysisState(result.status === 'partial' ? 'partial' : 'completed');
      setAnalysisResultProjectId(result.projectId);
      setProjectDetail(result.project);
      setFiles([]);
      await Promise.all([refreshProjects(), refreshHealth()]);
    } catch (err: any) {
      setAnalysisState('error');
      setAnalysisError(err?.message || 'Conversation analysis failed.');
      setAnalysisStages((prev) =>
        prev.map((s) => (s.status === 'running' ? { ...s, status: 'failed', detail: err?.message } : s))
      );
    }
  };

  const handleCreateProject = async () => {
    const trimmed = newProjectName.trim();
    if (!trimmed) return;
    setCreatingProject(true);
    try {
      const created = await createProject({
        name: trimmed,
        description: newProjectDesc.trim() || undefined,
      });
      if (!created?.project) {
        throw new Error('Failed to create project');
      }
      const { project } = created;
      setNewProjectModalOpen(false);
      setNewProjectName('');
      setNewProjectDesc('');
      showToast(t('Saved'));
      await Promise.all([refreshProjects(), refreshHealth()]);
      setSelectedProjectId(project.id);
      setProjectDetail(project);
      setView('detail');
    } catch (err: any) {
      showToast(err?.message || 'Failed to create project');
    } finally {
      setCreatingProject(false);
    }
  };

  const handleDeleteProject = async () => {
    if (!selectedProjectId) return;
    setDeletingProject(true);
    try {
      await deleteProject(selectedProjectId);
      setDeleteModalOpen(false);
      setProjectDetail(null);
      setSelectedProjectId(null);
      showToast(t('Deleted'));
      await Promise.all([refreshProjects(), refreshHealth()]);
      setView('projects');
    } catch (err: any) {
      showToast(err?.message || 'Delete failed');
    } finally {
      setDeletingProject(false);
    }
  };

  const handleToggleTask = async (taskId: number, nextStatus: 'completed' | 'pending') => {
    if (!selectedProjectId) return;
    try {
      const { project } = await toggleTaskStatus(selectedProjectId, taskId, nextStatus);
      setProjectDetail(project);
      refreshProjects();
    } catch (err: any) {
      showToast(err?.message || 'Failed to update task');
    }
  };

  const filteredLangs = Object.entries(LANGS).filter(([, name]) =>
    name.toLowerCase().includes(langQuery.toLowerCase())
  );

  const totalProjects = health?.database?.projects ?? projects.length;
  const totalConversations = health?.database?.conversations ?? 0;
  const lastActivityLabel = health?.database?.lastActivity
    ? health.database.lastActivity.slice(0, 10)
    : t('No activity yet');

  const formatBytes = (bytes: number) => {
    if (bytes < 1024) return `${bytes} B`;
    if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
    return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
  };

  return (
    <div id="pm-app">
      {toast && (
        <div className="pm-toast" role="status">
          {toast}
        </div>
      )}

      {view === 'home' && (
        <section key="home" className="scr blue">
          <div>
            <h1 className="pm-h1">{t('Hello, Developer')}</h1>
            <p className="sm">{t('Your projects never lose their memory.')}</p>
          </div>

          <div className="ring">
            <span className="sm">{t('Total Projects')}</span>
            <strong>{totalProjects}</strong>
            <span className="sm">
              {t('Imported Conversations')}: {totalConversations}
            </span>
          </div>

          <div className="sheet">
            <div className="row">
              <small className="sm">
                {t('Last Activity')}: {lastActivityLabel}
              </small>
              <small className="sm">
                <span className={`status-dot ${healthError ? 'dot-err' : 'dot-ok'}`} />
                {healthError ? t('Backend unavailable') : t('Local mode')}
              </small>
            </div>

            {healthError && (
              <div className="card card-err">
                <div className="row">
                  <small>{healthError}</small>
                  <button type="button" className="pm-btn-reset sm" onClick={refreshHealth}>
                    {t('Retry')}
                  </button>
                </div>
              </div>
            )}

            <button
              type="button"
              className="btn"
              onClick={() => {
                setTargetProjectId('');
                setView('import');
              }}
            >
              {t('Import Conversation')}
            </button>

            <h2 className="pm-h2">{t('Recent Projects')}</h2>
            {projectsLoading ? (
              <div className="card">{t('Loading…')}</div>
            ) : projects.length === 0 ? (
              <div className="card">
                <p className="sm">{t('No projects yet. Create one or import a conversation.')}</p>
              </div>
            ) : (
              projects.slice(0, 3).map((p) => (
                <button
                  type="button"
                  className="card"
                  key={p.id}
                  onClick={() => loadProjectDetail(p.id)}
                >
                  <span className="row">
                    <b>{p.name}</b>
                    <span>{p.progress}%</span>
                  </span>
                  <small>{p.description || p.context || `${p.conversation_count} ${t('conversations')}`}</small>
                  <br />
                  <small className="sm">{p.updated_at.slice(0, 10)}</small>
                  <div className="bar">
                    <i style={{ width: `${p.progress}%` }} />
                  </div>
                </button>
              ))
            )}
          </div>
        </section>
      )}

      {view === 'projects' && (
        <section key="projects" className="scr white">
          <h1 className="pm-h1">{t('Projects')}</h1>
          {projectsLoading && <div className="card">{t('Loading…')}</div>}
          {projectsError && (
            <div className="card card-err">
              <div className="row">
                <small>{projectsError}</small>
                <button type="button" className="pm-btn-reset sm" onClick={refreshProjects}>
                  {t('Retry')}
                </button>
              </div>
            </div>
          )}
          {!projectsLoading && !projectsError && projects.length === 0 && (
            <div className="card">
              <p className="sm">{t('No projects yet. Create one or import a conversation.')}</p>
            </div>
          )}
          {projects.map((p) => (
            <button
              type="button"
              className="card"
              key={p.id}
              onClick={() => loadProjectDetail(p.id)}
            >
              <span className="row">
                <b>{p.name}</b>
                <span>{p.progress}%</span>
              </span>
              <small>
                {p.description ||
                  `${p.conversation_count} ${t('conversations')} · ${p.completed_tasks_count}/${
                    p.completed_tasks_count + p.pending_tasks_count
                  }`}
              </small>
              <br />
              <small className="sm">{p.updated_at.slice(0, 10)}</small>
              <div className="bar">
                <i style={{ width: `${p.progress}%` }} />
              </div>
            </button>
          ))}

          <div className="sp" />
          <button
            type="button"
            className="btn"
            onClick={() => {
              setNewProjectName('');
              setNewProjectDesc('');
              setNewProjectModalOpen(true);
            }}
          >
            {t('Create Project')}
          </button>
        </section>
      )}

      {view === 'detail' && (
        <ProjectDetailView
          project={projectDetail}
          loading={detailLoading}
          error={detailError}
          t={t}
          onBack={() => {
            refreshProjects();
            setView('projects');
          }}
          onRetry={() => {
            if (selectedProjectId) loadProjectDetail(selectedProjectId);
          }}
          onImportToProject={() => {
            if (selectedProjectId) setTargetProjectId(String(selectedProjectId));
            setView('import');
          }}
          onToggleTask={handleToggleTask}
          onOpenPrompt={() => setView('prompt')}
          onDeleteRequest={() => setDeleteModalOpen(true)}
        />
      )}

      {view === 'prompt' && projectDetail && (
        <PromptView
          projectId={projectDetail.id}
          projectName={projectDetail.name}
          t={t}
          onBack={() => setView('detail')}
          onToast={showToast}
        />
      )}

      {view === 'import' && (
        <section key="import" className="scr blue">
          <h1 className="pm-h1 c">{t('Import Conversation')}</h1>

          <label className="sm" htmlFor="pm-target-project">
            {t('Target Project')}
          </label>
          <select
            id="pm-target-project"
            className="pm-select"
            value={targetProjectId}
            onChange={(e) => setTargetProjectId(e.target.value)}
          >
            <option value="">{t('Create new project from import')}</option>
            {projects.map((p) => (
              <option key={p.id} value={String(p.id)}>
                {p.name}
              </option>
            ))}
          </select>

          <label
            className="opt c"
            style={{ flexDirection: 'column', padding: '32px 18px', justifyContent: 'center' }}
          >
            <NavIcon name="imp" />
            <b>{t('Choose files')}</b>
            <small>PDF · JSON · TXT · MD · HTML (max 20 MB)</small>
            <input
              id="pm-file-input"
              type="file"
              multiple
              accept=".pdf,.json,.txt,.md,.markdown,.html,.htm"
              hidden
              onChange={handleFileSelect}
            />
          </label>

          {files.map((file, idx) => (
            <div className="card row" key={`${file.name}-${idx}`}>
              <span>
                <b>{file.name}</b>
                <br />
                <small className="sm">{(file.size / 1024).toFixed(1)} KB</small>
              </span>
              <button
                type="button"
                className="pill"
                aria-label={`${t('Remove')} ${file.name}`}
                onClick={() => setFiles((prev) => prev.filter((_, i) => i !== idx))}
              >
                {t('Remove')}
              </button>
            </div>
          ))}

          <div className="sp" />
          <button
            type="button"
            className="btn"
            disabled={files.length === 0}
            onClick={() => runAnalysis('local')}
          >
            {t('Analyze Conversation')}
          </button>
          <button
            type="button"
            className="link"
            disabled={files.length === 0}
            onClick={() => runAnalysis('parse-only')}
          >
            {t('Save parsed structure only')}
          </button>
        </section>
      )}

      {view === 'analysis' && (
        <section key="analysis" className="scr blue">
          <div
            className={`ring ${
              analysisState === 'error'
                ? 'ring-err'
                : analysisState === 'running'
                ? 'ring-active'
                : ''
            }`}
          >
            <strong>{analysisPercent}%</strong>
            <span className="sm">
              {analysisState === 'running'
                ? t('Loading…')
                : analysisState === 'completed'
                ? t('Analysis complete')
                : analysisState === 'partial'
                ? t('Partial memory saved')
                : t('Analysis stopped')}
            </span>
          </div>

          {analysisError && (
            <div className="card card-err" role="alert">
              {analysisError}
            </div>
          )}

          {analysisStages.map((stage) => {
            const symbol =
              stage.status === 'completed'
                ? '✓'
                : stage.status === 'failed'
                ? '!'
                : stage.status === 'running'
                ? '…'
                : '○';
            return (
              <div
                key={stage.name}
                className="pill pill-block pill-static"
                style={{ opacity: stage.status === 'pending' || stage.status === 'skipped' ? 0.55 : 1 }}
              >
                <span>{symbol}</span>
                <span>
                  {t(stage.name)}
                  {stage.detail ? ` — ${stage.detail}` : ''}
                </span>
              </div>
            );
          })}

          <div className="sp" />

          {(analysisState === 'completed' || analysisState === 'partial') && analysisResultProjectId && (
            <button
              type="button"
              className="btn"
              onClick={() => loadProjectDetail(analysisResultProjectId)}
            >
              {t('View Project')}
            </button>
          )}

          {analysisState !== 'running' && (
            <button type="button" className="link" onClick={() => setView('import')}>
              {t('Back')}
            </button>
          )}
        </section>
      )}

      {view === 'settings' && (
        <section key="settings" className="scr white">
          <h1 className="pm-h1">{t('Settings')}</h1>

          <button
            type="button"
            className="card row"
            onClick={() => {
              setLangQuery('');
              setLangModalOpen(true);
            }}
          >
            <b>{t('Language')}</b>
            <small className="sm">{LANGS[prefs.lang]}</small>
          </button>

          <div className="card">
            <b>{t('Local mode')}</b>
            <br />
            <small className="sm">{t('Works locally without API keys or external providers.')}</small>
          </div>

          <div className="card">
            <b>{t('Storage')}</b>
            <br />
            <small className="sm">
              {t('Backend database')}: SQLite ({formatBytes(health?.database?.fileSizeBytes || 0)}) ·{' '}
              {health?.database?.projects ?? 0} {t('projects')} · {health?.database?.conversations ?? 0}{' '}
              {t('conversations')} · {health?.database?.messages ?? 0} {t('messages')}
            </small>
          </div>

          <div className="card">
            <b>{t('About')}</b>
            <br />
            <small className="sm">
              Project Memory {health?.version || '1.2.0'} · {t('Single-user prototype')} ({health?.authMode || 'local'})
            </small>
          </div>
        </section>
      )}

      <nav className="pm-nav" aria-label={t('Main navigation')}>
        {(
          [
            ['home', 'Home', 'home'],
            ['projects', 'Projects', 'proj'],
            ['import', 'Import', 'imp'],
            ['settings', 'Settings', 'set'],
          ] as const
        ).map(([targetView, label, iconName]) => (
          <button
            type="button"
            key={targetView}
            className={
              view === targetView ||
              (targetView === 'projects' && (view === 'detail' || view === 'prompt'))
                ? 'on'
                : ''
            }
            aria-current={view === targetView ? 'page' : undefined}
            onClick={() => {
              if (targetView === 'projects' || targetView === 'home') {
                refreshProjects();
                refreshHealth();
              }
              setView(targetView);
            }}
          >
            {iconName === 'imp' ? (
              <span className="imp-icon">
                <NavIcon name="imp" />
              </span>
            ) : (
              <NavIcon name={iconName} />
            )}
            <span>{t(label)}</span>
          </button>
        ))}
      </nav>

      {langModalOpen && (
        <div
          className="pm-modal-backdrop"
          role="dialog"
          aria-modal="true"
          aria-label={t('Language')}
          onClick={(e) => {
            if (e.target === e.currentTarget) setLangModalOpen(false);
          }}
        >
          <div className="sheet">
            <div className="row">
              <h2 className="pm-h2">{t('Language')}</h2>
              <button type="button" className="pm-btn-reset" aria-label={t('Close')} onClick={() => setLangModalOpen(false)}>
                ✕
              </button>
            </div>
            <input
              type="search"
              className="pm-input"
              placeholder={t('Search')}
              value={langQuery}
              onChange={(e) => setLangQuery(e.target.value)}
            />
            {filteredLangs.map(([code, name]) => (
              <button
                type="button"
                key={code}
                className="card row"
                onClick={() => {
                  setPrefs((prev) => ({ ...prev, lang: code }));
                  setLangModalOpen(false);
                }}
              >
                <span>{name}</span>
                <span>{prefs.lang === code ? '✓' : ''}</span>
              </button>
            ))}
          </div>
        </div>
      )}

      {newProjectModalOpen && (
        <div
          className="pm-modal-backdrop"
          role="dialog"
          aria-modal="true"
          aria-label={t('Create Project')}
          onClick={(e) => {
            if (e.target === e.currentTarget) setNewProjectModalOpen(false);
          }}
        >
          <div className="sheet">
            <div className="row">
              <h2 className="pm-h2">{t('Create Project')}</h2>
              <button
                type="button"
                className="pm-btn-reset"
                aria-label={t('Close')}
                onClick={() => setNewProjectModalOpen(false)}
              >
                ✕
              </button>
            </div>
            <input
              type="text"
              className="pm-input"
              maxLength={120}
              placeholder={t('Project name')}
              value={newProjectName}
              onChange={(e) => setNewProjectName(e.target.value)}
              onKeyDown={(e) => {
                if (e.key === 'Enter') handleCreateProject();
              }}
            />
            <input
              type="text"
              className="pm-input"
              maxLength={300}
              placeholder={t('Project Overview')}
              value={newProjectDesc}
              onChange={(e) => setNewProjectDesc(e.target.value)}
            />
            <button
              type="button"
              className="btn"
              disabled={!newProjectName.trim() || creatingProject}
              onClick={handleCreateProject}
            >
              {creatingProject ? t('Loading…') : t('Create Project')}
            </button>
          </div>
        </div>
      )}

      {deleteModalOpen && (
        <div
          className="pm-modal-backdrop"
          role="dialog"
          aria-modal="true"
          aria-label={t('Delete Project')}
          onClick={(e) => {
            if (e.target === e.currentTarget) setDeleteModalOpen(false);
          }}
        >
          <div className="sheet">
            <h2 className="pm-h2">{t('Delete Project')}</h2>
            <p className="sm">
              <strong>{projectDetail?.name}</strong> — {t('All linked conversations, messages, tasks, code references, and links will be deleted.')}
            </p>
            <button
              type="button"
              className="btn btn-danger"
              disabled={deletingProject}
              onClick={handleDeleteProject}
            >
              {deletingProject ? t('Loading…') : t('Confirm Delete')}
            </button>
            <button type="button" className="link" onClick={() => setDeleteModalOpen(false)}>
              {t('Cancel')}
            </button>
          </div>
        </div>
      )}
    </div>
  );
}
