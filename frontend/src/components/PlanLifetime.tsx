import { Clock3 } from 'lucide-react';
import { addDays, endsAfter, formatDate, formatMoment } from '../lib/time';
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
    // On the day itself, it depends on the hour whether the meeting is over by then.
    const before = endsAfter(addDays(travelDate, -1), expiresAt);
    return (
      <Notice kind="warning" title={before ? 'This plan is deleted before the meeting' : 'This plan is deleted on the day of the meeting'}>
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
