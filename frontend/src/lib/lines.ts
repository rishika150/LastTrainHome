import type { Line } from '../api/types';

/** Used for lines whose timetable gives no color. Each has enough contrast with the page. */
const FALLBACK = ['#c2413b', '#2f7d4f', '#b8690b', '#2c5f9e', '#7d4a86', '#8a5a2b', '#4b6b1f', '#a13d6b'];

export function lineColor(line: Line): string {
  if (line.color) return `#${line.color}`;
  let sum = 0;
  for (const character of line.id) sum = (sum * 31 + character.charCodeAt(0)) >>> 0;
  return FALLBACK[sum % FALLBACK.length] ?? '#2c5f9e';
}

/** Black or white text, whichever is easier to read on a line's color. Timetables can choose any color. */
export function textOn(color: string): string {
  const [red, green, blue] = [1, 3, 5].map((start) => {
    const value = parseInt(color.slice(start, start + 2), 16) / 255;
    return value <= 0.04045 ? value / 12.92 : ((value + 0.055) / 1.055) ** 2.4;
  }) as [number, number, number];
  const luminance = 0.2126 * red + 0.7152 * green + 0.0722 * blue;
  // Contrast as defined by WCAG: (lighter + 0.05) / (darker + 0.05).
  return 1.05 / (luminance + 0.05) >= (luminance + 0.05) / 0.05 ? '#ffffff' : '#000000';
}
