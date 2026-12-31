import { useEffect, useState } from 'react';
import { generateContinuationPrompt } from '../services/api';

type TargetAi = 'ChatGPT' | 'Claude' | 'Gemini' | 'Custom AI';

interface PromptViewProps {
  projectId: number;
  projectName: string;
  t: (k: string) => string;
  onBack: () => void;
  onToast: (msg: string) => void;
}

export function PromptView({ projectId, projectName, t, onBack, onToast }: PromptViewProps) {
  const [targetAi, setTargetAi] = useState<TargetAi>('ChatGPT');
  const [includeCode, setIncludeCode] = useState(true);
  const [includeLinks, setIncludeLinks] = useState(true);
  const [output, setOutput] = useState('');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    setLoading(true);
    setError(null);
    generateContinuationPrompt(projectId, {
      targetAi,
      includeCodeSnippets: includeCode,
      includeLinks,
    })
      .then((res) => {
        if (active) setOutput(res.prompt);
      })
      .catch((err) => {
        if (active) setError(err?.message || 'Failed to generate continuation prompt.');
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [projectId, targetAi, includeCode, includeLinks]);

  const handleCopy = async () => {
    try {
      await navigator.clipboard.writeText(output);
      onToast(t('Copied'));
    } catch {
      const textarea = document.getElementById('pm-prompt-out') as HTMLTextAreaElement | null;
      if (textarea) {
        textarea.select();
        document.execCommand('copy');
        onToast(t('Copied'));
      }
    }
  };

  const handleExport = (ext: 'txt' | 'md') => {
    if (!output) return;
    const blob = new Blob([output], { type: 'text/plain;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    const slug = projectName.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '') || 'project';
    link.download = `${slug}-continuation.${ext}`;
    link.click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  };

  return (
    <section className="scr blue">
      <button type="button" className="pill" onClick={onBack}>
        {t('Back')}
      </button>
      <h1 className="pm-h1">{t('Continuation Prompt')}</h1>
      <p className="sm">{projectName}</p>

      <select
        className="pm-select"
        aria-label={t('Target AI')}
        value={targetAi}
        onChange={(e) => setTargetAi(e.target.value as TargetAi)}
      >
        {(['ChatGPT', 'Claude', 'Gemini', 'Custom AI'] as const).map((ai) => (
          <option key={ai} value={ai}>
            {ai}
          </option>
        ))}
      </select>

      <div className="row">
        <label className="sm flex items-center gap-2 cursor-pointer">
          <input
            type="checkbox"
            checked={includeCode}
            onChange={(e) => setIncludeCode(e.target.checked)}
          />
          {t('Code References')}
        </label>
        <label className="sm flex items-center gap-2 cursor-pointer">
          <input
            type="checkbox"
            checked={includeLinks}
            onChange={(e) => setIncludeLinks(e.target.checked)}
          />
          {t('Important Links')}
        </label>
      </div>

      {error ? (
        <div className="card card-err">{error}</div>
      ) : (
        <textarea
          id="pm-prompt-out"
          className="pm-textarea"
          readOnly
          dir="ltr"
          value={loading ? t('Loading…') : output}
        />
      )}

      <button type="button" className="btn" disabled={!output || loading} onClick={handleCopy}>
        {t('Copy')}
      </button>
      <div className="row">
        <button
          type="button"
          className="pill pill-block"
          disabled={!output || loading}
          onClick={() => handleExport('txt')}
        >
          TXT ↓
        </button>
        <button
          type="button"
          className="pill pill-block"
          disabled={!output || loading}
          onClick={() => handleExport('md')}
        >
          Markdown ↓
        </button>
      </div>
    </section>
  );
}
