import { Bar, BarChart, CartesianGrid, Legend, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';
import { count, time } from '../format';
import type { AiSummary } from '../types';

const AXIS = { fill: 'var(--color-muted)', fontSize: 11, fontFamily: 'var(--font-mono)' };
const TIP = {
  contentStyle: { background: 'var(--color-card)', border: '1px solid var(--color-line)', borderRadius: 12, fontSize: 12 },
  itemStyle: { color: 'var(--color-ink)' },
  labelStyle: { color: 'var(--color-muted)' },
  cursor: { fill: 'var(--color-sage)' },
};

export function TokensChart({ recent }: { recent: AiSummary['recent'] }) {
  // Newest first from the server; a chart reads left to right.
  const data = [...recent].reverse().map((r) => ({ at: time(r.createdAt), Prompt: r.promptTokens, Completion: r.completionTokens }));
  return (
    <div role="img" aria-label={`Токены по последним ${data.length} обращениям к модели; значения есть в таблице ниже`} className="h-64">
      <ResponsiveContainer width="100%" height="100%">
        <BarChart data={data} margin={{ top: 4, right: 4, left: -12, bottom: 0 }}>
          <CartesianGrid vertical={false} stroke="var(--color-line)" />
          <XAxis dataKey="at" tick={AXIS} tickLine={false} axisLine={false} minTickGap={24} />
          <YAxis tick={AXIS} tickLine={false} axisLine={false} />
          <Tooltip {...TIP} />
          <Legend wrapperStyle={{ fontSize: 12 }} />
          <Bar dataKey="Prompt" stackId="t" fill="var(--color-emerald)" isAnimationActive={false} />
          <Bar dataKey="Completion" stackId="t" fill="var(--color-rose)" radius={[3, 3, 0, 0]} isAnimationActive={false} />
        </BarChart>
      </ResponsiveContainer>
    </div>
  );
}

export function ToolsChart({ tools }: { tools: AiSummary['topTools'] }) {
  return (
    <div role="img" aria-label={`Вызовы инструментов: ${tools.map((t) => `${t.name} — ${count(t.calls)}`).join(', ')}`} className="h-64">
      <ResponsiveContainer width="100%" height="100%">
        <BarChart data={tools} layout="vertical" margin={{ top: 4, right: 36, left: 0, bottom: 0 }}>
          <XAxis type="number" hide />
          <YAxis type="category" dataKey="name" width={168} tick={AXIS} tickLine={false} axisLine={false} />
          <Tooltip {...TIP} />
          <Bar dataKey="calls" name="Вызовы" fill="var(--color-emerald)" radius={[0, 4, 4, 0]} barSize={18} isAnimationActive={false} label={{ position: 'right', fill: 'var(--color-ink)', fontSize: 11 }} />
        </BarChart>
      </ResponsiveContainer>
    </div>
  );
}
