import { CircleAlert, CircleCheck, Info, TriangleAlert } from 'lucide-react';
import type { ReactNode } from 'react';

const ICONS = { error: CircleAlert, warning: TriangleAlert, info: Info, success: CircleCheck };

interface Props {
  kind: keyof typeof ICONS;
  title?: string;
  children?: ReactNode;
  action?: ReactNode;
}

/** Errors are announced at once, and everything else when the person pauses. */
export function Notice({ kind, title, children, action }: Props) {
  const Icon = ICONS[kind];
  return (
    <div className={`notice notice-${kind}`} role={kind === 'error' ? 'alert' : 'status'}>
      <Icon aria-hidden />
      <div>
        {title && <p className="notice-title">{title}</p>}
        {children}
        {action && <div className="notice-action">{action}</div>}
      </div>
    </div>
  );
}
