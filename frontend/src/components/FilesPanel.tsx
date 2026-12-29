import { useEffect, useRef, useState } from 'react';
import {
  Download,
  Eye,
  File,
  FileArchive,
  FileText,
  Film,
  Image as ImageIcon,
  Link2,
  Music,
  Search,
  Trash2,
  Upload,
  X,
} from 'lucide-react';
import type { FileDto, TtlOption, UploadTask } from '../types';
import { copyText } from '../api';
import { formatBytes, formatEta, formatRemaining, formatSpeed, formatTime } from '../format';

interface Props {
  files: FileDto[];
  total: number;
  uploads: UploadTask[];
  ttl: TtlOption;
  onTtlChange: (ttl: TtlOption) => void;
  onPickFiles: (files: File[]) => void;
  onDelete: (file: FileDto) => void;
  /** 当前设备能否删这个文件（主机 / can_delete_all / 自己上传的） */
  canDelete: (file: FileDto) => boolean;
  onPreview: (file: FileDto) => void;
  toast: (kind: 'success' | 'error', message: string) => void;
}

const TTL_OPTIONS: Array<{ value: TtlOption; label: string }> = [
  { value: 3600, label: '1 小时' },
  { value: 86400, label: '24 小时' },
  { value: 604800, label: '7 天' },
];

export default function FilesPanel({
  files,
  total,
  uploads,
  ttl,
  onTtlChange,
  onPickFiles,
  onDelete,
  canDelete,
  onPreview,
  toast,
}: Props) {
  const inputRef = useRef<HTMLInputElement>(null);
  const [query, setQuery] = useState('');
  const [confirmDeleteId, setConfirmDeleteId] = useState<string | null>(null);
  const [copiedId, setCopiedId] = useState<string | null>(null);
  const [now, setNow] = useState(() => Date.now());

  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), 30_000);
    return () => window.clearInterval(timer);
  }, []);

  const visible = query.trim()
    ? files.filter((f) => f.name.toLowerCase().includes(query.trim().toLowerCase()))
    : files;

  const copyLink = async (file: FileDto) => {
    const url = `${window.location.origin}${file.downloadUrl}`;
    if (await copyText(url)) {
      setCopiedId(file.id);
      window.setTimeout(() => setCopiedId((id) => (id === file.id ? null : id)), 1600);
    } else {
      toast('error', '复制失败，请手动复制链接');
    }
  };

  return (
    <section>
      {/* 工具栏：有效期 / 搜索（上传入口收敛到下方拖拽区，避免双按钮打架） */}
      <div className="flex flex-wrap items-center gap-2.5">
        <span className="text-[13px] text-zinc-500">新文件有效期</span>
        <div className="flex rounded-full bg-zinc-100 p-0.5">
          {TTL_OPTIONS.map((option) => (
            <button
              key={option.value}
              type="button"
              onClick={() => onTtlChange(option.value)}
              className={`h-7 rounded-full px-3 text-xs transition-all ${
                ttl === option.value
                  ? 'bg-white font-semibold text-zinc-900 shadow-sm ring-1 ring-zinc-200/80'
                  : 'font-medium text-zinc-500 hover:text-zinc-900'
              }`}
            >
              {option.label}
            </button>
          ))}
        </div>

        <div className="relative order-3 w-full sm:order-none sm:ml-auto sm:w-60">
          <Search
            size={15}
            strokeWidth={1.8}
            className="pointer-events-none absolute top-1/2 left-3 -translate-y-1/2 text-zinc-400"
          />
          <input
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="搜索文件名"
            className="h-9 w-full rounded-full border border-zinc-200 bg-white pr-3 pl-9 text-sm shadow-sm outline-none placeholder:text-zinc-400 focus:border-zinc-400"
          />
        </div>
        <input
          ref={inputRef}
          type="file"
          multiple
          className="hidden"
          onChange={(e) => {
            if (e.target.files) onPickFiles(Array.from(e.target.files));
            e.target.value = '';
          }}
        />
      </div>

      {/* 拖拽提示区（全屏拖拽感知在 App 层，这里是视觉锚点） */}
      <button
        type="button"
        onClick={() => inputRef.current?.click()}
        className="group mt-4 flex w-full flex-col items-center justify-center gap-2 rounded-2xl border border-dashed border-zinc-300 bg-white px-4 py-9 text-center shadow-sm transition-colors hover:border-[#FF4F00]/60 hover:bg-orange-50/40"
      >
        <span className="flex h-11 w-11 items-center justify-center rounded-full bg-orange-50 text-[#FF4F00] transition-transform group-hover:-translate-y-0.5">
          <Upload size={20} strokeWidth={1.8} />
        </span>
        <span className="text-sm font-medium text-zinc-800">拖拽文件到页面任意位置，或点击上传</span>
        <span className="text-xs text-zinc-400">局域网内其他设备会立刻看到</span>
      </button>

      {/* 上传任务 */}
      {uploads.length > 0 && (
        <div className="mt-3 divide-y divide-zinc-100 rounded-2xl border border-zinc-200/80 bg-white shadow-sm">
          {uploads.map((task) => {
            const percent = task.size > 0 ? Math.min(100, (task.loaded / task.size) * 100) : 100;
            return (
              <div key={task.id} className="px-4 py-3">
                <div className="flex items-center gap-3">
                  <p className="min-w-0 flex-1 truncate text-sm font-medium">{task.name}</p>
                  <span className="num shrink-0 text-xs text-[#71717A]">
                    {task.status === 'uploading' &&
                      `${percent.toFixed(0)}% · ${formatSpeed(task.speed)} · ${formatEta(
                        task.speed > 0 ? (task.size - task.loaded) / task.speed : null,
                      )}`}
                    {task.status === 'done' && (task.deduplicated ? '秒传完成' : '上传完成')}
                    {task.status === 'error' && (task.error ?? '上传失败')}
                    {task.status === 'cancelled' && '已取消'}
                  </span>
                  {task.status === 'uploading' && (
                    <button
                      type="button"
                      onClick={() => task.abort?.()}
                      aria-label="取消上传"
                      className="flex h-7 w-7 shrink-0 items-center justify-center rounded-[3px] text-[#71717A] hover:bg-zinc-50 hover:text-[#FF4F00]"
                    >
                      <X size={15} strokeWidth={1.5} />
                    </button>
                  )}
                </div>
                <div className="mt-2 h-[3px] w-full bg-[#E4E4E7]">
                  <div
                    className="h-full bg-[#FF4F00] transition-[width] duration-150"
                    style={{ width: `${task.status === 'done' ? 100 : percent}%` }}
                  />
                </div>
                <p className="num mt-1.5 text-[11px] text-[#71717A]">
                  {formatBytes(task.loaded)} / {formatBytes(task.size)}
                </p>
              </div>
            );
          })}
        </div>
      )}

      {/* 文件列表 */}
      <div className="mt-5 flex items-baseline justify-between">
        <h2 className="text-sm font-semibold text-zinc-900">
          文件 <span className="ml-1 font-normal text-zinc-400">{total}</span>
        </h2>
      </div>

      {visible.length === 0 ? (
        <div className="mt-2 rounded-2xl border border-zinc-200/80 bg-white shadow-sm px-4 py-10 text-center">
          <p className="text-sm font-medium text-zinc-700">
            {query ? '没有匹配的文件' : '还没有文件'}
          </p>
          <p className="mt-1.5 text-sm text-zinc-400">
            {query ? '换个关键词试试' : '上传第一个文件，局域网内其他设备立刻可见'}
          </p>
        </div>
      ) : (
        <ul className="mt-2 divide-y divide-zinc-100 rounded-2xl border border-zinc-200/80 bg-white shadow-sm">
          {visible.map((file) => (
            <li key={file.id} className="flex items-center gap-3 px-3.5 py-3 sm:px-4">
              <span className="flex h-9 w-9 shrink-0 items-center justify-center rounded-xl bg-zinc-50 text-zinc-500">
                <FileIcon file={file} />
              </span>
              <div className="min-w-0 flex-1">
                <p className="truncate text-sm font-medium" title={file.name}>
                  {file.name}
                </p>
                <p className="num mt-0.5 truncate text-[11px] text-[#71717A]">
                  {formatBytes(file.size)} · {formatRemaining(file.expiresAt, now)} ·{' '}
                  {formatTime(file.createdAt)}
                  {file.uploader ? ` · ${file.uploader}` : ''}
                </p>
              </div>
              <div className="flex shrink-0 items-center gap-0.5 sm:gap-1">
                {file.previewable && (
                  <IconAction label="预览" onClick={() => onPreview(file)}>
                    <Eye size={16} strokeWidth={1.5} />
                  </IconAction>
                )}
                <a
                  href={file.downloadUrl}
                  aria-label="下载"
                  title="下载"
                  className="flex h-8 w-8 items-center justify-center rounded-lg text-zinc-400 transition-colors hover:bg-zinc-50 hover:text-[#18181B]"
                >
                  <Download size={16} strokeWidth={1.5} />
                </a>
                <IconAction
                  label={copiedId === file.id ? '已复制直链' : '复制直链'}
                  onClick={() => void copyLink(file)}
                  accent={copiedId === file.id}
                >
                  <Link2 size={16} strokeWidth={1.5} />
                </IconAction>
                {!canDelete(file) ? null : confirmDeleteId === file.id ? (
                  <button
                    type="button"
                    onClick={() => {
                      setConfirmDeleteId(null);
                      onDelete(file);
                    }}
                    className="num h-8 rounded-lg bg-[#FF4F00] px-2 text-[11px] font-semibold whitespace-nowrap text-white"
                  >
                    确认删除
                  </button>
                ) : (
                  <IconAction label="删除" onClick={() => setConfirmDeleteId(file.id)}>
                    <Trash2 size={16} strokeWidth={1.5} />
                  </IconAction>
                )}
              </div>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}

function IconAction({
  label,
  onClick,
  accent,
  children,
}: {
  label: string;
  onClick: () => void;
  accent?: boolean;
  children: React.ReactNode;
}) {
  return (
    <button
      type="button"
      onClick={onClick}
      aria-label={label}
      title={label}
      className={`flex h-8 w-8 items-center justify-center rounded-[3px] transition-colors hover:bg-zinc-50 ${
        accent ? 'text-[#FF4F00]' : 'text-[#71717A] hover:text-[#18181B]'
      }`}
    >
      {children}
    </button>
  );
}

function FileIcon({ file }: { file: FileDto }) {
  const size = 17;
  if (file.contentType.startsWith('image/')) return <ImageIcon size={size} strokeWidth={1.5} />;
  if (file.contentType.startsWith('video/')) return <Film size={size} strokeWidth={1.5} />;
  if (file.contentType.startsWith('audio/')) return <Music size={size} strokeWidth={1.5} />;
  if (/\.(zip|rar|7z|tar|gz)$/i.test(file.name)) return <FileArchive size={size} strokeWidth={1.5} />;
  if (file.contentType.startsWith('text/') || file.contentType === 'application/pdf') {
    return <FileText size={size} strokeWidth={1.5} />;
  }
  return <File size={size} strokeWidth={1.5} />;
}
