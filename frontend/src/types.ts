export interface FileDto {
  id: string;
  name: string;
  size: number;
  sha256: string;
  contentType: string;
  previewable: boolean;
  uploader: string | null;
  ownerDeviceId: string | null;
  createdAt: string;
  expiresAt: string | null;
  downloadUrl: string;
}

export interface FileListResponse {
  items: FileDto[];
  total: number;
  usedBytes: number;
  quotaBytes: number;
}

export interface UploadResponse {
  file: FileDto;
  deduplicated: boolean;
}

export interface ClipboardDto {
  id: string;
  type: 'text' | 'image';
  content: string | null;
  fileId: string | null;
  imageUrl: string | null;
  sender: string | null;
  ownerDeviceId: string | null;
  createdAt: string;
  expiresAt: string | null;
}

export interface LanAddress {
  ip: string;
  interfaceName: string;
  url: string;
}

export interface SystemInfo {
  hostName: string;
  port: number;
  authEnabled: boolean;
  addresses: LanAddress[];
  fileCount: number;
  usedBytes: number;
  quotaBytes: number;
  maxFileSizeBytes: number;
  onlineDevices: number;
}

export interface MeResponse {
  /** 单实例探测标识，固定为 "JFile" */
  app: string;
  authEnabled: boolean;
  paired: boolean;
  deviceId: string | null;
  deviceName: string | null;
  /** 主机（localhost）最高权限，不可撤销 */
  hostAdmin: boolean;
  canDeleteAll: boolean;
  canConfigure: boolean;
}

export interface AdminConfig {
  authEnabled: boolean;
  /** 0 表示不限 */
  maxFileSizeBytes: number;
  /** 0 表示不限 */
  totalQuotaBytes: number;
  defaultTtlSeconds: number;
  usedBytes: number;
  fileCount: number;
  dataDir: string;
  storageDir: string;
  defaultStorageDir: string;
  storageUsableBytes: number;
}

export interface StorageMigrationResult {
  previousDir: string;
  currentDir: string;
  copiedFiles: number;
  copiedBytes: number;
  skippedFiles: number;
  config: AdminConfig;
}

export interface DeviceDto {
  id: string;
  name: string | null;
  userAgent: string | null;
  createdAt: string;
  lastSeenAt: string;
  canDeleteAll: boolean;
  canConfigure: boolean;
}

export interface UploadTask {
  id: string;
  name: string;
  size: number;
  loaded: number;
  /** bytes per second, smoothed */
  speed: number;
  status: 'uploading' | 'done' | 'error' | 'cancelled';
  deduplicated?: boolean;
  error?: string;
  abort?: () => void;
}

export type TtlOption = 3600 | 86400 | 604800;
