import { QrCode } from 'lucide-react';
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

export default function Header({ tab, onTabChange, info, onOpenQr, showSettings, showQr }: Props) {
  const used = info?.usedBytes ?? 0;
  const quota = info?.quotaBytes ?? 0;
  const percent = quota > 0 ? Math.min(100, (used / quota) * 100) : 0;

  return (
    <header className="sticky top-0 z-40 border-b border-[#E4E4E7] bg-[#FAFAFA]">
      <div className="mx-auto grid max-w-[1120px] grid-cols-2 items-center px-4 sm:px-6 md:grid-cols-[1fr_auto_1fr]">
        <div className="flex h-14 items-center gap-2">
          <span className="inline-block h-2.5 w-2.5 shrink-0 bg-[#FF4F00]" />
          <span className="num text-[17px] font-bold tracking-[0.18em]">JFILE</span>
          {info && (
            <span className="ml-2 hidden truncate text-xs text-[#71717A] lg:inline">
              {info.hostName}
            </span>
          )}
        </div>

        <nav
          className={`order-3 col-span-2 grid border-t border-[#E4E4E7] md:order-none md:col-span-1 md:flex md:border-t-0 ${
            showSettings ? 'grid-cols-3' : 'grid-cols-2'
          }`}
        >
          <TabButton
            active={tab === 'files'}
            label="01. FILES"
            onClick={() => onTabChange('files')}
          />
          <TabButton
            active={tab === 'clipboard'}
            label="02. CLIPBOARD"
            onClick={() => onTabChange('clipboard')}
          />
          {showSettings && (
            <TabButton
              active={tab === 'settings'}
              label="03. SETTINGS"
              onClick={() => onTabChange('settings')}
            />
          )}
        </nav>

        <div className="flex h-14 items-center justify-end gap-3 sm:gap-4">
          <div className="hidden items-center gap-2.5 sm:flex" title="存储配额占用">
            <span className="num text-[11px] whitespace-nowrap text-[#71717A]">
              {formatBytes(used)} / {quota > 0 ? formatBytes(quota) : '不限'}
            </span>
            <span className="block h-[3px] w-20 bg-[#E4E4E7]">
              <span
                className="block h-full transition-[width] duration-300"
                style={{
                  width: `${percent}%`,
                  background: percent > 90 ? '#FF4F00' : '#18181B',
                }}
              />
            </span>
          </div>
          {showQr && (
          <button
            type="button"
            onClick={onOpenQr}
            className="flex h-9 items-center gap-1.5 rounded-[3px] border border-[#18181B] px-3 text-[13px] font-medium transition-colors hover:bg-[#18181B] hover:text-white"
          >
            <QrCode size={15} strokeWidth={1.5} />
            扫码连接
          </button>
          )}
        </div>
      </div>
    </header>
  );
}

function TabButton({
  active,
  label,
  onClick,
}: {
  active: boolean;
  label: string;
  onClick: () => void;
}) {
  return (
    <button
      type="button"
      onClick={onClick}
      className={`num relative h-11 px-2 text-[13px] font-semibold tracking-[0.08em] transition-colors md:h-14 md:px-5 ${
        active ? 'text-[#18181B]' : 'text-[#71717A] hover:text-[#18181B]'
      }`}
    >
      {label}
      {active && <span className="absolute right-0 bottom-0 left-0 h-[2px] bg-[#FF4F00]" />}
    </button>
  );
}
