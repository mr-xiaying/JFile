export interface FileDto {
  id: string;
  name: string;
  size: number;
  sha256: string;
  contentType: string;
  previewable: boolean;
  uploader: string | null;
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
  authEnabled: boolean;
  paired: boolean;
  deviceName: string | null;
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
