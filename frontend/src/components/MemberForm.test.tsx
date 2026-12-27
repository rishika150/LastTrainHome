import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { expect, it, vi } from 'vitest';
import { ApiError } from '../api/client';
import type { MemberDetails } from '../api/types';
import { MemberForm, memberErrors, NEW_MEMBER } from './MemberForm';

vi.mock('./Timetable', () => ({ useTimetable: () => ({ stations: [{ id: 'PARK', name: 'Park' }] }) }));

const ASHA: MemberDetails = { ...NEW_MEMBER, name: 'Asha', originStationId: 'PARK', homeStationId: 'PARK' };

function show(initial: MemberDetails, onSubmit: (member: MemberDetails) => Promise<void>) {
  render(<MemberForm initial={initial} travelDate="2027-01-15" submitLabel="Save" onSubmit={onSubmit} />);
}

it('explains what is missing and goes to the first problem', async () => {
  const onSubmit = vi.fn();
  show(NEW_MEMBER, onSubmit);
  await userEvent.click(screen.getByRole('button', { name: 'Save' }));
  expect(onSubmit).not.toHaveBeenCalled();
  const name = screen.getByLabelText('Your name');
  expect(name).toHaveAccessibleDescription(/Enter a name/);
  await waitFor(() => expect(name).toHaveFocus());
});

it('understands that a time after midnight is on the next day', () => {
  show(ASHA, vi.fn());
  fireEvent.change(screen.getByLabelText('Must be home by'), { target: { value: '00:30' } });
  expect(screen.getByLabelText(/The next day, Sat 16 Jan/)).toBeChecked();
  expect(screen.getByText(/until 00:30 \(Sat 16 Jan\): 6 h 30 min/)).toBeVisible();
});

it('allows a deadline up to exactly 24 hours later', () => {
  const nextDay = { ...ASHA, homeByNextDay: true };
  expect(memberErrors({ ...nextDay, homeBy: '18:00' })).toEqual({});
  expect(memberErrors({ ...nextDay, homeBy: '18:01' }).homeBy).toMatch(/24 hours/);
  expect(memberErrors({ ...ASHA, homeBy: '18:00' }).homeBy).toMatch(/before you set off/);
});

it('sends once however often the button is pressed, and keeps the entries when that fails', async () => {
  let refuse: (error: Error) => void = () => undefined;
  const onSubmit = vi.fn(() => new Promise<void>((_, reject) => (refuse = reject)));
  show(ASHA, onSubmit);
  const button = screen.getByRole('button', { name: 'Save' });
  fireEvent.click(button);
  fireEvent.click(button);
  expect(onSubmit).toHaveBeenCalledTimes(1);

  refuse(new ApiError(409, 'NAME_TAKEN', ''));
  expect(await screen.findByRole('alert')).toHaveTextContent('already uses that name');
  expect(screen.getByLabelText('Your name')).toHaveValue('Asha');
  expect(screen.getByRole('button', { name: 'Save' })).toBeEnabled();
});
