import { describe, expect, it } from 'vitest';
import { itinerary, journey } from '../test-data';
import { layOut, type Schematic } from './schematic';

const meeting = { id: 'M', name: 'Station M' };
const find = (map: Schematic, id: string) => map.nodes.filter((node) => node.station.id === id);

describe('the schematic', () => {
  it('draws journeys that share their last trains as branches of one line', () => {
    const map = layOut([itinerary('Asha', journey('red:ABM')), itinerary('Bilal', journey('blue:CB', 'red:BM'))], 'outbound', meeting, { rowGap: 80 });

    expect(find(map, 'M')).toMatchObject([{ kind: 'meeting', memberIds: ['Asha', 'Bilal'] }]);
    const [join, ...more] = find(map, 'B');
    expect(more).toEqual([]);
    expect(join?.kind).toBe('interchange');
    expect((join?.bottom ?? 0) - (join?.top ?? 0)).toBe(80);
    expect(map.edges.filter((edge) => edge.memberIds.length === 2)).toHaveLength(1);
    expect(map.lines.map((line) => line.id).sort()).toEqual(['blue', 'red']);
  });

  it('runs towards the meeting on the way there and away from it on the way home', () => {
    const group = [itinerary('Asha', journey('red:AM'), journey('red:MA'))];
    const there = layOut(group, 'outbound', meeting, { rowGap: 80 });
    const home = layOut(group, 'homeward', meeting, { rowGap: 80 });
    expect(find(there, 'A')[0]?.x).toBeLessThan(find(there, 'M')[0]?.x ?? 0);
    expect(find(home, 'M')[0]?.x).toBeLessThan(find(home, 'A')[0]?.x ?? 0);
  });

  it('shows someone who is already at the meeting', () => {
    const stays = { ...journey('red:AM'), rides: [], from: meeting, to: meeting };
    const map = layOut([itinerary('Asha', stays), itinerary('Bilal', stays)], 'outbound', meeting, { rowGap: 80 });
    expect(map.nodes).toMatchObject([{ kind: 'meeting', people: ['Asha', 'Bilal'] }]);
    expect(map.edges).toEqual([]);
  });

  it('marks the meeting on the row of the chosen person, and where the name has room on a phone', () => {
    const group = [itinerary('Asha', journey('red:AM')), itinerary('Bilal', journey('blue:BM')), itinerary('Chitra', journey('teal:CM'))];
    const rowOf = (map: Schematic, id: string) => find(map, id)[0]?.top;

    const wide = layOut(group, 'outbound', meeting, { rowGap: 80, highlight: 'Chitra' });
    expect(find(wide, 'M')[0]?.rows).toHaveLength(3);
    expect(wide.meetingY).toBe(rowOf(wide, 'C'));
    expect(layOut(group, 'outbound', meeting, { rowGap: 80 }).meetingY).toBe(rowOf(wide, 'B'));

    const narrow = layOut(group, 'outbound', meeting, { rowGap: 80, compact: true, highlight: 'Asha' });
    expect(narrow.meetingY).toBe(rowOf(narrow, 'A'));
    expect(rowOf(narrow, 'A')).toBe(Math.max(...narrow.nodes.map((node) => node.bottom)));
    expect(narrow.width).toBeLessThan(wide.width);
  });

  it('writes the name of a line once where it runs on through a station', () => {
    const map = layOut([itinerary('Asha', journey('red:ABM')), itinerary('Bilal', journey('red:BM'))], 'outbound', meeting, { rowGap: 80 });
    expect(find(map, 'B')[0]).toMatchObject({ kind: 'end', people: ['Bilal'] });
    expect(map.runs).toHaveLength(1);
  });

  it('keeps different places apart and inside the picture for eight people on many lines', () => {
    const group = [
      ['red:ABCM'],
      ['red:DBCM'],
      ['blue:EFC', 'red:CM'],
      ['green:GHIJKM'],
      ['blue:LFC', 'red:CM'],
      ['green:NK', 'red:KM'],
      ['teal:OPQRSTUVWM'],
      ['red:BCM'],
    ].map((parts, index) => itinerary(`Person ${index}`, journey(...parts)));
    const map = layOut(group, 'outbound', meeting, { rowGap: 80 });

    map.nodes.forEach((node, index) => {
      expect(node.x).toBeGreaterThanOrEqual(0);
      expect(node.x).toBeLessThanOrEqual(map.width);
      expect(node.bottom).toBeLessThan(map.height);
      for (const other of map.nodes.slice(index + 1)) {
        const named = node.kind !== 'stop' && other.kind !== 'stop';
        const sameRow = node.top <= other.bottom && other.top <= node.bottom;
        if (sameRow) expect(Math.abs(node.x - other.x)).toBeGreaterThanOrEqual(named ? 100 : 14);
      }
    });
    // No line runs underneath a station that it does not serve.
    for (const edge of map.edges) {
      expect(map.nodes.some((node) => node.x > edge.from && node.x < edge.to && node.top <= edge.y && edge.y <= node.bottom)).toBe(false);
    }
  });
});
