// Admin SDK bypasses client rules. Do not share the account or library project.
export function checkProject(project, host) {
  if (project === 'demo-echo-diag' && host === '127.0.0.1:18080') return;
  if (!host && /^echo-diag-[a-z0-9-]{1,19}[a-z0-9]$/.test(project)) return;
  throw Error('A dedicated diagnostics project or the isolated emulator is required');
}
