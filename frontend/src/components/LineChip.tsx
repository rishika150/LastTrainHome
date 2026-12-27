import { TrainFront } from 'lucide-react';
import type { Line } from '../api/types';
import { lineColor, textOn } from '../lib/lines';

export function LineChip({ line, icon = false }: { line: Line; icon?: boolean }) {
  const color = lineColor(line);
  return (
    <span className="line-chip" style={{ background: color, color: textOn(color) }}>
      {icon && <TrainFront aria-hidden />} {line.name}
    </span>
  );
}
