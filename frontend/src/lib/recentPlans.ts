import type { Group } from '../api/types';

export interface RecentPlan {
  id: string;
  travelDate: string;
  expiresAt: string;
}

const KEY = 'recent-plans';

/** Plans opened in this browser, so people can find them again. An ID alone gives no access. */
export function recentPlans(now = Date.now()): RecentPlan[] {
  try {
    const plans = JSON.parse(localStorage.getItem(KEY) ?? '[]') as RecentPlan[];
    return plans.filter((plan) => Date.parse(plan.expiresAt) > now);
  } catch {
    return [];
  }
}

export function rememberPlan({ id, travelDate, expiresAt }: Group): void {
  save([{ id, travelDate, expiresAt }, ...recentPlans().filter((plan) => plan.id !== id)].slice(0, 5));
}

export function forgetPlan(id: string): void {
  save(recentPlans().filter((plan) => plan.id !== id));
}

function save(plans: RecentPlan[]) {
  try {
    localStorage.setItem(KEY, JSON.stringify(plans));
  } catch {
    // Storage can be full or switched off. The list is only a convenience.
  }
}
