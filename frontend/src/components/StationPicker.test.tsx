import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { useState } from 'react';
import { expect, it } from 'vitest';
import { StationPicker } from './StationPicker';

const stations = ['Airport', 'Canal Road', 'Cargo Road', 'Old Pier', 'Rose Street'].map((name) => ({ id: name.toUpperCase(), name }));

function Example() {
  const [value, setValue] = useState('');
  return (
    <>
      <StationPicker label="From" stations={stations} value={value} onChange={setValue} />
      <output>{value}</output>
      <button type="button">Next</button>
    </>
  );
}

const options = () => screen.queryAllByRole('option').map((option) => option.textContent);

it('finds and chooses a station with the keyboard alone', async () => {
  const user = userEvent.setup();
  render(<Example />);
  await user.tab();
  await user.keyboard('road');
  expect(options()).toEqual(['Canal Road', 'Cargo Road']);
  await user.keyboard('{ArrowDown}');
  const active = screen.getByRole('combobox').getAttribute('aria-activedescendant');
  expect(document.getElementById(active ?? '')).toHaveTextContent('Cargo Road');
  await user.keyboard('{Enter}');
  expect(screen.getByRole('status')).toHaveTextContent('CARGO ROAD');
  expect(screen.getByRole('combobox')).toHaveValue('Cargo Road');
  expect(options()).toEqual([]);
});

it('lists names that begin with the text first', async () => {
  const user = userEvent.setup();
  render(<Example />);
  await user.type(screen.getByRole('combobox'), 'r');
  expect(options()[0]).toBe('Rose Street');
});

it('keeps the earlier choice when the search is given up', async () => {
  const user = userEvent.setup();
  render(<Example />);
  await user.type(screen.getByRole('combobox'), 'air{Enter}');
  await user.clear(screen.getByRole('combobox'));
  await user.type(screen.getByRole('combobox'), 'xyz');
  expect(screen.getByText(/No station matches/)).toBeVisible();
  await user.keyboard('{Escape}');
  expect(screen.getByRole('combobox')).toHaveValue('Airport');
});

it('accepts a name typed in full without pressing Enter', async () => {
  const user = userEvent.setup();
  render(<Example />);
  await user.type(screen.getByRole('combobox'), 'old pier');
  await user.click(screen.getByRole('button', { name: 'Next' }));
  expect(screen.getByRole('combobox')).toHaveValue('Old Pier');
});
