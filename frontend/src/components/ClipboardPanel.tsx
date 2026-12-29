import { useState } from 'react';
import { ClipboardPaste, Send, Trash2 } from 'lucide-react';
import type { ClipboardDto } from '../types';
import { copyText } from '../api';
import { formatTime } from '../format';

interface Props {
  items: ClipboardDto[];
  onSendText: (content: string) => Promise<boolean>;
  onDelete: (item: ClipboardDto) => void;
  onClearAll: () => void;
  canDelete: (item: ClipboardDto) => boolean;
  canClearAll: boolean;
  toast: (kind: 'success' | 'error', message: string) => void;
}

export default function ClipboardPanel({ items, onSendText, onDelete, onClearAll, canDelete, canClearAll, toast }: Props) {
  const [draft, setDraft] = useState('');
  const [sending, setSending] = useState(false);
  const [copiedId, setCopiedId] = useState<string | null>(null);
  const [confirmClear, setConfirmClear] = useState(false);

  const send = async () => {
    const content = draft.trim();
    if (!content || sending) return;
    setSending(true);
    const ok = await onSendText(content);
    setSending(false);
    if (ok) setDraft('');
  };

  const copyItem = async (item: ClipboardDto) => {
    const text =
      item.type === 'text'
        ? (item.content ?? '')
        : `${window.location.origin}${item.imageUrl ?? ''}`;
    if (await copyText(text)) {
      setCopiedId(item.id);
      window.setTimeout(() => setCopiedId((id) => (id === item.id ? null : id)), 1600);
    } else {
      toast('error', '复制失败，请长按手动复制');
    }
  };

  return (
    <section>
      <div className="rounded-2xl border border-zinc-200/80 bg-white shadow-sm">
        <textarea
          value={draft}
          onChange={(e) => setDraft(e.target.value)}
          onKeyDown={(e) => {
            if ((e.ctrlKey || e.metaKey) && e.key === 'Enter') {
              e.preventDefault();
              void send();
            }
          }}
          rows={4}
          placeholder="输入文本或代码，Ctrl + Enter 发送；直接 Ctrl + V 粘贴截图自动上传"
          className="num w-full resize-y rounded-t-[4px] bg-white px-4 py-3.5 text-sm leading-relaxed outline-none placeholder:text-[#A1A1AA]"
        />
        <div className="flex items-center gap-3 border-t border-zinc-100 px-3.5 py-2.5">
          <span className="num hidden items-center gap-1.5 text-[11px] text-[#71717A] sm:flex">
            <ClipboardPaste size={13} strokeWidth={1.5} />
            CTRL+V 粘贴截图 · CTRL+ENTER 发送
          </span>
          <span className="num text-[11px] text-[#71717A] sm:hidden">CTRL+V 粘贴截图</span>
          <button
            type="button"
            onClick={() => void send()}
            disabled={sending || !draft.trim()}
            className="ml-auto flex h-9 items-center gap-1.5 rounded-full bg-zinc-900 px-4 text-[13px] font-semibold text-white transition-opacity disabled:cursor-not-allowed disabled:opacity-35"
          >
            <Send size={14} strokeWidth={1.5} />
            {sending ? '发送中…' : '发送'}
          </button>
        </div>
      </div>

      <div className="mt-5 flex items-baseline justify-between">
        <h2 className="text-sm font-semibold text-zinc-900">
          历史记录 <span className="ml-1 font-normal text-zinc-400">{items.length}</span>
        </h2>
        {items.length > 0 && canClearAll &&
          (confirmClear ? (
            <button
              type="button"
              onClick={() => {
                setConfirmClear(false);
                onClearAll();
              }}
              className="num h-7 rounded-lg bg-[#FF4F00] px-2 text-[11px] font-semibold text-white"
            >
              确认清空
            </button>
          ) : (
            <button
              type="button"
              onClick={() => setConfirmClear(true)}
              className="text-xs text-[#71717A] hover:text-[#FF4F00]"
            >
              清空全部
            </button>
          ))}
      </div>

      {items.length === 0 ? (
        <div className="mt-2 rounded-2xl border border-zinc-200/80 bg-white shadow-sm px-4 py-10 text-center">
          <p className="text-sm font-medium text-zinc-700">剪贴板还是空的</p>
          <p className="mt-1.5 text-sm text-zinc-400">在一台设备发送，另一台立刻出现在这里</p>
        </div>
      ) : (
        <ul className="mt-2 divide-y divide-zinc-100 rounded-2xl border border-zinc-200/80 bg-white shadow-sm">
          {items.map((item) => (
            <li key={item.id} className="px-4 py-3.5">
              <div className="flex items-center gap-2">
                <span className="num text-[11px] text-[#71717A]">
                  {formatTime(item.createdAt)}
                  {item.sender ? ` · ${item.sender}` : ''}
                  {item.type === 'image' ? ' · 图片' : ''}
                </span>
                <div className="ml-auto flex items-center gap-1">
                  <button
                    type="button"
                    onClick={() => void copyItem(item)}
                    className={`num h-7 rounded-lg border px-2.5 text-[11px] font-semibold tracking-wide transition-colors ${
                      copiedId === item.id
                        ? 'border-[#FF4F00] text-[#FF4F00]'
                        : 'border-[#E4E4E7] text-[#71717A] hover:border-[#18181B] hover:text-[#18181B]'
                    }`}
                  >
                    {copiedId === item.id ? '已复制' : '复制'}
                  </button>
                  {canDelete(item) && (
                  <button
                    type="button"
                    onClick={() => onDelete(item)}
                    aria-label="删除这条记录"
                    title="删除"
                    className="flex h-7 w-7 items-center justify-center rounded-lg text-[#71717A] hover:bg-zinc-50 hover:text-[#FF4F00]"
                  >
                    <Trash2 size={14} strokeWidth={1.5} />
                  </button>
                  )}
                </div>
              </div>
              {item.type === 'text' ? (
                <pre className="num mt-2 text-sm leading-relaxed break-words whitespace-pre-wrap text-[#18181B]">
                  {item.content}
                </pre>
              ) : (
                item.imageUrl && (
                  <a href={item.imageUrl} target="_blank" rel="noreferrer" className="mt-2 block">
                    <img
                      src={item.imageUrl}
                      alt="剪贴板图片"
                      className="max-h-64 max-w-full rounded-lg border border-[#E4E4E7] object-contain"
                    />
                  </a>
                )
              )}
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
