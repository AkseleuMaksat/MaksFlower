import { motion } from 'framer-motion';
import { Check, LoaderCircle, Undo2, X } from 'lucide-react';
import { time } from '../format';
import type { Order } from '../types';
import { sagaSteps, type Step } from './saga';

const DOT: Record<Step['state'], string> = {
  done: 'border-emerald bg-emerald text-on-emerald',
  active: 'border-rose bg-card text-rose-ink',
  idle: 'border-line bg-card text-muted',
  failed: 'border-danger bg-danger-soft text-danger',
};

function Icon({ step }: { step: Step }) {
  if (step.id === 'STOCK_RELEASED') return <Undo2 className="size-4" />;
  if (step.state === 'done') return <Check className="size-4" />;
  if (step.state === 'failed') return <X className="size-4" />;
  if (step.state === 'active') return <LoaderCircle className="size-4 animate-spin" />;
  return <span className="size-1.5 rounded-full bg-current" />;
}

export function SagaTimeline({ order }: { order: Order }) {
  const steps = sagaSteps(order);
  return (
    <ol data-testid="saga-timeline">
      {steps.map((step, i) => (
        <motion.li
          key={step.id}
          initial={{ opacity: 0, x: -8 }}
          animate={{ opacity: 1, x: 0 }}
          data-testid="saga-step"
          data-status={step.id}
          data-state={step.state}
          className="relative flex gap-4 pb-5 last:pb-0"
        >
          {i < steps.length - 1 && (
            <span aria-hidden="true" className={`absolute top-8 bottom-0 left-[15px] w-px ${steps[i + 1].state === 'failed' ? 'bg-danger' : step.state === 'done' ? 'bg-emerald' : 'bg-line'}`} />
          )}
          <span aria-hidden="true" className={`grid size-8 shrink-0 place-items-center rounded-full border ${DOT[step.state]}`}>
            <Icon step={step} />
          </span>
          <span className="flex min-w-0 flex-1 items-baseline justify-between gap-x-2">
            <span className="min-w-0">
              <span className={`block text-sm font-bold ${step.state === 'failed' ? 'text-danger' : step.state === 'idle' ? 'text-muted' : ''}`}>{step.label}</span>
              <span className="block text-xs text-muted">{step.note}</span>
              <span className="block font-mono text-[0.65rem] tracking-wide text-muted">{step.id}</span>
            </span>
            {step.at && (
              <time dateTime={step.at} className="font-mono text-xs whitespace-nowrap text-muted tabular-nums">
                {time(step.at)}
              </time>
            )}
          </span>
        </motion.li>
      ))}
    </ol>
  );
}
