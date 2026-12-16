import { useState } from 'react';
import QRCode from 'react-qr-code';
import { X } from 'lucide-react';
import type { SystemInfo } from '../types';

interface Props {
  info: SystemInfo | null;
  onClose: () => void;
}

/** 扫码连接弹窗：二维码内容为局域网访问地址，手机扫码后输入 PIN 配对。 */
export default function QrModal({ info, onClose }: Props) {
  const addresses = info?.addresses ?? [];
  const [selected, setSelected] = useState(0);
  const current = addresses[Math.min(selected, Math.max(addresses.length - 1, 0))];

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/40 px-4"
      onClick={onClose}
    >
      <div
        className="modal-in w-full max-w-[360px] rounded-[4px] border border-[#E4E4E7] bg-white p-6"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="flex items-center justify-between">
          <h2 className="num text-[13px] font-semibold tracking-[0.14em]">CONNECT DEVICE</h2>
          <button
            type="button"
            onClick={onClose}
            aria-label="关闭"
            className="flex h-8 w-8 items-center justify-center rounded-[3px] text-[#71717A] hover:bg-[#FAFAFA] hover:text-[#18181B]"
          >
            <X size={16} strokeWidth={1.5} />
          </button>
        </div>

        {current ? (
          <>
            <div className="mt-5 flex justify-center border border-[#E4E4E7] bg-white p-5">
              <QRCode value={current.url} size={208} fgColor="#18181B" bgColor="#FFFFFF" />
            </div>
            <p className="num mt-4 text-center text-sm font-semibold break-all">{current.url}</p>
            <p className="mt-1.5 text-center text-xs leading-relaxed text-[#71717A]">
              手机连接同一 Wi-Fi 后扫码打开，再输入主机控制台的 PIN 码配对
            </p>
            {addresses.length > 1 && (
              <div className="mt-4 flex flex-wrap justify-center gap-1.5">
                {addresses.map((addr, i) => (
                  <button
                    key={addr.ip}
                    type="button"
                    onClick={() => setSelected(i)}
                    className={`num rounded-[3px] border px-2.5 py-1 text-[11px] ${
                      i === selected
                        ? 'border-[#FF4F00] text-[#FF4F00]'
                        : 'border-[#E4E4E7] text-[#71717A] hover:text-[#18181B]'
                    }`}
                  >
                    {addr.ip}
                  </button>
                ))}
              </div>
            )}
          </>
        ) : (
          <p className="mt-5 text-sm leading-relaxed text-[#71717A]">
            未检测到局域网地址，请确认主机已连接 Wi-Fi 或网线。
          </p>
        )}
      </div>
    </div>
  );
}
