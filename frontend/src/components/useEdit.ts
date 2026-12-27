import { useState } from 'react';
import type { Group } from '../api/types';
import { same, usePlan } from '../pages/PlanLayout';

/**
 * Ties an edit to the group as it was when the edit began. The group on the screen moves on while a
 * dialog is open, for example when someone returns to the tab. Saving old entries on top of that newer
 * revision would undo a change that nobody has seen, so it stays tied to the old one until the person
 * has decided what to do.
 *
 * @param about what the edit replaces or depends on. Other changes to the group do not disturb it.
 * @param from the group that proposed values were calculated for, if that is not the current one
 */
export function useEdit(about: (group: Group) => unknown, from?: Group) {
  const { group, change } = usePlan();
  const [basis, setBasis] = useState(from ?? group);
  return {
    basis,
    /** Whether something that matters to this edit has changed since it began. */
    conflict: !same(about(basis), about(group)),
    save: (action: (group: Group) => Promise<Group | undefined>) => change(action, { basis, about }),
    /** Continues from the latest group, once the person knows what is different. */
    acceptLatest: () => setBasis(group),
  };
}
