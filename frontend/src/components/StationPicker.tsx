import { Check, ChevronDown, TrainFront } from 'lucide-react';
import { type KeyboardEvent, useMemo, useRef, useState } from 'react';
import type { StationRef } from '../api/types';
import { Field } from './Field';

interface Props {
  label: string;
  stations: StationRef[];
  value: string;
  onChange: (id: string) => void;
  error?: string | undefined;
  hint?: string;
}

/** Finds a station by typing part of its name. Follows the ARIA pattern for a combobox with a list. */
export function StationPicker({ label, stations, value, onChange, error, hint }: Props) {
  const [query, setQuery] = useState<string | null>(null);
  const [active, setActive] = useState(0);
  const list = useRef<HTMLUListElement>(null);
  const chosen = stations.find((station) => station.id === value);
  const open = query !== null;

  const matches = useMemo(() => {
    const wanted = (query ?? '').trim().toLowerCase();
    // Names that begin with the text are most likely what the person means.
    const starts = (station: StationRef) => (station.name.toLowerCase().startsWith(wanted) ? 0 : 1);
    return stations.filter((station) => station.name.toLowerCase().includes(wanted)).sort((a, b) => starts(a) - starts(b));
  }, [stations, query]);

  function choose(station: StationRef) {
    onChange(station.id);
    setQuery(null);
  }

  function move(to: number) {
    setActive(to);
    list.current?.children[to]?.scrollIntoView({ block: 'nearest' });
  }

  function onKeyDown(event: KeyboardEvent) {
    if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
      event.preventDefault();
      if (!open) {
        setQuery('');
        setActive(0);
      } else if (matches.length > 0) {
        move((active + (event.key === 'ArrowDown' ? 1 : matches.length - 1)) % matches.length);
      }
    } else if (event.key === 'Enter' && open) {
      event.preventDefault();
      const station = matches[active];
      if (station) choose(station);
    } else if (event.key === 'Escape' && open) {
      event.preventDefault();
      event.stopPropagation();
      setQuery(null);
    }
  }

  return (
    <Field label={label} error={error} hint={hint}>
      {(ids) => (
        <div className="station-picker">
          <TrainFront aria-hidden className="leading" />
          <input
            {...ids}
            type="text"
            role="combobox"
            autoComplete="off"
            placeholder="Type a station name"
            aria-expanded={open}
            aria-controls={`${ids.id}-list`}
            aria-autocomplete="list"
            aria-activedescendant={open && matches[active] ? `${ids.id}-${active}` : undefined}
            value={query ?? chosen?.name ?? ''}
            onChange={(event) => {
              setQuery(event.target.value);
              setActive(0);
            }}
            onClick={() => {
              if (!open) {
                setQuery('');
                setActive(0);
              }
            }}
            onBlur={() => {
              // A name typed in full counts as a choice, even without pressing Enter.
              const exact = matches.find((station) => station.name.toLowerCase() === query?.trim().toLowerCase());
              if (exact) onChange(exact.id);
              setQuery(null);
            }}
            onKeyDown={onKeyDown}
          />
          <ChevronDown aria-hidden className="trailing" />
          <ul id={`${ids.id}-list`} ref={list} role="listbox" aria-label={label} hidden={!open || matches.length === 0}>
            {open &&
              matches.map((station, index) => (
                // The input keeps the focus and handles the keys, as the pattern requires.
                // eslint-disable-next-line jsx-a11y/click-events-have-key-events
                <li
                  key={station.id}
                  id={`${ids.id}-${index}`}
                  role="option"
                  aria-selected={station.id === value}
                  className={index === active ? 'active' : undefined}
                  onMouseDown={(event) => event.preventDefault()}
                  onClick={() => choose(station)}
                >
                  {station.name}
                  {station.id === value && <Check aria-hidden />}
                </li>
              ))}
          </ul>
          {open && matches.length === 0 && (
            <p className="no-matches" role="status">
              {stations.length === 0 ? 'The stations are not loaded yet.' : `No station matches “${query}”. Check the spelling or try fewer letters.`}
            </p>
          )}
        </div>
      )}
    </Field>
  );
}
