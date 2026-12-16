import { useEffect, useState } from 'react';
import { Download, X } from 'lucide-react';
import type { FileDto } from '../types';
import { formatBytes } from '../format';

interface Props {
  file: FileDto;
  onClose: () => void;
}

/**
 * 安全预览弹窗：只渲染后端白名单类型（previewable=true）。
 * 文本类先拉取内容以纯文本展示，绝不把文件内容当 HTML 注入页面。
 */
export default function PreviewModal({ file, onClose }: Props) {
  const [textContent, setTextContent] = useState<string | null>(null);
  const [textError, setTextError] = useState(false);
  const contentUrl = `/api/v2/files/${file.id}/content`;
  const isText = file.contentType.startsWith('text/');

  useEffect(() => {
    if (!isText) return;
    let cancelled = false;
    fetch(contentUrl, { credentials: 'same-origin' })
      .then((res) => {
        if (!res.ok) throw new Error(String(res.status));
        return res.text();
      })
      .then((text) => {
        if (!cancelled) {
          setTextContent(text.length > 200_000 ? `${text.slice(0, 200_000)}\n…（已截断）` : text);
        }
      })
      .catch(() => {
        if (!cancelled) setTextError(true);
      });
    return () => {
      cancelled = true;
    };
  }, [contentUrl, isText]);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose();
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [onClose]);

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/40 px-3 py-6 sm:px-4"
      onClick={onClose}
    >
      <div
        className="modal-in flex max-h-full w-full max-w-3xl flex-col rounded-[4px] border border-[#E4E4E7] bg-white"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="flex items-center gap-3 border-b border-[#E4E4E7] px-4 py-3">
          <div className="min-w-0 flex-1">
            <p className="truncate text-sm font-medium">{file.name}</p>
            <p className="num mt-0.5 text-[11px] text-[#71717A]">
              {formatBytes(file.size)} · {file.contentType}
            </p>
          </div>
          <a
            href={file.downloadUrl}
            className="flex h-8 shrink-0 items-center gap-1.5 rounded-[3px] border border-[#E4E4E7] px-2.5 text-xs font-medium hover:border-[#18181B]"
          >
            <Download size={14} strokeWidth={1.5} />
            下载
          </a>
          <button
            type="button"
            onClick={onClose}
            aria-label="关闭预览"
            className="flex h-8 w-8 shrink-0 items-center justify-center rounded-[3px] text-[#71717A] hover:bg-[#FAFAFA] hover:text-[#18181B]"
          >
            <X size={16} strokeWidth={1.5} />
          </button>
        </div>

        <div className="min-h-0 flex-1 overflow-auto bg-[#FAFAFA]">
          {file.contentType.startsWith('image/') && (
            <img src={contentUrl} alt={file.name} className="mx-auto max-h-[70vh] object-contain" />
          )}
          {file.contentType.startsWith('video/') && (
            <video src={contentUrl} controls className="mx-auto max-h-[70vh] w-full bg-black" />
          )}
          {file.contentType.startsWith('audio/') && (
            <div className="flex items-center justify-center p-10">
              <audio src={contentUrl} controls className="w-full max-w-md" />
            </div>
          )}
          {file.contentType === 'application/pdf' && (
            <iframe src={contentUrl} title={file.name} className="h-[70vh] w-full border-0 bg-white" />
          )}
          {isText &&
            (textError ? (
              <p className="p-6 text-sm text-[#71717A]">文本加载失败，请下载后查看。</p>
            ) : (
              <pre className="num p-4 text-[13px] leading-relaxed break-words whitespace-pre-wrap sm:p-5">
                {textContent ?? '加载中…'}
              </pre>
            ))}
        </div>
      </div>
    </div>
  );
}
