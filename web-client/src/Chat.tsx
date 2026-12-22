import { useEffect, useRef, useState, type FormEvent, type KeyboardEvent } from 'react';
import { api, ApiError, postStream } from './api';
import { usd } from './format';
import { Link } from './router';
import { readSse } from './sse';
import type { ChatDone } from './types';
import { uuid } from './uuid';

const SESSION_KEY = 'mf.ai.session';
const CONFIRM = 'Да, подтверждаю';
const SUGGESTIONS = ['Сколько стоит доставка?', 'Подбери букет до 20 000 ₸', 'Как ухаживать за пионами?'];
const SOURCES: Record<string, string> = {
  'delivery.md': 'Доставка',
  'care.md': 'Уход',
  'returns.md': 'Замена и возврат',
  'gift-guide.md': 'Выбор букета',
};
const BROKEN = 'Связь прервалась, ответ не получен.';

interface Message {
  role: 'user' | 'assistant';
  text: string;
  steps?: string[];
  done?: ChatDone;
}

const sessionId = () => {
  let id = sessionStorage.getItem(SESSION_KEY);
  if (!id) sessionStorage.setItem(SESSION_KEY, (id = uuid()));
  return id;
};

/** Resolves with the `done` event; anything else is an error with a text for the customer. */
async function ask(message: string, signal: AbortSignal, onTool: (label: string) => void): Promise<ChatDone> {
  const res = await postStream('/api/v1/ai/chat', { sessionId: sessionId(), message }, signal);
  for await (const { event, data } of readSse(res.body!)) {
    if (event === 'tool') onTool(JSON.parse(data).label);
    else if (event === 'done') return JSON.parse(data);
    else if (event === 'error') {
      throw new ApiError(503, 'ai-unavailable', JSON.parse(data).detail || 'AI-флорист временно недоступен.');
    }
  }
  throw new ApiError(0, 'no-done', BROKEN);
}

function Step({ label, running }: { label: string; running?: boolean }) {
  return (
    <p data-testid="ai-tool" data-state={running ? 'running' : 'done'} className="flex items-center gap-2 text-sm text-muted">
      {running ? (
        <span aria-hidden="true" className="size-3.5 shrink-0 animate-spin rounded-full border-2 border-line border-t-berry" />
      ) : (
        <span aria-hidden="true" className="w-3.5 shrink-0 text-center font-bold text-leaf">✓</span>
      )}
      {label}
    </p>
  );
}

export function Chat() {
  const [open, setOpen] = useState(false);
  const [messages, setMessages] = useState<Message[]>([]);
  const [draft, setDraft] = useState('');
  const [busy, setBusy] = useState(false);
  const [restoring, setRestoring] = useState(false);
  const [steps, setSteps] = useState<string[]>([]);
  const [failure, setFailure] = useState<{ text: string; message: string } | null>(null);
  const dialog = useRef<HTMLDialogElement>(null);
  const opener = useRef<HTMLButtonElement>(null);
  const input = useRef<HTMLTextAreaElement>(null);
  const log = useRef<HTMLDivElement>(null);
  const request = useRef<AbortController | null>(null);
  const restored = useRef(false);
  const wasOpen = useRef(false);

  useEffect(() => () => request.current?.abort(), []);

  useEffect(() => {
    const el = dialog.current!;
    if (open) {
      wasOpen.current = true;
      // Full screen on phones, so modal there; a card beside the page on wider screens.
      if (!el.open) matchMedia('(width < 40rem)').matches ? el.showModal() : el.show();
      input.current?.focus();
      void restore();
    } else if (wasOpen.current) {
      wasOpen.current = false;
      el.close();
      opener.current?.focus({ preventScroll: true });
    }
  }, [open]);

  useEffect(() => {
    if (!open) return;
    const onKey = (e: globalThis.KeyboardEvent) => {
      // Escape belongs to the order form while it is open above the chat.
      if (e.key === 'Escape' && !document.querySelector('dialog:modal:not([data-testid="ai-panel"])')) setOpen(false);
    };
    document.addEventListener('keydown', onKey);
    return () => document.removeEventListener('keydown', onKey);
  }, [open]);

  useEffect(() => {
    log.current?.scrollTo(0, log.current.scrollHeight);
  }, [open, messages, steps, busy, failure]);

  // The input loses focus while disabled: give it back with the answer.
  useEffect(() => {
    if (!busy && open) input.current?.focus();
  }, [busy]);

  async function restore() {
    if (restored.current) return;
    restored.current = true;
    const id = sessionId();
    setRestoring(true);
    try {
      const history = await api<Message[]>(`/api/v1/ai/chat/${id}`, { auth: 'guest' });
      if (id === sessionId()) setMessages(history);
    } catch {
      restored.current = false; // try again on the next open
    }
    setRestoring(false);
  }

  async function run(message: string) {
    const controller = new AbortController();
    request.current = controller;
    setBusy(true);
    setFailure(null);
    setSteps([]);
    const seen: string[] = [];
    try {
      const done = await ask(message, controller.signal, (label) => {
        seen.push(label);
        setSteps([...seen]);
      });
      if (controller.signal.aborted) return;
      setMessages((list) => [...list, { role: 'assistant', text: done.answer, steps: seen, done }]);
    } catch (e) {
      if (controller.signal.aborted) return;
      // Anything that is not ApiError here is a dropped or garbled stream.
      setFailure({ text: e instanceof ApiError ? e.message : BROKEN, message });
    }
    setBusy(false);
  }

  function send(text: string) {
    const message = text.trim();
    if (!message || busy || restoring) return;
    setMessages((list) => [...list, { role: 'user', text: message }]);
    void run(message);
  }

  function submit(e?: FormEvent) {
    e?.preventDefault();
    if (busy || restoring || !draft.trim()) return;
    send(draft);
    setDraft('');
  }

  function onInputKey(e: KeyboardEvent) {
    if (e.key === 'Enter' && !e.shiftKey && !e.nativeEvent.isComposing) submit(e);
  }

  function reset() {
    request.current?.abort();
    sessionStorage.removeItem(SESSION_KEY);
    setMessages([]);
    setDraft('');
    setSteps([]);
    setFailure(null);
    setBusy(false);
    input.current?.focus();
  }

  return (
    <>
      <button
        ref={opener}
        type="button"
        data-testid="ai-open"
        aria-haspopup="dialog"
        aria-label="AI-флорист"
        onClick={() => setOpen(true)}
        className={`btn btn-primary fixed right-4 bottom-4 z-40 size-14 !p-0 shadow-lg shadow-plum/30 sm:w-auto sm:!px-5 ${open ? 'hidden' : ''}`}
      >
        <svg aria-hidden="true" viewBox="0 0 24 24" className="size-6 fill-none stroke-current stroke-2">
          <path d="M21 12a8 8 0 0 1-8 8H4l2-3a8 8 0 1 1 15-5Z" strokeLinejoin="round" />
        </svg>
        <span className="hidden sm:inline">AI-флорист</span>
      </button>

      <dialog
        ref={dialog}
        data-testid="ai-panel"
        aria-labelledby="ai-title"
        onClose={() => setOpen(false)}
        className="fixed inset-0 z-50 m-0 h-dvh max-h-none w-full max-w-none flex-col overflow-hidden bg-paper p-0 text-ink open:flex sm:top-auto sm:right-4 sm:bottom-4 sm:left-auto sm:h-[min(40rem,calc(100dvh-2rem))] sm:w-[25rem] sm:rounded-3xl sm:border sm:border-line sm:shadow-2xl sm:shadow-plum/25"
      >
        <header className="flex items-center gap-2 border-b border-line bg-white px-4 pt-[max(0.5rem,env(safe-area-inset-top))] pb-2">
          <h2 id="ai-title" className="min-w-0 flex-1 text-xl font-bold text-plum">
            AI-флорист
          </h2>
          <button type="button" onClick={reset} disabled={messages.length === 0} className="btn btn-ghost !px-3">
            Новый разговор
          </button>
          <button type="button" onClick={() => setOpen(false)} aria-label="Закрыть" className="btn btn-ghost size-11 shrink-0 !p-0 text-xl">
            ×
          </button>
        </header>

        <div ref={log} role="log" aria-live="polite" className="flex-1 space-y-3 overflow-y-auto overscroll-contain p-4">
          {restoring && <p className="text-sm text-muted">Вспоминаем разговор…</p>}
          {!restoring && messages.length === 0 && (
            <>
              <p className="text-sm text-muted">Подскажу по уходу и доставке, подберу букет и оформлю заказ.</p>
              <div className="flex flex-col items-start gap-2">
                {SUGGESTIONS.map((s) => (
                  <button key={s} type="button" onClick={() => send(s)} className="btn btn-ghost bg-white !text-left">
                    {s}
                  </button>
                ))}
              </div>
            </>
          )}

          {messages.map((m, i) =>
            m.role === 'user' ? (
              <p key={i} data-testid="ai-message-user" className="ml-auto w-fit max-w-[85%] rounded-2xl rounded-br-md bg-plum px-4 py-2 whitespace-pre-wrap text-white">
                {m.text}
              </p>
            ) : (
              <div key={i} className="space-y-2">
                {m.steps?.map((label, n) => <Step key={n} label={label} />)}
                <p data-testid="ai-message-assistant" className="w-fit max-w-[92%] rounded-2xl rounded-bl-md border border-line bg-white px-4 py-2 whitespace-pre-wrap">
                  {m.text}
                </p>
                {m.done?.awaitingConfirmation && i === messages.length - 1 && (
                  <button type="button" data-testid="ai-confirm" onClick={() => send(CONFIRM)} className="btn btn-primary">
                    {CONFIRM}
                  </button>
                )}
                {m.done?.orderId && (
                  <Link
                    to={`/orders/${m.done.orderId}`}
                    data-testid="ai-order-link"
                    // On a phone the chat hides the page it has just opened.
                    onClickCapture={() => matchMedia('(width < 40rem)').matches && setOpen(false)}
                    className="btn btn-primary"
                  >
                    Открыть заказ и оплатить
                  </Link>
                )}
                {m.done && <Meta done={m.done} />}
              </div>
            ),
          )}

          {busy && (steps.length ? steps.map((label, n) => <Step key={n} label={label} running />) : <Step label="Флорист думает…" running />)}
          {failure && (
            <div className="alert">
              <p>{failure.text}</p>
              <button type="button" onClick={() => void run(failure.message)} className="btn btn-ghost mt-2 bg-white">
                Повторить
              </button>
            </div>
          )}
        </div>

        <form onSubmit={submit} className="flex items-end gap-2 border-t border-line bg-white px-3 pt-3 pb-[max(0.75rem,env(safe-area-inset-bottom))]">
          <textarea
            ref={input}
            data-testid="ai-input"
            aria-label="Сообщение флористу"
            placeholder="Спросите флориста…"
            rows={2}
            maxLength={1000}
            disabled={busy}
            value={draft}
            onChange={(e) => setDraft(e.target.value)}
            onKeyDown={onInputKey}
            className="input resize-none disabled:opacity-60"
          />
          <button type="submit" data-testid="ai-send" aria-label="Отправить" disabled={busy || restoring || !draft.trim()} className="btn btn-primary size-11 shrink-0 !p-0 text-xl">
            ↑
          </button>
        </form>
      </dialog>
    </>
  );
}

function Meta({ done }: { done: ChatDone }) {
  const sources = [...new Set(done.sources ?? [])].map((s) => SOURCES[s] ?? s);
  const usage = done.usage;
  return (
    <p className="text-xs text-muted">
      {usage && `${usage.promptTokens + usage.completionTokens} токенов · ${usd(usage.estimatedCostUsd)}`}
      {sources.length > 0 && <span className="block">Источники: {sources.join(', ')}</span>}
    </p>
  );
}
