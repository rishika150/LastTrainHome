import { expect, it } from 'vitest';
import { lineColor, textOn } from './lines';

it('uses the color from the timetable, and otherwise always the same one for a line', () => {
  expect(lineColor({ id: 'red', name: 'Red', color: 'C2413B' })).toBe('#C2413B');
  const plain = { id: 'plain', name: 'Plain', color: null };
  expect(lineColor(plain)).toMatch(/^#[0-9a-f]{6}$/);
  expect(lineColor(plain)).toBe(lineColor({ ...plain }));
});

it('puts readable text on light and dark colors', () => {
  expect(textOn('#FFD500')).toBe('#000000');
  expect(textOn('#14213D')).toBe('#ffffff');
});
