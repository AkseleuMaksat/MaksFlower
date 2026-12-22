import { X } from 'lucide-react';
import { useLayoutEffect, useRef, type ReactNode } from 'react';

const SHAPE = {
  modal:
    'm-auto max-h-[calc(100dvh-1.5rem)] w-[min(58rem,calc(100%-1.5rem))] rounded-3xl animate-[rise_.25s_ease-out]',
  // A sheet from the bottom on phones, a drawer on the right from tablets up.
  drawer:
    'mt-auto mb-0 mx-0 max-h-[92dvh] w-full max-w-none rounded-t-3xl animate-[slide-up_.28s_ease-out] sm:mt-0 sm:ml-auto sm:h-dvh sm:max-h-none sm:w-[30rem] sm:rounded-t-none sm:rounded-l-3xl sm:animate-[slide-left_.28s_ease-out]',
};

/** Native modal dialog: the browser traps focus, handles Escape and returns focus on close. */
export function Dialog({
  variant,
  labelledBy,
  testid,
  onClose,
  children,
}: {
  variant: keyof typeof SHAPE;
  labelledBy: string;
  testid: string;
  onClose: () => void;
  children: ReactNode;
}) {
  const ref = useRef<HTMLDialogElement>(null);

  useLayoutEffect(() => {
    const dialog = ref.current!;
    dialog.showModal();
    return () => dialog.close();
  }, []);

  return (
    <dialog
      ref={ref}
      data-testid={testid}
      aria-labelledby={labelledBy}
      onCancel={(e) => {
        e.preventDefault();
        onClose();
      }}
      onClose={() => ref.current && !ref.current.open && onClose()}
      onClick={(e) => e.target === ref.current && onClose()}
      className={`overflow-y-auto overscroll-contain bg-paper p-0 text-ink shadow-lift ${SHAPE[variant]}`}
    >
      {children}
    </dialog>
  );
}

export function CloseButton({ onClick, className = '' }: { onClick: () => void; className?: string }) {
  return (
    <button type="button" onClick={onClick} aria-label="Закрыть" className={`btn btn-ghost btn-icon bg-card ${className}`}>
      <X aria-hidden="true" className="size-5" />
    </button>
  );
}
