import type {
  AdminConfig,
  ClipboardDto,
  DeviceDto,
  FileListResponse,
  MeResponse,
  StorageMigrationResult,
  SystemInfo,
  UploadResponse,
} from './types';

/**
 * 后端契约要点（与阶段二 Controller 严格对齐）：
 * - 写操作必须带防 CSRF 自定义头 X-JFile-Request；
 * - 上传是原始请求体（非 multipart），文件名放 X-File-Name（UTF-8 百分号编码），
 *   可选 X-Ttl-Seconds；
 * - 错误结构统一 { code, message }。
 */

export class ApiError extends Error {
  status: number;
  code: string;

  constructor(status: number, code: string, message: string) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

let unauthorizedHandler: (() => void) | null = null;

/** 注册 401 回调：会话失效时切回 PIN 配对页。 */
export function onUnauthorized(handler: () => void) {
  unauthorizedHandler = handler;
}

const MUTATING = new Set(['POST', 'PUT', 'PATCH', 'DELETE']);

async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const method = (init.method ?? 'GET').toUpperCase();
  const headers = new Headers(init.headers);
  if (MUTATING.has(method)) {
    headers.set('X-JFile-Request', '1');
  }
  if (init.body != null && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }
  const res = await fetch(path, { ...init, headers, credentials: 'same-origin' });
  if (res.status === 401) {
    unauthorizedHandler?.();
  }
  if (!res.ok) {
    throw await toApiError(res);
  }
  if (res.status === 204) {
    return undefined as T;
  }
  return (await res.json()) as T;
}

async function toApiError(res: Response): Promise<ApiError> {
  try {
    const body = (await res.json()) as { code?: string; message?: string };
    return new ApiError(res.status, body.code ?? 'ERROR', body.message ?? `请求失败 (${res.status})`);
  } catch {
    return new ApiError(res.status, 'ERROR', `请求失败 (${res.status})`);
  }
}

export const api = {
  me: () => request<MeResponse>('/api/v2/auth/me'),

  pair: (pin: string, deviceName: string) =>
    request<{ deviceName: string; expiresAt: string }>('/api/v2/auth/pair', {
      method: 'POST',
      body: JSON.stringify({ pin, deviceName }),
    }),

  /** 签发二维码配对令牌（每次调用轮换旧令牌）。 */
  qrToken: () => request<{ token: string; expiresAt: string }>('/api/v2/auth/qr-token'),

  /** 扫码自动配对：令牌来自二维码 URL 的 #pair= 片段。 */
  pairQr: (token: string, deviceName: string) =>
    request<{ deviceName: string; expiresAt: string }>('/api/v2/auth/pair-qr', {
      method: 'POST',
      body: JSON.stringify({ token, deviceName }),
    }),

  logout: () => request<void>('/api/v2/auth/logout', { method: 'POST' }),

  systemInfo: () => request<SystemInfo>('/api/v2/system/info'),

  listFiles: (q?: string) =>
    request<FileListResponse>(
      `/api/v2/files?limit=200${q ? `&q=${encodeURIComponent(q)}` : ''}`,
    ),

  deleteFile: (id: string) =>
    request<void>(`/api/v2/files/${encodeURIComponent(id)}`, { method: 'DELETE' }),

  listClipboard: (limit = 20) =>
    request<ClipboardDto[]>(`/api/v2/clipboard?limit=${limit}`),

  sendClipboardText: (content: string) =>
    request<ClipboardDto>('/api/v2/clipboard', {
      method: 'POST',
      body: JSON.stringify({ type: 'text', content }),
    }),

  sendClipboardImage: (fileId: string) =>
    request<ClipboardDto>('/api/v2/clipboard', {
      method: 'POST',
      body: JSON.stringify({ type: 'image', fileId }),
    }),

  deleteClipboard: (id: string) =>
    request<void>(`/api/v2/clipboard/${encodeURIComponent(id)}`, { method: 'DELETE' }),

  clearClipboard: () =>
    request<{ removed: number }>('/api/v2/clipboard', { method: 'DELETE' }),

  adminConfig: () => request<AdminConfig>('/api/v2/admin/config'),

  updateAdminConfig: (body: {
    maxFileSizeBytes?: number;
    totalQuotaBytes?: number;
    defaultTtlSeconds?: number;
  }) =>
    request<AdminConfig>('/api/v2/admin/config', {
      method: 'PUT',
      body: JSON.stringify(body),
    }),

  migrateStorageDir: (path: string) =>
    request<StorageMigrationResult>('/api/v2/admin/storage-dir', {
      method: 'POST',
      body: JSON.stringify({ path }),
    }),

  listDevices: () => request<DeviceDto[]>('/api/v2/admin/devices'),

  updateDevice: (
    id: string,
    body: { canDeleteAll?: boolean; canConfigure?: boolean; name?: string },
  ) =>
    request<DeviceDto>(`/api/v2/admin/devices/${encodeURIComponent(id)}`, {
      method: 'PATCH',
      body: JSON.stringify(body),
    }),

  kickDevice: (id: string) =>
    request<{ kicked: boolean }>(`/api/v2/admin/devices/${encodeURIComponent(id)}/kick`, {
      method: 'POST',
    }),

  forgetDevice: (id: string) =>
    request<{ forgotten: boolean }>(`/api/v2/admin/devices/${encodeURIComponent(id)}`, {
      method: 'DELETE',
    }),
};

export interface UploadProgress {
  loaded: number;
  total: number;
  /** bytes per second, exponentially smoothed */
  speed: number;
  /** seconds remaining, null when unknown */
  etaSeconds: number | null;
}

/**
 * 原始请求体上传（XMLHttpRequest 监听进度）。
 * 返回可取消的句柄；进度回调带平滑速率与 ETA。
 */
export function uploadFile(
  file: File,
  ttlSeconds: number,
  onProgress: (p: UploadProgress) => void,
): { promise: Promise<UploadResponse>; abort: () => void } {
  const xhr = new XMLHttpRequest();
  let lastTime = performance.now();
  let lastLoaded = 0;
  let smoothedSpeed = 0;

  const promise = new Promise<UploadResponse>((resolve, reject) => {
    xhr.open('POST', '/api/v2/files');
    xhr.withCredentials = true;
    xhr.setRequestHeader('X-JFile-Request', '1');
    xhr.setRequestHeader('X-File-Name', encodeURIComponent(file.name));
    xhr.setRequestHeader('X-Ttl-Seconds', String(ttlSeconds));
    xhr.setRequestHeader('Content-Type', 'application/octet-stream');

    xhr.upload.onprogress = (e) => {
      if (!e.lengthComputable) return;
      const now = performance.now();
      const dt = (now - lastTime) / 1000;
      if (dt >= 0.15) {
        const instant = (e.loaded - lastLoaded) / dt;
        smoothedSpeed = smoothedSpeed === 0 ? instant : smoothedSpeed * 0.7 + instant * 0.3;
        lastTime = now;
        lastLoaded = e.loaded;
      }
      const remaining = e.total - e.loaded;
      onProgress({
        loaded: e.loaded,
        total: e.total,
        speed: smoothedSpeed,
        etaSeconds: smoothedSpeed > 0 ? remaining / smoothedSpeed : null,
      });
    };

    xhr.onload = () => {
      if (xhr.status >= 200 && xhr.status < 300) {
        try {
          resolve(JSON.parse(xhr.responseText) as UploadResponse);
        } catch {
          reject(new ApiError(xhr.status, 'PARSE_ERROR', '服务器响应解析失败'));
        }
        return;
      }
      if (xhr.status === 401) {
        unauthorizedHandler?.();
      }
      let message = `上传失败 (${xhr.status})`;
      let code = 'UPLOAD_ERROR';
      try {
        const body = JSON.parse(xhr.responseText) as { code?: string; message?: string };
        if (body.message) message = body.message;
        if (body.code) code = body.code;
      } catch {
        // 保留默认文案
      }
      reject(new ApiError(xhr.status, code, message));
    };
    xhr.onerror = () => reject(new ApiError(0, 'NETWORK_ERROR', '网络连接中断，上传失败'));
    xhr.onabort = () => reject(new ApiError(0, 'ABORTED', '上传已取消'));
    xhr.send(file);
  });

  return { promise, abort: () => xhr.abort() };
}

/**
 * 复制文本：优先 Clipboard API（安全上下文），
 * 局域网 HTTP 下自动降级 execCommand 兜底。
 */
export async function copyText(text: string): Promise<boolean> {
  try {
    if (navigator.clipboard && window.isSecureContext) {
      await navigator.clipboard.writeText(text);
      return true;
    }
    throw new Error('clipboard api unavailable');
  } catch {
    const textarea = document.createElement('textarea');
    textarea.value = text;
    textarea.style.position = 'fixed';
    textarea.style.opacity = '0';
    document.body.appendChild(textarea);
    textarea.focus();
    textarea.select();
    let ok = false;
    try {
      ok = document.execCommand('copy');
    } catch {
      ok = false;
    }
    document.body.removeChild(textarea);
    return ok;
  }
}
