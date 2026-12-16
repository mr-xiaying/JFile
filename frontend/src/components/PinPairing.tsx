import { useEffect, useRef, useState } from 'react';
import { ArrowRight } from 'lucide-react';
import { api, ApiError } from '../api';

interface Props {
  onPaired: () => void;
  toast: (kind: 'success' | 'error', message: string) => void;
}

/** 极简瑞士风 6 位 PIN 配对页：自动聚焦、逐格前进、支持粘贴整串。 */
export default function PinPairing({ onPaired, toast }: Props) {
  const [digits, setDigits] = useState<string[]>(Array(6).fill(''));
  const [deviceName, setDeviceName] = useState(() => guessDeviceName());
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState('');
  const inputs = useRef<Array<HTMLInputElement | null>>([]);

  useEffect(() => {
    inputs.current[0]?.focus();
  }, []);

  const submit = async (pin: string) => {
    if (pin.length !== 6 || submitting) return;
    setSubmitting(true);
    setError('');
    try {
      await api.pair(pin, deviceName.trim());
      toast('success', '配对成功');
      onPaired();
    } catch (e) {
      const message = e instanceof ApiError ? e.message : '配对失败，请重试';
      setError(message);
      setDigits(Array(6).fill(''));
      inputs.current[0]?.focus();
    } finally {
      setSubmitting(false);
    }
  };

  const setDigit = (index: number, value: string) => {
    const digit = value.replace(/\D/g, '').slice(-1);
    const next = [...digits];
    next[index] = digit;
    setDigits(next);
    if (digit && index < 5) {
      inputs.current[index + 1]?.focus();
    }
    if (next.every((d) => d !== '')) {
      void submit(next.join(''));
    }
  };

  const onKeyDown = (index: number, e: React.KeyboardEvent<HTMLInputElement>) => {
    if (e.key === 'Backspace' && !digits[index] && index > 0) {
      inputs.current[index - 1]?.focus();
    }
    if (e.key === 'ArrowLeft' && index > 0) inputs.current[index - 1]?.focus();
    if (e.key === 'ArrowRight' && index < 5) inputs.current[index + 1]?.focus();
  };

  const onPaste = (e: React.ClipboardEvent) => {
    const text = e.clipboardData.getData('text').replace(/\D/g, '').slice(0, 6);
    if (!text) return;
    e.preventDefault();
    const next = Array(6).fill('');
    text.split('').forEach((d, i) => {
      next[i] = d;
    });
    setDigits(next);
    inputs.current[Math.min(text.length, 5)]?.focus();
    if (text.length === 6) {
      void submit(text);
    }
  };

  return (
    <div className="flex min-h-full items-center justify-center px-4 py-10">
      <div className="w-full max-w-[380px] rounded-[4px] border border-[#E4E4E7] bg-white p-6 sm:p-8">
        <div className="flex items-center gap-2">
          <span className="inline-block h-2.5 w-2.5 bg-[#FF4F00]" />
          <span className="num text-lg font-bold tracking-[0.18em]">JFILE</span>
        </div>
        <p className="mt-5 text-sm leading-relaxed text-[#71717A]">
          这台设备尚未配对。请输入主机控制台显示的 6 位 PIN 码。
        </p>

        <div className="mt-6 flex justify-between gap-2" onPaste={onPaste}>
          {digits.map((digit, i) => (
            <input
              key={i}
              ref={(el) => {
                inputs.current[i] = el;
              }}
              value={digit}
              onChange={(e) => setDigit(i, e.target.value)}
              onKeyDown={(e) => onKeyDown(i, e)}
              inputMode="numeric"
              autoComplete={i === 0 ? 'one-time-code' : 'off'}
              aria-label={`PIN 第 ${i + 1} 位`}
              className="num h-14 w-full min-w-0 rounded-[3px] border border-[#E4E4E7] bg-[#FAFAFA] text-center text-2xl font-semibold text-[#18181B] caret-[#FF4F00] outline-none focus:border-[#FF4F00]"
            />
          ))}
        </div>

        <label className="mt-6 block">
          <span className="num text-[11px] tracking-[0.14em] text-[#71717A]">DEVICE NAME</span>
          <input
            value={deviceName}
            onChange={(e) => setDeviceName(e.target.value)}
            maxLength={64}
            placeholder="给这台设备起个名字"
            className="mt-1.5 h-10 w-full rounded-[3px] border border-[#E4E4E7] bg-white px-3 text-sm outline-none focus:border-[#18181B]"
          />
        </label>

        {error && <p className="mt-4 text-[13px] text-[#FF4F00]">{error}</p>}

        <button
          type="button"
          disabled={submitting || digits.some((d) => d === '')}
          onClick={() => void submit(digits.join(''))}
          className="mt-6 flex h-11 w-full items-center justify-center gap-2 rounded-[3px] bg-[#FF4F00] text-sm font-semibold text-white transition-opacity disabled:cursor-not-allowed disabled:opacity-35"
        >
          {submitting ? '配对中…' : '配对连接'}
          <ArrowRight size={16} strokeWidth={1.5} />
        </button>
      </div>
    </div>
  );
}

export function guessDeviceName(): string {
  const ua = navigator.userAgent;
  if (/iPhone/i.test(ua)) return 'iPhone';
  if (/iPad/i.test(ua)) return 'iPad';
  if (/Android/i.test(ua)) return 'Android 手机';
  if (/Macintosh/i.test(ua)) return 'Mac';
  if (/Windows/i.test(ua)) return 'Windows 电脑';
  return '';
}
