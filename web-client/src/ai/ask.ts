import { api, ApiError, postStream } from '../api';
import { readSse } from '../sse';
import type { ChatDone } from '../types';
import { uuid } from '../uuid';

const SESSION_KEY = 'mf.ai.session';
export const BROKEN = 'Связь прервалась, ответ не получен.';

export interface Message {
  role: 'user' | 'assistant';
  text: string;
  done?: ChatDone;
}

export const sessionId = () => {
  let id = sessionStorage.getItem(SESSION_KEY);
  if (!id) sessionStorage.setItem(SESSION_KEY, (id = uuid()));
  return id;
};

export const forgetSession = () => sessionStorage.removeItem(SESSION_KEY);

export const history = (id: string) => api<Message[]>(`/api/v1/ai/chat/${id}`, { auth: 'guest' });

/** Resolves with the `done` event; anything else is an error with a text for the customer. */
export async function ask(message: string, signal: AbortSignal, onTool: (name: string, label: string) => void): Promise<ChatDone> {
  const res = await postStream('/api/v1/ai/chat', { sessionId: sessionId(), message }, signal);
  for await (const { event, data } of readSse(res.body!)) {
    if (event === 'tool') {
      const tool = JSON.parse(data);
      onTool(tool.name, tool.label);
    } else if (event === 'done') return JSON.parse(data);
    else if (event === 'error') throw new ApiError(503, 'ai-unavailable', JSON.parse(data).detail || 'AI-флорист временно недоступен.');
  }
  throw new ApiError(0, 'no-done', BROKEN);
}
