import { Clock3 } from 'lucide-react';
import { endsAfter, formatDate, formatMoment } from '../lib/time';
import { Notice } from './Notice';

interface Props {
  travelDate: string;
  /** When the plan is deleted. Before it is made, this is 48 hours from now. */
  expiresAt: string | number;
  /** Whether the plan exists already. */
  made?: boolean;
}

/** Plans are deleted after 48 hours, also when the meeting is later. Nobody should find out too late. */
export function PlanLifetime({ travelDate, expiresAt, made = false }: Props) {
  const deleted = formatMoment(expiresAt);
  if (travelDate && endsAfter(travelDate, expiresAt)) {
    return (
      <Notice kind="warning" title="This plan is deleted before the meeting">
        <p>
          Plans are kept for 48 hours{made ? '' : ' after you create them'}. This one is deleted on <strong>{deleted}</strong>, and you meet on{' '}
          {formatDate(travelDate)}. Save your journey before then, for example as a screenshot.
        </p>
      </Notice>
    );
  }
  return (
    <p className="lifetime">
      <Clock3 aria-hidden /> Plans are deleted after 48 hours: this one on {deleted}.
    </p>
  );
}
