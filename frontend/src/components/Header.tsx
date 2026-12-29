import { ClipboardList, FolderOpen, QrCode, Settings } from 'lucide-react';
import type { SystemInfo } from '../types';
import { formatBytes } from '../format';

export type Tab = 'files' | 'clipboard' | 'settings';

interface Props {
  tab: Tab;
  onTabChange: (tab: Tab) => void;
  info: SystemInfo | null;
  onOpenQr: () => void;
  /** 主机或 can_configure 设备才显示设置页签 */
  showSettings: boolean;
  /** 主机或 can_configure 设备才能邀请新设备扫码 */
  showQr: boolean;
}

const TABS: Array<{ value: Tab; label: string; icon: typeof FolderOpen }> = [
  { value: 'files', label: '文件', icon: FolderOpen },
  { value: 'clipboard', label: '剪贴板', icon: ClipboardList },
  { value: 'settings', label: '设置', icon: Settings },
];

export default function Header({ tab, onTabChange, info, onOpenQr, showSettings, showQr }: Props) {
  const used = info?.usedBytes ?? 0;
  const quota = info?.quotaBytes ?? 0;
  const percent = quota > 0 ? Math.min(100, (used / quota) * 100) : 0;
  const tabs = TABS.filter((item) => item.value !== 'settings' || showSettings);

  return (
    <header className="sticky top-0 z-40 border-b border-zinc-200/70 bg-white/85 backdrop-blur">
      <div className="mx-auto grid max-w-[1080px] grid-cols-[1fr_auto] items-center gap-x-3 px-4 sm:px-6 md:grid-cols-[1fr_auto_1fr]">
        <div className="flex h-14 items-center gap-2.5">
          <span className="flex h-8 w-8 shrink-0 items-center justify-center rounded-[9px] bg-zinc-900">
            <span className="block h-2.5 w-2.5 rounded-full bg-[#FF4F00]" />
          </span>
          <span className="text-[17px] font-bold tracking-tight">JFile</span>
          {info && (
            <span className="ml-1 hidden max-w-40 truncate text-xs text-zinc-400 lg:inline">
              {info.hostName}
            </span>
          )}
        </div>

        {/* 胶囊分段控件：浅灰底槽 + 白色滑块 */}
        <nav
          aria-label="主导航"
          className="order-3 col-span-2 mb-3 flex rounded-full bg-zinc-100 p-1 md:order-none md:col-span-1 md:mb-0"
        >
          {tabs.map((item) => {
            const Icon = item.icon;
            const active = tab === item.value;
            return (
              <button
                key={item.value}
                type="button"
                aria-current={active ? 'page' : undefined}
                onClick={() => onTabChange(item.value)}
                className={`flex h-9 flex-1 items-center justify-center gap-1.5 rounded-full px-4 text-sm transition-all md:flex-none md:px-5 ${
                  active
                    ? 'bg-white font-semibold text-zinc-900 shadow-sm ring-1 ring-zinc-200/80'
                    : 'font-medium text-zinc-500 hover:text-zinc-900'
                }`}
              >
                <Icon size={16} strokeWidth={active ? 2 : 1.8} />
                {item.label}
              </button>
            );
          })}
        </nav>

        <div className="flex h-14 items-center justify-end gap-3 sm:gap-4">
          <div className="hidden items-center gap-2.5 lg:flex" title="存储空间占用">
            <span className="num text-[11px] whitespace-nowrap text-zinc-400">
              {formatBytes(used)} / {quota > 0 ? formatBytes(quota) : '不限'}
            </span>
            <span className="block h-1.5 w-20 overflow-hidden rounded-full bg-zinc-100">
              <span
                className="block h-full rounded-full transition-[width] duration-300"
                style={{
                  width: `${percent}%`,
                  background: percent > 90 ? '#FF4F00' : '#3F3F46',
                }}
              />
            </span>
          </div>
          {showQr && (
            <button
              type="button"
              onClick={onOpenQr}
              className="flex h-9 items-center gap-1.5 rounded-full bg-zinc-900 px-3.5 text-[13px] font-medium text-white transition-colors hover:bg-zinc-700"
            >
              <QrCode size={15} strokeWidth={1.8} />
              扫码连接
            </button>
          )}
        </div>
      </div>
    </header>
  );
}
