import { createContext, type ReactNode, useContext, useEffect, useMemo, useState } from 'react';
import { api } from '../api/client';
import type { Dataset, StationRef } from '../api/types';

interface Timetable {
  dataset: Dataset | null;
  stations: StationRef[];
  error: unknown;
  stationName: (id: string) => string;
  retry: () => void;
}

const TimetableContext = createContext<Timetable | null>(null);

/** Loads the timetable's description and stations once for all pages. */
export function TimetableProvider({ children }: { children: ReactNode }) {
  const [state, setState] = useState<Pick<Timetable, 'dataset' | 'stations' | 'error'>>({ dataset: null, stations: [], error: null });
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    const abort = new AbortController();
    Promise.all([api.dataset(abort.signal), api.stations(abort.signal)])
      .then(([dataset, { stations }]) => setState({ dataset, stations, error: null }))
      .catch((error: unknown) => {
        if (!abort.signal.aborted) setState({ dataset: null, stations: [], error });
      });
    return () => abort.abort();
  }, [attempt]);

  const value = useMemo(() => {
    const names = new Map(state.stations.map((station) => [station.id, station.name]));
    return { ...state, stationName: (id: string) => names.get(id) ?? id, retry: () => setAttempt((count) => count + 1) };
  }, [state]);
  return <TimetableContext value={value}>{children}</TimetableContext>;
}

export function useTimetable(): Timetable {
  const timetable = useContext(TimetableContext);
  if (!timetable) throw new Error('useTimetable needs a TimetableProvider');
  return timetable;
}
