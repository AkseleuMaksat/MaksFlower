import { AnimatePresence, motion } from 'framer-motion';
import { Check, CircleAlert } from 'lucide-react';
import { useSyncExternalStore } from 'react';

interface Toast {
  id: number;
  text: string;
  bad?: boolean;
}

let toasts: Toast[] = [];
let nextId = 0;
const listeners = new Set<() => void>();

function set(next: Toast[]) {
  toasts = next;
  listeners.forEach((l) => l());
}

export function toast(text: string, bad?: boolean) {
  const id = ++nextId;
  set([...toasts.slice(-2), { id, text, bad }]);
  setTimeout(() => set(toasts.filter((t) => t.id !== id)), 4500);
}

const subscribe = (l: () => void) => {
  listeners.add(l);
  return () => listeners.delete(l);
};

export function Toasts() {
  const list = useSyncExternalStore(subscribe, () => toasts);
  return (
    <div role="status" className="pointer-events-none fixed inset-x-4 top-4 md:top-20 z-[60] flex flex-col items-center gap-2 sm:left-auto sm:items-end">
      <AnimatePresence>
        {list.map((t) => (
          <motion.p
            key={t.id}
            initial={{ opacity: 0, y: -8 }}
            animate={{ opacity: 1, y: 0 }}
            exit={{ opacity: 0 }}
            className="flex max-w-sm items-center gap-3 rounded-full border border-line bg-card py-2.5 pr-5 pl-4 text-sm font-semibold shadow-lift"
          >
            {t.bad ? <CircleAlert aria-hidden="true" className="size-4 shrink-0 text-danger" /> : <Check aria-hidden="true" className="size-4 shrink-0 text-ok" />}
            {t.text}
          </motion.p>
        ))}
      </AnimatePresence>
    </div>
  );
}
