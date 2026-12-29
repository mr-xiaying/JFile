import { useCallback, useEffect, useState } from 'react';
import { ChevronDown, FolderInput, Monitor, Save, ShieldCheck, Smartphone, Trash2, UserX } from 'lucide-react';
import { api } from '../api';
import type { AdminConfig, DeviceDto, MeResponse } from '../types';
import { formatBytes, formatTime } from '../format';

interface Props {
  me: MeResponse;
  toast: (kind: 'success' | 'error', message: string) => void;
  onConfigChanged: () => void;
}

type Unit = 'MB' | 'GB';
const UNIT_BYTES: Record<Unit, number> = { MB: 1024 ** 2, GB: 1024 ** 3 };

function splitBytes(bytes: number): { value: string; unit: Unit } {
  if (bytes >= UNIT_BYTES.GB) {
    return { value: String(Math.round((bytes / UNIT_BYTES.GB) * 100) / 100), unit: 'GB' };
  }
  return { value: String(Math.round((bytes / UNIT_BYTES.MB) * 100) / 100), unit: 'MB' };
}

export default function SettingsPanel({ me, toast, onConfigChanged }: Props) {
  const [config, setConfig] = useState<AdminConfig | null>(null);
  const [devices, setDevices] = useState<DeviceDto[]>([]);
  const [loading, setLoading] = useState(true);

  const [maxUnlimited, setMaxUnlimited] = useState(false);
  const [maxValue, setMaxValue] = useState('2');
  const [maxUnit, setMaxUnit] = useState<Unit>('GB');
  const [quotaUnlimited, setQuotaUnlimited] = useState(false);
  const [quotaValue, setQuotaValue] = useState('10');
  const [quotaUnit, setQuotaUnit] = useState<Unit>('GB');
  const [ttlSeconds, setTtlSeconds] = useState(604800);
  const [savingConfig, setSavingConfig] = useState(false);

  const [storagePath, setStoragePath] = useState('');
  const [confirmMigrate, setConfirmMigrate] = useState(false);
  const [migrating, setMigrating] = useState(false);

  const [confirmForgetId, setConfirmForgetId] = useState<string | null>(null);
  const [showStorageEditor, setShowStorageEditor] = useState(false);
  const [nameDrafts, setNameDrafts] = useState<Record<string, string>>({});

  const applyConfig = useCallback((next: AdminConfig) => {
    setConfig(next);
    setMaxUnlimited(next.maxFileSizeBytes === 0);
    if (next.maxFileSizeBytes > 0) {
      const split = splitBytes(next.maxFileSizeBytes);
      setMaxValue(split.value);
      setMaxUnit(split.unit);
    }
    setQuotaUnlimited(next.totalQuotaBytes === 0);
    if (next.totalQuotaBytes > 0) {
      const split = splitBytes(next.totalQuotaBytes);
      setQuotaValue(split.value);
      setQuotaUnit(split.unit);
    }
    setTtlSeconds(next.defaultTtlSeconds);
    setStoragePath(next.storageDir);
  }, []);

  const refreshDevices = useCallback(async () => {
    if (!me.hostAdmin) return;
    setDevices(await api.listDevices());
  }, [me.hostAdmin]);

  useEffect(() => {
    let cancelled = false;
    (async () => {
      try {
        const [nextConfig] = await Promise.all([api.adminConfig(), refreshDevices()]);
        if (!cancelled) applyConfig(nextConfig);
      } catch (e) {
        if (!cancelled) toast('error', e instanceof Error ? e.message : '加载设置失败');
      } finally {
        if (!cancelled) setLoading(false);
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [applyConfig, refreshDevices, toast]);

  const saveConfig = async () => {
    const maxBytes = maxUnlimited ? 0 : Math.round(Number(maxValue) * UNIT_BYTES[maxUnit]);
    const quotaBytes = quotaUnlimited ? 0 : Math.round(Number(quotaValue) * UNIT_BYTES[quotaUnit]);
    if ((!maxUnlimited && !(maxBytes > 0)) || (!quotaUnlimited && !(quotaBytes > 0))) {
      toast('error', '容量数值要填正数，或者勾选不限');
      return;
    }
    if (maxBytes > 0 && quotaBytes > 0 && maxBytes > quotaBytes) {
      toast('error', '单文件上限不能超过总存储空间');
      return;
    }
    setSavingConfig(true);
    try {
      const next = await api.updateAdminConfig({
        maxFileSizeBytes: maxBytes,
        totalQuotaBytes: quotaBytes,
        defaultTtlSeconds: ttlSeconds,
      });
      applyConfig(next);
      onConfigChanged();
      toast('success', '设置已保存，重启后仍生效');
    } catch (e) {
      toast('error', e instanceof Error ? e.message : '保存失败');
    } finally {
      setSavingConfig(false);
    }
  };

  const migrate = async () => {
    const path = storagePath.trim();
    if (!path) {
      toast('error', '请填写新的文件存放位置');
      return;
    }
    setMigrating(true);
    setConfirmMigrate(false);
    try {
      const result = await api.migrateStorageDir(path);
      applyConfig(result.config);
      onConfigChanged();
      toast(
        'success',
        result.copiedFiles > 0
          ? `迁移完成：复制 ${result.copiedFiles} 个文件（${formatBytes(result.copiedBytes)}），旧位置已保留作备份`
          : '文件存放位置已切换，旧位置已保留作备份',
      );
    } catch (e) {
      toast('error', e instanceof Error ? e.message : '迁移失败，原位置不变');
    } finally {
      setMigrating(false);
    }
  };

  const togglePermission = async (
    device: DeviceDto,
    field: 'canDeleteAll' | 'canConfigure',
    value: boolean,
  ) => {
    try {
      const updated = await api.updateDevice(device.id, { [field]: value });
      setDevices((prev) => prev.map((d) => (d.id === updated.id ? updated : d)));
      toast('success', value ? `已授予「${device.name ?? '未命名设备'}」权限` : '权限已收回，立即生效');
    } catch (e) {
      toast('error', e instanceof Error ? e.message : '修改权限失败');
    }
  };

  const rename = async (device: DeviceDto) => {
    const name = (nameDrafts[device.id] ?? '').trim();
    if (!name || name === device.name) return;
    try {
      const updated = await api.updateDevice(device.id, { name });
      setDevices((prev) => prev.map((d) => (d.id === updated.id ? updated : d)));
      toast('success', '设备名已更新');
    } catch (e) {
      toast('error', e instanceof Error ? e.message : '改名失败');
    }
  };

  const kick = async (device: DeviceDto) => {
    try {
      await api.kickDevice(device.id);
      toast('success', `「${device.name ?? '未命名设备'}」已踢下线，重新配对后权限仍在`);
    } catch (e) {
      toast('error', e instanceof Error ? e.message : '踢下线失败');
    }
  };

  const forget = async (device: DeviceDto) => {
    setConfirmForgetId(null);
    try {
      await api.forgetDevice(device.id);
      setDevices((prev) => prev.filter((d) => d.id !== device.id));
      toast('success', '设备已忘记，下次配对将是全新设备');
    } catch (e) {
      toast('error', e instanceof Error ? e.message : '忘记设备失败');
    }
  };

  if (loading) {
    return <p className="py-10 text-center text-sm text-zinc-400">加载中…</p>;
  }
  if (!config) {
    return <p className="py-10 text-center text-sm text-[#71717A]">设置加载失败，请刷新重试</p>;
  }

  const storageChanged = storagePath.trim() !== config.storageDir;

  return (
    <section className="mx-auto max-w-[760px] space-y-4">
      {/* 容量设置 */}
      <div className="rounded-2xl border border-zinc-200/80 bg-white shadow-sm">
        <SectionTitle title="存储空间" />
        <div className="divide-y divide-zinc-100 px-4 sm:px-5">
          <CapacityField
            label="单文件大小上限"
            hint="超过这个大小的文件会被拒绝"
            unlimited={maxUnlimited}
            onUnlimitedChange={setMaxUnlimited}
            value={maxValue}
            onValueChange={setMaxValue}
            unit={maxUnit}
            onUnitChange={setMaxUnit}
          />
          <CapacityField
            label="总存储空间"
            hint={`已用 ${formatBytes(config.usedBytes)} · ${config.fileCount} 个文件`}
            unlimited={quotaUnlimited}
            onUnlimitedChange={setQuotaUnlimited}
            value={quotaValue}
            onValueChange={setQuotaValue}
            unit={quotaUnit}
            onUnitChange={setQuotaUnit}
          />
          <div className="flex flex-wrap items-center justify-between gap-3 py-3.5">
            <div>
              <p className="text-sm font-medium text-zinc-900">新文件默认存活时间</p>
              <p className="mt-0.5 text-xs text-zinc-400">到期后自动清理</p>
            </div>
            <select
              value={ttlSeconds}
              onChange={(e) => setTtlSeconds(Number(e.target.value))}
              className="h-9 w-[180px] rounded-lg border border-zinc-200 bg-white px-2.5 text-sm outline-none focus:border-zinc-400"
            >
              <option value={3600}>1 小时</option>
              <option value={86400}>24 小时</option>
              <option value={604800}>7 天</option>
              <option value={0}>永不过期</option>
            </select>
          </div>
          <div className="flex flex-wrap items-center justify-between gap-3 py-3.5">
            <p className="text-xs text-zinc-400">
              存放位置磁盘可用{' '}
              {config.storageUsableBytes >= 0 ? formatBytes(config.storageUsableBytes) : '未知'}
            </p>
            <button
              type="button"
              onClick={() => void saveConfig()}
              disabled={savingConfig}
              className="flex h-9 shrink-0 items-center gap-1.5 rounded-full bg-zinc-900 px-4 text-[13px] font-medium text-white transition-colors hover:bg-zinc-700 disabled:opacity-40"
            >
              <Save size={15} strokeWidth={1.8} />
              {savingConfig ? '保存中…' : '保存设置'}
            </button>
          </div>
        </div>
      </div>

      {/* 文件存放位置 */}
      <div className="rounded-2xl border border-zinc-200/80 bg-white shadow-sm">
        <SectionTitle title="文件存放位置" />
        <div className="px-4 py-4 sm:px-5">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div className="min-w-0">
              <p className="text-xs text-zinc-400">当前生效路径</p>
              <p className="mt-1 truncate text-sm font-medium text-zinc-900" title={config.storageDir}>
                {config.storageDir}
              </p>
            </div>
            <button
              type="button"
              onClick={() => setShowStorageEditor((v) => !v)}
              className="flex h-9 shrink-0 items-center gap-1.5 rounded-full border border-zinc-200 px-3.5 text-[13px] font-medium text-zinc-700 transition-colors hover:bg-zinc-50"
            >
              <FolderInput size={15} strokeWidth={1.8} />
              更改位置
              <ChevronDown
                size={14}
                strokeWidth={1.8}
                className={`transition-transform ${showStorageEditor ? 'rotate-180' : ''}`}
              />
            </button>
          </div>

          {showStorageEditor && (
            <div className="mt-4 space-y-3 rounded-xl bg-zinc-50 p-3.5">
              <div className="flex flex-col gap-2 sm:flex-row">
                <input
                  value={storagePath}
                  onChange={(e) => {
                    setStoragePath(e.target.value);
                    setConfirmMigrate(false);
                  }}
                  placeholder="例如 D:\JFileFiles（不存在会自动创建）"
                  className="num h-9 min-w-0 flex-1 rounded-lg border border-zinc-200 bg-white px-3 text-[13px] outline-none focus:border-zinc-400"
                />
                {confirmMigrate ? (
                  <button
                    type="button"
                    onClick={() => void migrate()}
                    disabled={migrating}
                    className="h-9 shrink-0 rounded-full bg-[#FF4F00] px-4 text-[13px] font-semibold whitespace-nowrap text-white disabled:opacity-40"
                  >
                    {migrating ? '迁移中…' : '确认迁移'}
                  </button>
                ) : (
                  <button
                    type="button"
                    onClick={() => setConfirmMigrate(true)}
                    disabled={!storageChanged || migrating}
                    className="h-9 shrink-0 rounded-full bg-zinc-900 px-4 text-[13px] font-medium whitespace-nowrap text-white transition-colors enabled:hover:bg-zinc-700 disabled:opacity-35"
                  >
                    迁移到此位置
                  </button>
                )}
              </div>
              <details className="text-xs leading-relaxed text-zinc-400">
                <summary className="cursor-pointer select-none hover:text-zinc-600">
                  迁移说明与目录详情
                </summary>
                <div className="num mt-2 space-y-1 break-all">
                  <p>数据目录：{config.dataDir}（数据库与设置，不随迁移走）</p>
                  <p>默认存放：{config.defaultStorageDir}</p>
                </div>
                <p className="mt-2">
                  迁移会把已有文件复制到新位置并逐个校验，全部成功后才切换；旧位置保留作备份不会自动删除，
                  失败则原位置不变。迁移期间新上传的落盘会短暂等待。
                </p>
              </details>
            </div>
          )}
        </div>
      </div>

      {/* 设备权限（仅主机） */}
      <div className="rounded-2xl border border-zinc-200/80 bg-white shadow-sm">
        <SectionTitle title="设备权限" hint="主机拥有最高权限" />
        {!me.hostAdmin ? (
          <p className="px-4 py-4 text-sm leading-relaxed text-[#71717A] sm:px-5">
            你这台设备已被主机授予修改设置的权限，但设备权限管理只能在主机上操作
            （用 localhost 打开 JFile）。
          </p>
        ) : devices.length === 0 ? (
          <p className="px-4 py-4 text-sm text-[#71717A] sm:px-5">
            还没有配对过的设备。手机扫码或输入 PIN 配对后会出现在这里。
          </p>
        ) : (
          <ul className="divide-y divide-zinc-100">
            {devices.map((device) => (
              <li key={device.id} className="px-4 py-3.5 sm:px-5" title={device.userAgent ?? undefined}>
                <div className="flex flex-wrap items-center gap-2">
                  <span className="flex h-9 w-9 shrink-0 items-center justify-center rounded-xl bg-zinc-50 text-zinc-500">
                    {/Mobile|Android|iPhone|iPad/i.test(device.userAgent ?? '') ? (
                      <Smartphone size={17} strokeWidth={1.8} />
                    ) : (
                      <Monitor size={17} strokeWidth={1.8} />
                    )}
                  </span>
                  <input
                    value={nameDrafts[device.id] ?? device.name ?? ''}
                    onChange={(e) =>
                      setNameDrafts((prev) => ({ ...prev, [device.id]: e.target.value }))
                    }
                    onBlur={() => void rename(device)}
                    aria-label="设备名"
                    className="h-8 min-w-0 flex-1 rounded-lg border border-transparent px-2 text-sm font-medium outline-none hover:border-zinc-200 focus:border-zinc-400 sm:max-w-56"
                  />
                  <span className="num text-[11px] text-[#71717A]">
                    最近活跃 {formatTime(device.lastSeenAt)}
                  </span>
                  <span className="ml-auto flex items-center gap-1">
                    <button
                      type="button"
                      onClick={() => void kick(device)}
                      title="踢下线（权限保留）"
                      className="flex h-8 items-center gap-1 rounded-lg px-2 text-[12px] text-[#71717A] transition-colors hover:bg-zinc-50 hover:text-[#18181B]"
                    >
                      <UserX size={14} strokeWidth={1.5} />
                      踢下线
                    </button>
                    {confirmForgetId === device.id ? (
                      <button
                        type="button"
                        onClick={() => void forget(device)}
                        className="num h-8 rounded-lg bg-[#FF4F00] px-2 text-[11px] font-semibold whitespace-nowrap text-white"
                      >
                        确认忘记
                      </button>
                    ) : (
                      <button
                        type="button"
                        onClick={() => setConfirmForgetId(device.id)}
                        title="忘记设备（权限一并清掉）"
                        className="flex h-8 items-center gap-1 rounded-lg px-2 text-[12px] text-[#71717A] transition-colors hover:bg-zinc-50 hover:text-[#FF4F00]"
                      >
                        <Trash2 size={14} strokeWidth={1.5} />
                        忘记
                      </button>
                    )}
                  </span>
                </div>
                <div className="mt-2.5 flex flex-wrap gap-x-5 gap-y-2">
                  <PermissionToggle
                    label="删除全部文件与记录"
                    checked={device.canDeleteAll}
                    onChange={(value) => void togglePermission(device, 'canDeleteAll', value)}
                  />
                  <PermissionToggle
                    label="修改设置（容量与存放位置）"
                    checked={device.canConfigure}
                    onChange={(value) => void togglePermission(device, 'canConfigure', value)}
                  />
                </div>
              </li>
            ))}
          </ul>
        )}
        <p className="flex items-start gap-1.5 border-t border-zinc-100 px-4 py-3 text-[12px] leading-relaxed text-[#71717A] sm:px-5">
          <ShieldCheck size={14} strokeWidth={1.5} className="mt-0.5 shrink-0" />
          普通设备默认只能删除自己上传的文件和自己发送的剪贴板记录。授予的权限会被记住，
          会话过期重新配对后仍在；收回立即生效。
        </p>
      </div>

    </section>
  );
}

function SectionTitle({ title, hint }: { title: string; hint?: string }) {
  return (
    <div className="flex items-baseline gap-2.5 border-b border-zinc-100 px-4 py-3.5 sm:px-5">
      <h2 className="text-[15px] font-semibold text-zinc-900">{title}</h2>
      {hint && <span className="ml-auto text-xs text-zinc-400">{hint}</span>}
    </div>
  );
}

function CapacityField({
  label,
  hint,
  unlimited,
  onUnlimitedChange,
  value,
  onValueChange,
  unit,
  onUnitChange,
}: {
  label: string;
  hint: string;
  unlimited: boolean;
  onUnlimitedChange: (value: boolean) => void;
  value: string;
  onValueChange: (value: string) => void;
  unit: Unit;
  onUnitChange: (unit: Unit) => void;
}) {
  return (
    <div className="flex flex-wrap items-center justify-between gap-3 py-3.5">
      <div>
        <p className="text-sm font-medium text-zinc-900">{label}</p>
        <p className="mt-0.5 text-xs text-zinc-400">{hint}</p>
      </div>
      <div className="flex items-center gap-3">
        <label className="flex cursor-pointer items-center gap-1.5 text-xs text-zinc-500">
          <input
            type="checkbox"
            checked={unlimited}
            onChange={(e) => onUnlimitedChange(e.target.checked)}
            className="h-3.5 w-3.5 accent-[#FF4F00]"
          />
          不限
        </label>
        <div className="flex w-[180px]">
          <input
            type="number"
            min="0"
            step="any"
            value={value}
            disabled={unlimited}
            onChange={(e) => onValueChange(e.target.value)}
            className="num h-9 min-w-0 flex-1 rounded-l-lg border border-zinc-200 bg-white px-3 text-sm outline-none focus:border-zinc-400 disabled:bg-zinc-50 disabled:text-zinc-300"
          />
          <select
            value={unit}
            disabled={unlimited}
            onChange={(e) => onUnitChange(e.target.value as Unit)}
            className="num h-9 w-[64px] rounded-r-lg border border-l-0 border-zinc-200 bg-white px-2 text-sm outline-none focus:border-zinc-400 disabled:bg-zinc-50 disabled:text-zinc-300"
          >
            <option value="MB">MB</option>
            <option value="GB">GB</option>
          </select>
        </div>
      </div>
    </div>
  );
}

function PermissionToggle({
  label,
  checked,
  onChange,
}: {
  label: string;
  checked: boolean;
  onChange: (value: boolean) => void;
}) {
  return (
    <label className="flex cursor-pointer items-center gap-2 text-[13px]">
      <button
        type="button"
        role="switch"
        aria-checked={checked}
        aria-label={label}
        onClick={() => onChange(!checked)}
        className={`relative h-5 w-9 shrink-0 rounded-full transition-colors ${
          checked ? 'bg-[#FF4F00]' : 'bg-[#D4D4D8]'
        }`}
      >
        <span
          className={`absolute top-0.5 h-4 w-4 rounded-full bg-white transition-all ${
            checked ? 'left-[18px]' : 'left-0.5'
          }`}
        />
      </button>
      {label}
    </label>
  );
}
