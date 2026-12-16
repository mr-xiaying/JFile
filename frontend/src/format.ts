export function formatBytes(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  const units = ['KB', 'MB', 'GB', 'TB'];
  let value = bytes / 1024;
  let unit = units[0];
  for (let i = 1; i < units.length && value >= 1024; i++) {
    value /= 1024;
    unit = units[i];
  }
  return `${value >= 100 ? value.toFixed(0) : value.toFixed(1)} ${unit}`;
}

export function formatSpeed(bytesPerSecond: number): string {
  if (bytesPerSecond <= 0) return '— MB/s';
  return `${(bytesPerSecond / 1024 / 1024).toFixed(1)} MB/s`;
}

export function formatEta(seconds: number | null): string {
  if (seconds == null || !Number.isFinite(seconds)) return 'ETA —';
  if (seconds < 1) return 'ETA <1s';
  if (seconds < 60) return `ETA ${Math.ceil(seconds)}s`;
  const minutes = Math.floor(seconds / 60);
  const rest = Math.ceil(seconds % 60);
  return `ETA ${minutes}m ${String(rest).padStart(2, '0')}s`;
}

/** 剩余有效期：如 6d 23h / 23h 05m / 42m / 已过期 */
export function formatRemaining(expiresAt: string | null, now: number): string {
  if (!expiresAt) return 'PERMANENT';
  const diff = new Date(expiresAt).getTime() - now;
  if (diff <= 0) return 'EXPIRED';
  const minutes = Math.floor(diff / 60000);
  const hours = Math.floor(minutes / 60);
  const days = Math.floor(hours / 24);
  if (days >= 1) return `${days}d ${String(hours % 24).padStart(2, '0')}h`;
  if (hours >= 1) return `${hours}h ${String(minutes % 60).padStart(2, '0')}m`;
  return `${Math.max(minutes, 1)}m`;
}

export function formatTime(iso: string): string {
  const d = new Date(iso);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
}
