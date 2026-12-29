import { useCallback, useEffect, useRef, useState } from 'react';
import { api, ApiError, onUnauthorized, uploadFile } from './api';
import type {
  ClipboardDto,
  FileDto,
  MeResponse,
  SystemInfo,
  TtlOption,
  UploadTask,
} from './types';
import Header, { type Tab } from './components/Header';
import PinPairing, { guessDeviceName } from './components/PinPairing';
import FilesPanel from './components/FilesPanel';
import ClipboardPanel from './components/ClipboardPanel';
import SettingsPanel from './components/SettingsPanel';
import QrModal from './components/QrModal';
import PreviewModal from './components/PreviewModal';
import Toasts, { type Toast } from './components/Toasts';

type AuthState = 'loading' | 'pairing' | 'ready';

export default function App() {
  const [authState, setAuthState] = useState<AuthState>('loading');
  const [me, setMe] = useState<MeResponse | null>(null);
  const [tab, setTab] = useState<Tab>('files');
  const [files, setFiles] = useState<FileDto[]>([]);
  const [fileTotal, setFileTotal] = useState(0);
  const [clipboard, setClipboard] = useState<ClipboardDto[]>([]);
  const [info, setInfo] = useState<SystemInfo | null>(null);
  const [uploads, setUploads] = useState<UploadTask[]>([]);
  const [ttl, setTtl] = useState<TtlOption>(604800);
  const [qrOpen, setQrOpen] = useState(false);
  const [preview, setPreview] = useState<FileDto | null>(null);
  const [dragging, setDragging] = useState(false);
  const [toasts, setToasts] = useState<Toast[]>([]);

  const toastSeq = useRef(0);
  const qrParamHandled = useRef(false);
  const dragCounter = useRef(0);
  const uploadQueue = useRef<Promise<void>>(Promise.resolve());
  const ttlRef = useRef(ttl);
  ttlRef.current = ttl;
  const tabRef = useRef(tab);
  tabRef.current = tab;

  const toast = useCallback((kind: 'success' | 'error', message: string) => {
    const id = ++toastSeq.current;
    setToasts((prev) => [...prev.slice(-3), { id, kind, message }]);
    window.setTimeout(() => {
      setToasts((prev) => prev.filter((t) => t.id !== id));
    }, 3400);
  }, []);

  const refreshFiles = useCallback(async () => {
    const data = await api.listFiles();
    setFiles(data.items);
    setFileTotal(data.total);
  }, []);

  const refreshClipboard = useCallback(async () => {
    setClipboard(await api.listClipboard(20));
  }, []);

  const refreshInfo = useCallback(async () => {
    setInfo(await api.systemInfo());
  }, []);

  const refreshMe = useCallback(async () => {
    const next = await api.me();
    setMe(next);
    if (!next.paired) {
      setAuthState('pairing');
    }
    return next;
  }, []);

  const refreshAll = useCallback(async () => {
    await Promise.allSettled([refreshFiles(), refreshClipboard(), refreshInfo()]);
  }, [refreshFiles, refreshClipboard, refreshInfo]);

  // 初始鉴权探测：扫码链接带 #pair=令牌 时自动配对；本机免配对；未配对显示 PIN 页
  useEffect(() => {
    onUnauthorized(() => setAuthState('pairing'));
    const hash = new URLSearchParams(window.location.hash.replace(/^#/, ''));
    const pairToken = hash.get('pair');
    if (pairToken) {
      // 令牌用完即从地址栏抹掉，避免截图/分享时泄露
      window.history.replaceState(null, '', window.location.pathname);
      api
        .pairQr(pairToken, guessDeviceName())
        .then(async () => {
          toast('success', '扫码配对成功');
          await refreshMe().catch(() => undefined);
          setAuthState('ready');
        })
        .catch((e: unknown) => {
          toast('error', e instanceof Error ? e.message : '二维码已过期，请输入 PIN');
          setAuthState('pairing');
        });
      return;
    }
    api
      .me()
      .then((next) => {
        setMe(next);
        setAuthState(next.paired ? 'ready' : 'pairing');
      })
      .catch(() => setAuthState('pairing'));
  }, [toast, refreshMe]);

  useEffect(() => {
    if (authState === 'ready') {
      void refreshAll();
    }
  }, [authState, refreshAll]);

  // 托盘「显示扫码连接」打开 /?qr=1：有权限时自动弹扫码窗，并抹掉参数防刷新反复弹
  useEffect(() => {
    if (qrParamHandled.current || !me) return;
    const params = new URLSearchParams(window.location.search);
    if (params.get('qr') !== '1') return;
    qrParamHandled.current = true;
    params.delete('qr');
    const query = params.toString();
    window.history.replaceState(null, '', window.location.pathname + (query ? `?${query}` : ''));
    if (me.hostAdmin || me.canConfigure || !me.authEnabled) {
      setQrOpen(true);
    }
  }, [me]);

  // SSE 实时同步：其他设备上传/删除/发剪贴板，本机自动刷新
  useEffect(() => {
    if (authState !== 'ready') return;
    const source = new EventSource('/api/v2/events');
    const onFileEvent = () => {
      void refreshFiles();
      void refreshInfo();
    };
    const onClipboardEvent = () => {
      void refreshClipboard();
    };
    source.addEventListener('file.created', onFileEvent);
    source.addEventListener('file.deleted', onFileEvent);
    source.addEventListener('clipboard.created', onClipboardEvent);
    source.addEventListener('clipboard.deleted', onClipboardEvent);
    source.addEventListener('clipboard.cleared', onClipboardEvent);
    const onPermissionEvent = () => {
      // 主机授予/收回权限、踢下线、改设置：重新拉身份与列表，界面立即跟上
      void refreshMe().catch(() => undefined);
      void refreshFiles();
      void refreshClipboard();
      void refreshInfo();
    };
    source.addEventListener('device.permissions', onPermissionEvent);
    source.addEventListener('device.revoked', onPermissionEvent);
    source.addEventListener('settings.changed', onPermissionEvent);
    source.addEventListener('storage.changed', onPermissionEvent);
    source.onerror = () => {
      // EventSource 会自动重连；若是会话失效则切回配对页
      api
        .me()
        .then((next) => {
          setMe(next);
          if (!next.paired) setAuthState('pairing');
        })
        .catch(() => undefined);
    };
    return () => source.close();
  }, [authState, refreshFiles, refreshClipboard, refreshInfo, refreshMe]);

  // 权限被收回时若正停在设置页，退回文件页
  useEffect(() => {
    if (tab === 'settings' && me && !me.hostAdmin && !me.canConfigure) {
      setTab('files');
    }
  }, [tab, me]);

  const runUpload = useCallback(
    async (file: File): Promise<string | null> => {
      const taskId = `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
      const task: UploadTask = {
        id: taskId,
        name: file.name,
        size: file.size,
        loaded: 0,
        speed: 0,
        status: 'uploading',
      };
      setUploads((prev) => [task, ...prev].slice(0, 6));
      const { promise, abort } = uploadFile(file, ttlRef.current, (progress) => {
        setUploads((prev) =>
          prev.map((t) =>
            t.id === taskId ? { ...t, loaded: progress.loaded, speed: progress.speed } : t,
          ),
        );
      });
      setUploads((prev) => prev.map((t) => (t.id === taskId ? { ...t, abort } : t)));
      try {
        const result = await promise;
        setUploads((prev) =>
          prev.map((t) =>
            t.id === taskId
              ? { ...t, status: 'done', loaded: t.size, deduplicated: result.deduplicated }
              : t,
          ),
        );
        toast(
          'success',
          result.deduplicated ? `秒传完成：${result.file.name}` : `上传完成：${result.file.name}`,
        );
        void refreshFiles();
        void refreshInfo();
        window.setTimeout(() => {
          setUploads((prev) => prev.filter((t) => t.id !== taskId));
        }, 5000);
        return result.file.id;
      } catch (e) {
        const aborted = e instanceof ApiError && e.code === 'ABORTED';
        const message = e instanceof Error ? e.message : '上传失败';
        setUploads((prev) =>
          prev.map((t) =>
            t.id === taskId
              ? { ...t, status: aborted ? 'cancelled' : 'error', error: message }
              : t,
          ),
        );
        if (!aborted) toast('error', message);
        return null;
      }
    },
    [refreshFiles, refreshInfo, toast],
  );

  /** 串行队列：一次传一个，速率/ETA 显示才准确，也不挤爆局域网。 */
  const enqueueUploads = useCallback(
    (picked: File[]) => {
      if (picked.length === 0) return;
      setTab('files');
      for (const file of picked) {
        uploadQueue.current = uploadQueue.current.then(() => runUpload(file)).then(() => undefined);
      }
    },
    [runUpload],
  );

  // 全屏拖拽感知
  useEffect(() => {
    if (authState !== 'ready') return;
    const hasFiles = (e: DragEvent) =>
      Array.from(e.dataTransfer?.types ?? []).includes('Files');
    const onDragEnter = (e: DragEvent) => {
      if (!hasFiles(e)) return;
      e.preventDefault();
      dragCounter.current += 1;
      setDragging(true);
    };
    const onDragOver = (e: DragEvent) => {
      if (hasFiles(e)) e.preventDefault();
    };
    const onDragLeave = (e: DragEvent) => {
      if (!hasFiles(e)) return;
      dragCounter.current = Math.max(0, dragCounter.current - 1);
      if (dragCounter.current === 0) setDragging(false);
    };
    const onDrop = (e: DragEvent) => {
      if (!hasFiles(e)) return;
      e.preventDefault();
      dragCounter.current = 0;
      setDragging(false);
      enqueueUploads(Array.from(e.dataTransfer?.files ?? []));
    };
    window.addEventListener('dragenter', onDragEnter);
    window.addEventListener('dragover', onDragOver);
    window.addEventListener('dragleave', onDragLeave);
    window.addEventListener('drop', onDrop);
    return () => {
      window.removeEventListener('dragenter', onDragEnter);
      window.removeEventListener('dragover', onDragOver);
      window.removeEventListener('dragleave', onDragLeave);
      window.removeEventListener('drop', onDrop);
    };
  }, [authState, enqueueUploads]);

  // 剪贴板区 Ctrl+V 粘贴截图：自动上传并引用为图片条目
  useEffect(() => {
    if (authState !== 'ready') return;
    const onPaste = (e: ClipboardEvent) => {
      if (tabRef.current !== 'clipboard') return;
      const imageItem = Array.from(e.clipboardData?.items ?? []).find((item) =>
        item.type.startsWith('image/'),
      );
      const blob = imageItem?.getAsFile();
      if (!blob) return;
      e.preventDefault();
      const ext = blob.type.split('/')[1] ?? 'png';
      const file = new File([blob], `clipboard-${Date.now()}.${ext}`, { type: blob.type });
      uploadQueue.current = uploadQueue.current
        .then(async () => {
          const fileId = await runUpload(file);
          if (fileId) {
            await api.sendClipboardImage(fileId);
            void refreshClipboard();
          }
        })
        .then(() => undefined)
        .catch((err: unknown) => {
          toast('error', err instanceof Error ? err.message : '图片发送失败');
        });
    };
    window.addEventListener('paste', onPaste);
    return () => window.removeEventListener('paste', onPaste);
  }, [authState, runUpload, refreshClipboard, toast]);

  const handleDeleteFile = useCallback(
    async (file: FileDto) => {
      try {
        await api.deleteFile(file.id);
        toast('success', `已删除：${file.name}`);
        void refreshFiles();
        void refreshInfo();
      } catch (e) {
        toast('error', e instanceof Error ? e.message : '删除失败');
      }
    },
    [refreshFiles, refreshInfo, toast],
  );

  const handleSendText = useCallback(
    async (content: string): Promise<boolean> => {
      try {
        await api.sendClipboardText(content);
        void refreshClipboard();
        return true;
      } catch (e) {
        toast('error', e instanceof Error ? e.message : '发送失败');
        return false;
      }
    },
    [refreshClipboard, toast],
  );

  const canDeleteOwned = useCallback(
    (ownerDeviceId: string | null) =>
      Boolean(
        me &&
          (me.hostAdmin ||
            me.canDeleteAll ||
            (me.deviceId !== null && me.deviceId === ownerDeviceId)),
      ),
    [me],
  );

  if (authState === 'loading') {
    return (
      <div className="flex min-h-full items-center justify-center">
        <p className="num text-xs tracking-[0.2em] text-[#71717A]">JFILE LOADING…</p>
      </div>
    );
  }

  if (authState === 'pairing') {
    return (
      <>
        <PinPairing
          onPaired={() => {
            void refreshMe().catch(() => undefined);
            setAuthState('ready');
          }}
          toast={toast}
        />
        <Toasts toasts={toasts} />
      </>
    );
  }

  return (
    <div className="min-h-full">
      <Header
        tab={tab}
        onTabChange={setTab}
        info={info}
        onOpenQr={() => setQrOpen(true)}
        showSettings={Boolean(me && (me.hostAdmin || me.canConfigure))}
        showQr={Boolean(me && (me.hostAdmin || me.canConfigure || !me.authEnabled))}
      />

      <main className="mx-auto max-w-[1120px] px-4 py-5 sm:px-6 sm:py-7">
        {tab === 'files' ? (
          <FilesPanel
            files={files}
            total={fileTotal}
            uploads={uploads}
            ttl={ttl}
            onTtlChange={setTtl}
            onPickFiles={enqueueUploads}
            onDelete={(file) => void handleDeleteFile(file)}
            canDelete={(file) => canDeleteOwned(file.ownerDeviceId)}
            onPreview={setPreview}
            toast={toast}
          />
        ) : tab === 'settings' && me ? (
          <SettingsPanel
            me={me}
            toast={toast}
            onConfigChanged={() => {
              void refreshInfo();
              void refreshFiles();
            }}
          />
        ) : (
          <ClipboardPanel
            items={clipboard}
            onSendText={handleSendText}
            onDelete={(item) => {
              api
                .deleteClipboard(item.id)
                .then(() => refreshClipboard())
                .catch((e: unknown) =>
                  toast('error', e instanceof Error ? e.message : '删除失败'),
                );
            }}
            onClearAll={() => {
              api
                .clearClipboard()
                .then(() => {
                  toast('success', '剪贴板已清空');
                  return refreshClipboard();
                })
                .catch((e: unknown) =>
                  toast('error', e instanceof Error ? e.message : '清空失败'),
                );
            }}
            canDelete={(item) => canDeleteOwned(item.ownerDeviceId)}
            canClearAll={Boolean(me && (me.hostAdmin || me.canDeleteAll))}
            toast={toast}
          />
        )}

        <footer className="num mt-10 flex flex-wrap items-center justify-between gap-2 border-t border-[#E4E4E7] pt-4 pb-2 text-[11px] tracking-wide text-[#71717A]">
          <span>JFILE v2 · LAN TRANSFER</span>
          <span>
            {info ? `${info.hostName} · :${info.port} · ${info.onlineDevices} ONLINE` : ''}
          </span>
        </footer>
      </main>

      {dragging && (
        <div className="pointer-events-none fixed inset-0 z-[60] flex items-center justify-center bg-white/70 p-4">
          <div className="flex h-full w-full items-center justify-center rounded-[4px] border-2 border-dashed border-[#FF4F00]">
            <p className="num text-sm font-semibold tracking-[0.2em] text-[#FF4F00]">
              RELEASE TO UPLOAD
            </p>
          </div>
        </div>
      )}

      {qrOpen && <QrModal info={info} onClose={() => setQrOpen(false)} />}
      {preview && <PreviewModal file={preview} onClose={() => setPreview(null)} />}
      <Toasts toasts={toasts} />
    </div>
  );
}
