import { render, screen } from '@testing-library/react';
import { expect, it } from 'vitest';
import { PlanLifetime } from './PlanLifetime';

const DELETED = '2026-12-29T17:46:05Z';

it('says when a plan is deleted, and does not worry anyone who meets before that', () => {
  render(<PlanLifetime travelDate="2026-12-29" expiresAt="2026-12-30T17:46:05Z" />);
  expect(screen.getByText('Plans are deleted after 48 hours: this one on Wed 30 Dec at 23:16.')).toBeVisible();
  expect(screen.queryByRole('status')).toBeNull();
});

it('warns before a plan is made that it will not last until a later meeting', () => {
  render(<PlanLifetime travelDate="2027-03-19" expiresAt={DELETED} />);
  expect(screen.getByRole('status')).toHaveTextContent('This plan is deleted before the meeting');
  expect(screen.getByRole('status')).toHaveTextContent('48 hours after you create them. This one is deleted on Tue 29 Dec at 23:16, and you meet on Friday, 19 March 2027.');
});

it('does not say "before the meeting" when it only ends on the same day', () => {
  render(<PlanLifetime travelDate="2026-12-29" expiresAt={DELETED} made />);
  expect(screen.getByRole('status')).toHaveTextContent('This plan is deleted on the day of the meeting');
  expect(screen.getByRole('status')).toHaveTextContent('Tue 29 Dec at 23:16');
});
