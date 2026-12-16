import { Check, X } from 'lucide-react';

export interface Toast {
  id: number;
  kind: 'success' | 'error';
  message: string;
}

/** 右下角极简黑底白字 Toast，无打扰反馈。 */
export default function Toasts({ toasts }: { toasts: Toast[] }) {
  return (
    <div className="pointer-events-none fixed right-4 bottom-4 z-[70] flex w-[calc(100vw-2rem)] max-w-sm flex-col items-end gap-2">
      {toasts.map((toast) => (
        <div
          key={toast.id}
          className="toast-in pointer-events-auto flex items-start gap-2 rounded-[3px] bg-[#18181B] px-3.5 py-2.5 text-[13px] leading-snug text-white"
        >
          {toast.kind === 'success' ? (
            <Check size={15} strokeWidth={2} className="mt-px shrink-0 text-[#FF4F00]" />
          ) : (
            <X size={15} strokeWidth={2} className="mt-px shrink-0 text-[#FF4F00]" />
          )}
          <span className="break-all">{toast.message}</span>
        </div>
      ))}
    </div>
  );
}
