import { MessageCircle, RotateCcw } from 'lucide-react';
import { useEffect, useRef, useState } from 'react';
import { isPhone } from '../format';
import { CloseButton } from '../ui/Dialog';
import { ChatView } from './ChatView';
import type { Conversation } from './useConversation';

/** Floating button and panel: full screen (modal) on phones, a card beside the page on wider screens. */
export function ChatWidget({ chat }: { chat: Conversation }) {
  const [open, setOpen] = useState(false);
  const dialog = useRef<HTMLDialogElement>(null);
  const opener = useRef<HTMLButtonElement>(null);

  function show() {
    const el = dialog.current!;
    if (isPhone()) el.showModal();
    else el.show();
    setOpen(true);
  }

  function close() {
    dialog.current?.close();
    setOpen(false);
    requestAnimationFrame(() => opener.current?.focus({ preventScroll: true }));
  }

  useEffect(() => {
    if (!open) return;
    const onKey = (e: KeyboardEvent) => {
      // Escape belongs to a checkout drawer while it is open above the chat.
      if (e.key === 'Escape' && !document.querySelector('dialog:modal:not([data-testid="ai-panel"])')) close();
    };
    document.addEventListener('keydown', onKey);
    return () => document.removeEventListener('keydown', onKey);
  }, [open]);

  return (
    <>
      <button
        ref={opener}
        type="button"
        data-testid="ai-open"
        aria-haspopup="dialog"
        aria-label="AI-флорист"
        onClick={show}
        className={`btn btn-primary fixed right-4 bottom-[calc(4.75rem+env(safe-area-inset-bottom))] z-30 size-14 !p-0 shadow-lift md:right-6 md:bottom-6 ${open ? 'invisible' : ''}`}
      >
        <MessageCircle aria-hidden="true" className="size-6" />
      </button>

      <dialog
        ref={dialog}
        data-testid="ai-panel"
        aria-labelledby="ai-title"
        onClose={() => setOpen(false)}
        className="fixed inset-0 z-50 m-0 h-dvh max-h-none w-full max-w-none flex-col overflow-hidden bg-paper p-0 text-ink open:flex md:top-auto md:right-6 md:bottom-6 md:left-auto md:h-[min(42rem,calc(100dvh-3rem))] md:w-[26rem] md:rounded-3xl md:border md:border-line md:shadow-lift"
      >
        <header className="flex items-center gap-2 border-b border-line bg-card px-4 py-2">
          <h2 id="ai-title" className="min-w-0 flex-1 text-2xl text-emerald">
            AI-флорист
          </h2>
          <button type="button" onClick={chat.reset} disabled={chat.messages.length === 0} aria-label="Новый разговор" title="Новый разговор" className="btn btn-ghost btn-icon">
            <RotateCcw aria-hidden="true" className="size-4" />
          </button>
          <CloseButton onClick={close} />
        </header>
        {open && <ChatView chat={chat} onOpenOrder={() => isPhone() && close()} />}
      </dialog>
    </>
  );
}
