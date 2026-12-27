import { createContext, useCallback, useContext, useEffect, useRef, useState } from 'react';
import { Outlet, useParams } from 'react-router';
import { api, ApiError } from '../api/client';
import type { Group, Plan } from '../api/types';
import { forgetPlan, rememberPlan } from '../lib/recentPlans';
import { PlanProblem } from './MessagePages';

/** A calculated plan, with the group exactly as it was when the calculation started. */
export interface Calculated {
  plan: Plan;
  group: Group;
}

interface PlanContext {
  group: Group;
  calculated: Calculated | null;
  /** Whether the group has changed since the plan was calculated. */
  outdated: boolean;
  calculating: boolean;
  calculationError: unknown;
  calculate: () => void;
  refresh: () => Promise<void>;
  change: (action: (group: Group) => Promise<Group | undefined>, options?: ChangeOptions) => Promise<void>;
}

/**
 * How to change a group that others can change too. The backend refuses a change that is not based on
 * the latest revision, so an old basis can never overwrite anything unnoticed.
 */
interface ChangeOptions {
  /** The group that the person was looking at when they began. Without it, the one that is shown now. */
  basis?: Group;
  /**
   * What the change depends on. If that is still the same in the latest group, the change is repeated
   * with it. Otherwise, or without this, the person has to look at it again.
   */
  about?: (group: Group) => unknown;
}

export const same = (one: unknown, other: unknown) => JSON.stringify(one) === JSON.stringify(other);

const Context = createContext<PlanContext | null>(null);

export function usePlan(): PlanContext {
  const context = useContext(Context);
  if (!context) throw new Error('usePlan needs a PlanLayout');
  return context;
}

/** These mean that the group is out of reach, whatever the person was doing. */
const ENDINGS = ['NO_ACCESS', 'GROUP_EXPIRED'];
const isEnding = (error: unknown) => error instanceof ApiError && ENDINGS.includes(error.code);

export function PlanLayout() {
  const { groupId = '' } = useParams();
  return <LoadedPlan key={groupId} groupId={groupId} />;
}

function LoadedPlan({ groupId }: { groupId: string }) {
  const [group, setGroup] = useState<Group | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [calculated, setCalculated] = useState<Calculated | null>(null);
  const [calculation, setCalculation] = useState<{ busy: boolean; error: unknown }>({ busy: false, error: null });
  /** The calculation whose answer is wanted. Answers to earlier ones are ignored. */
  const running = useRef<AbortController | null>(null);

  /** Answers can arrive in another order than their requests, so an older revision never replaces a newer one. */
  const accept = useCallback((next: Group) => {
    setGroup((current) => (current && current.revision > next.revision ? current : next));
    setError(null);
    rememberPlan(next);
  }, []);

  const fail = useCallback(
    (problem: unknown) => {
      if (isEnding(problem)) forgetPlan(groupId);
      setError(problem);
    },
    [groupId],
  );

  const load = useCallback(
    (signal?: AbortSignal) =>
      api.readGroup(groupId, signal).then((loaded) => {
        accept(loaded);
        return loaded;
      }),
    [groupId, accept],
  );

  useEffect(() => {
    const abort = new AbortController();
    load(abort.signal).catch((problem: unknown) => {
      if (!abort.signal.aborted) fail(problem);
    });
    // People often switch to a chat and back, so this is the moment when others' changes are of interest.
    const onVisible = () => {
      if (document.visibilityState === 'visible') {
        load(abort.signal).catch((problem: unknown) => {
          if (isEnding(problem)) fail(problem);
        });
      }
    };
    document.addEventListener('visibilitychange', onVisible);
    return () => {
      abort.abort();
      running.current?.abort();
      document.removeEventListener('visibilitychange', onVisible);
    };
  }, [load, fail]);

  const refresh = useCallback(async () => {
    try {
      await load();
    } catch (problem) {
      if (isEnding(problem)) fail(problem);
      throw problem;
    }
  }, [load, fail]);

  const change = useCallback(
    async (action: (group: Group) => Promise<Group | undefined>, { basis = group ?? undefined, about }: ChangeOptions = {}) => {
      if (!basis) return;
      const attempt = async (current: Group) => {
        const changed = await action(current);
        if (changed) accept(changed);
        else await load();
      };
      try {
        try {
          await attempt(basis);
        } catch (problem) {
          if (!about || !(problem instanceof ApiError && problem.code === 'STALE_REVISION')) throw problem;
          const latest = await load();
          if (!same(about(latest), about(basis))) throw problem;
          await attempt(latest);
        }
      } catch (problem) {
        if (isEnding(problem)) fail(problem);
        else if (problem instanceof ApiError && ['STALE_REVISION', 'GROUP_CLOSED', 'MEMBER_NOT_FOUND', 'ALREADY_JOINED'].includes(problem.code)) {
          await load().catch(() => undefined);
        }
        throw problem;
      }
    },
    [group, accept, load, fail],
  );

  const calculate = useCallback(() => {
    running.current?.abort();
    const abort = new AbortController();
    running.current = abort;
    setCalculation({ busy: true, error: null });

    async function run() {
      for (let attempt = 1; ; attempt++) {
        try {
          const plan = await api.plan(groupId, abort.signal);
          if (group?.revision === plan.revision) return { plan, group };
          // The group shown here is not the one that was planned, so the matching one is needed.
          const current = await api.readGroup(groupId, abort.signal);
          accept(current);
          if (current.revision === plan.revision) return { plan, group: current };
        } catch (problem) {
          if (!(problem instanceof ApiError && problem.code === 'STALE_REVISION')) throw problem;
        }
        // Someone changed the group meanwhile. A few new attempts are normal, but not an endless number.
        if (attempt === 3) throw new ApiError(409, 'BUSY_GROUP', 'People are changing this plan at the moment. Try again when they have finished.');
      }
    }
    run()
      .then((result) => {
        if (abort.signal.aborted) return;
        setCalculated(result);
        setCalculation({ busy: false, error: null });
      })
      .catch((problem: unknown) => {
        if (abort.signal.aborted) return;
        if (isEnding(problem)) fail(problem);
        setCalculation({ busy: false, error: problem });
      });
  }, [group, groupId, accept, fail]);

  if (error !== null) {
    return (
      <PlanProblem
        error={error}
        onRetry={() => {
          setError(null);
          load().catch(fail);
        }}
      />
    );
  }
  if (!group) return <p className="loading" role="status">Loading the plan…</p>;
  return (
    <Context
      value={{
        group,
        calculated,
        outdated: calculated !== null && calculated.plan.revision !== group.revision,
        calculating: calculation.busy,
        calculationError: calculation.error,
        calculate,
        refresh,
        change,
      }}
    >
      <Outlet />
    </Context>
  );
}
