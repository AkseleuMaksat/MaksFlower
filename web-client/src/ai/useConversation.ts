import { useEffect, useRef, useState } from 'react';
import { ApiError } from '../api';
import { ask, BROKEN, forgetSession, history, sessionId, type Message } from './ask';

export interface LiveTool {
  name: string;
  label: string;
}

export interface Conversation {
  messages: Message[];
  busy: boolean;
  restoring: boolean;
  tools: LiveTool[];
  failure: { text: string; message: string } | null;
  /** Loads the history of this browser tab once. */
  restore: () => void;
  send: (text: string) => void;
  retry: () => void;
  reset: () => void;
}

/** One conversation shared by the floating widget and the /ai page. */
export function useConversation(): Conversation {
  const [messages, setMessages] = useState<Message[]>([]);
  const [busy, setBusy] = useState(false);
  const [restoring, setRestoring] = useState(false);
  const [tools, setTools] = useState<LiveTool[]>([]);
  const [failure, setFailure] = useState<Conversation['failure']>(null);
  const request = useRef<AbortController | null>(null);
  const restored = useRef(false);

  useEffect(() => () => request.current?.abort(), []);

  async function restore() {
    if (restored.current) return;
    restored.current = true;
    const id = sessionId();
    setRestoring(true);
    try {
      const list = await history(id);
      if (id === sessionId()) setMessages(list);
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
    setTools([]);
    try {
      const done = await ask(message, controller.signal, (name, label) => setTools((list) => [...list, { name, label }]));
      if (controller.signal.aborted) return;
      setMessages((list) => [...list, { role: 'assistant', text: done.answer, done }]);
    } catch (e) {
      if (controller.signal.aborted) return;
      // Anything that is not ApiError here is a dropped or garbled stream.
      setFailure({ text: e instanceof ApiError ? e.message : BROKEN, message });
    }
    setBusy(false);
  }

  return {
    messages,
    busy,
    restoring,
    tools,
    failure,
    restore: () => void restore(),
    send(text) {
      const message = text.trim();
      if (!message || busy || restoring) return;
      setMessages((list) => [...list, { role: 'user', text: message }]);
      void run(message);
    },
    retry: () => void (failure && run(failure.message)),
    reset() {
      request.current?.abort();
      forgetSession();
      setMessages([]);
      setTools([]);
      setFailure(null);
      setBusy(false);
    },
  };
}
