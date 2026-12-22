import { ArrowUp, LoaderCircle, RotateCw } from 'lucide-react';
import { useEffect, useRef, useState, type FormEvent, type KeyboardEvent } from 'react';
import { Answer } from './Answer';
import type { Conversation } from './useConversation';

const CONFIRM = 'Да, подтверждаю';
const SUGGESTIONS = ['Подбери букет с пионами до 35 000\u00a0₸', 'Какие условия доставки 8 Марта?', 'Проверь наличие и оформи самый популярный букет'];

function Live({ name, label }: { name?: string; label: string }) {
  return (
    <p data-testid="ai-tool" data-state="running" className="flex items-center gap-2 text-sm text-muted">
      <LoaderCircle aria-hidden="true" className="size-4 shrink-0 animate-spin text-rose" />
      {label}
      {name && <span className="font-mono text-xs">{name}</span>}
    </p>
  );
}

/** Message log and composer; the surrounding widget or page provides the frame. */
export function ChatView({ chat, onOpenOrder }: { chat: Conversation; onOpenOrder?: () => void }) {
  const [draft, setDraft] = useState('');
  const input = useRef<HTMLTextAreaElement>(null);
  const log = useRef<HTMLDivElement>(null);
  const { messages, busy, restoring, tools, failure } = chat;

  useEffect(() => {
    chat.restore();
    input.current?.focus({ preventScroll: true });
  }, []);

  useEffect(() => {
    // Keep the start of a long answer in view: show the last question at the top.
    const box = log.current!;
    const last = box.querySelectorAll<HTMLElement>('[data-testid=ai-message-user]');
    const question = last[last.length - 1];
    // A draft waiting for consent sits at the end: show its button instead.
    const answered = question && !busy && !messages[messages.length - 1]?.done?.awaitingConfirmation;
    box.scrollTo(0, answered ? question.offsetTop - 16 : box.scrollHeight);
  }, [messages, tools, busy, failure]);

  // The input loses focus while disabled: give it back with the answer.
  const wasBusy = useRef(false);
  useEffect(() => {
    if (wasBusy.current && !busy) input.current?.focus({ preventScroll: true });
    wasBusy.current = busy;
  }, [busy]);

  function submit(e?: FormEvent) {
    e?.preventDefault();
    if (busy || restoring || !draft.trim()) return;
    chat.send(draft);
    setDraft('');
  }

  function onKey(e: KeyboardEvent) {
    if (e.key === 'Enter' && !e.shiftKey && !e.nativeEvent.isComposing) submit(e);
  }

  return (
    <>
      <div ref={log} role="log" aria-live="polite" aria-label="Разговор с флористом" tabIndex={0} className="relative min-h-0 flex-1 space-y-4 overflow-y-auto overscroll-contain p-4 sm:p-5">
        {restoring && <p className="text-sm text-muted">Вспоминаем разговор…</p>}
        {!restoring && messages.length === 0 && (
          <div>
            <p className="font-display text-2xl leading-snug">Расскажите, кому и по какому поводу букет.</p>
            <p className="mt-1 text-sm text-muted">Подскажу по уходу и доставке, проверю наличие и оформлю заказ.</p>
            <div className="mt-4 flex flex-col items-start gap-2">
              {SUGGESTIONS.map((s) => (
                <button key={s} type="button" onClick={() => chat.send(s)} className="btn btn-ghost !justify-start !rounded-2xl bg-card !px-4 !text-left !font-semibold">
                  {s}
                </button>
              ))}
            </div>
          </div>
        )}
        {messages.map((m, i) =>
          m.role === 'user' ? (
            <p key={i} data-testid="ai-message-user" className="ml-auto w-fit max-w-[85%] rounded-2xl rounded-br-sm bg-emerald px-4 py-2.5 whitespace-pre-wrap text-on-emerald">
              {m.text}
            </p>
          ) : (
            <Answer key={i} message={m} onOpenOrder={onOpenOrder} onConfirm={i === messages.length - 1 && !busy ? () => chat.send(CONFIRM) : undefined} />
          ),
        )}
        {busy && (tools.length ? tools.map((t, i) => <Live key={i} {...t} />) : <Live label="Флорист думает…" />)}
        {failure && (
          <div role="alert" className="alert">
            <p>{failure.text}</p>
            <button type="button" onClick={chat.retry} className="btn btn-ghost mt-2 bg-card">
              <RotateCw aria-hidden="true" className="size-4" />
              Повторить
            </button>
          </div>
        )}
      </div>

      <form onSubmit={submit} className="flex items-end gap-2 border-t border-line bg-card p-3">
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
          onKeyDown={onKey}
          className="input resize-none disabled:opacity-60"
        />
        <button type="submit" data-testid="ai-send" aria-label="Отправить" disabled={busy || restoring || !draft.trim()} className="btn btn-primary btn-icon">
          <ArrowUp aria-hidden="true" className="size-5" />
        </button>
      </form>
    </>
  );
}
