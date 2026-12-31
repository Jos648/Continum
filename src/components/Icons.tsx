export function NavIcon({ name }: { name: 'home' | 'proj' | 'imp' | 'set' }) {
  const paths: Record<string, string> = {
    home: 'M3 11l9-8 9 8v10H3z',
    proj: 'M3 6h7l2 3h9v11H3z',
    imp: 'M12 5v14M5 12h14',
    set: 'M4 7h16M4 17h16M9 4v6M15 14v6',
  };
  return (
    <svg
      viewBox="0 0 24 24"
      width="22"
      height="22"
      fill="none"
      stroke="currentColor"
      strokeWidth="2"
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
    >
      <path d={paths[name]} />
    </svg>
  );
}
