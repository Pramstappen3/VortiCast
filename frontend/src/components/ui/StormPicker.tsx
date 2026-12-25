import React, { createContext, useContext, useEffect, useId, useMemo, useRef, useState } from 'react';
import { ChevronDown, Search } from 'lucide-react';
import { HistoricalCycloneArchiveRecord } from '../../mocks/mockData';
import { BASINS } from '../../utils/basins';

/** Every stored storm, newest first. App loads it once for all pickers. */
export const StormListContext = createContext<HistoricalCycloneArchiveRecord[]>([]);

export const lastDay = (iso?: string | null) =>
  iso
    ? new Date(iso).toLocaleDateString('en-GB', { day: 'numeric', month: 'short', year: 'numeric', timeZone: 'UTC' })
    : 'no track';

/** Storms that contain every typed word. Names that start with the text come first. */
export function searchStorms(storms: HistoricalCycloneArchiveRecord[], text: string) {
  const query = text.trim().toLowerCase();
  const words = query.split(/\s+/);
  const found = storms.filter((s) => {
    const about = [s.name, s.code, s.basin, BASINS[s.basin], s.year, lastDay(s.lastSeen)].join(' ').toLowerCase();
    return words.every((word) => about.includes(word));
  });
  const starts = (s: HistoricalCycloneArchiveRecord) => Number(s.name.toLowerCase().startsWith(query));
  return found.sort((a, b) => starts(b) - starts(a));
}

interface StormPickerProps {
  value: string;
  /** Shown while the list is still loading */
  name?: string;
  onPick: (id: string) => Promise<void> | void;
  label: string;
  className?: string;
}

/** A search box that opens the list of all stored storms. */
export const StormPicker: React.FC<StormPickerProps> = ({ value, name, onPick, label, className = '' }) => {
  const storms = useContext(StormListContext);
  const listId = useId();
  const input = useRef<HTMLInputElement>(null);
  const list = useRef<HTMLUListElement>(null);
  const [open, setOpen] = useState(false);
  const [text, setText] = useState('');
  const [active, setActive] = useState(0);
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false);

  const selected = storms.find((s) => s.id === value);
  const shown = selected ? `${selected.name} (${selected.basin}), ${lastDay(selected.lastSeen)}` : name ?? '';
  const found = useMemo(() => (open ? searchStorms(storms, text) : []), [open, storms, text]);

  useEffect(() => {
    list.current?.children[active]?.scrollIntoView({ block: 'nearest' });
  }, [active, open]);

  const show = () => {
    if (open) return;
    setText('');
    setActive(Math.max(0, storms.findIndex((s) => s.id === value)));
    setOpen(true);
  };

  const pick = async (id: string) => {
    setOpen(false);
    input.current?.blur();
    if (id === value) return;
    setBusy(true);
    setFailed(false);
    try {
      await onPick(id);
    } catch {
      setFailed(true);
    } finally {
      setBusy(false);
    }
  };

  const onKeyDown = (e: React.KeyboardEvent) => {
    if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
      e.preventDefault();
      if (!open) show();
      else setActive((i) => Math.max(0, Math.min(found.length - 1, i + (e.key === 'ArrowDown' ? 1 : -1))));
    } else if (e.key === 'Enter' && open) {
      e.preventDefault();
      if (found[active]) void pick(found[active].id);
    } else if (e.key === 'Escape') {
      setOpen(false);
      input.current?.blur();
    }
  };

  return (
    <div className={`relative ${className}`}>
      <Search className="h-3.5 w-3.5 absolute left-2.5 top-1/2 -translate-y-1/2 text-slate-400 pointer-events-none" />
      <input
        ref={input}
        type="text"
        role="combobox"
        aria-label={label}
        aria-expanded={open}
        aria-controls={listId}
        aria-autocomplete="list"
        aria-activedescendant={open && found[active] ? `${listId}-${found[active].id}` : undefined}
        autoComplete="off"
        spellCheck={false}
        disabled={busy}
        value={open ? text : busy ? 'Opening…' : failed ? 'Could not open that storm. Try again.' : shown}
        placeholder={open ? 'Name, year or ocean…' : 'Choose a storm'}
        onFocus={show}
        onClick={show}
        onBlur={() => setOpen(false)}
        onChange={(e) => {
          setText(e.target.value);
          setActive(0);
          setOpen(true);
        }}
        onKeyDown={onKeyDown}
        className="w-full bg-navy-950 border border-slate-700 rounded-lg pl-8 pr-7 py-1.5 text-xs font-semibold text-cyan-300 placeholder-slate-500 text-ellipsis focus:outline-none focus:border-cyan-400"
      />
      <ChevronDown className="h-3.5 w-3.5 absolute right-2.5 top-1/2 -translate-y-1/2 text-slate-400 pointer-events-none" />

      {open && (
        <div
          // Keeps the focus in the box, so that a click or a drag of the scrollbar does not close the list first
          onMouseDown={(e) => e.preventDefault()}
          className="absolute left-0 z-[1100] mt-1 w-full min-w-[17rem] rounded-lg border border-slate-700 bg-navy-900 shadow-panel"
        >
          <div className="px-3 py-1.5 text-[11px] text-slate-400 border-b border-slate-800" role="status">
            {storms.length === 0
              ? 'The storms are not loaded yet.'
              : found.length === 0
              ? 'No storm matches. Try fewer letters.'
              : `${found.length} storm${found.length === 1 ? '' : 's'}`}
          </div>
          <ul ref={list} id={listId} role="listbox" aria-label={label} className="max-h-72 overflow-y-auto py-1">
            {found.map((s, i) => (
              <li
                key={s.id}
                id={`${listId}-${s.id}`}
                role="option"
                aria-selected={s.id === value}
                onClick={() => void pick(s.id)}
                onMouseMove={() => setActive(i)}
                className={`flex items-baseline justify-between gap-3 px-3 py-1.5 text-xs cursor-pointer ${
                  i === active ? 'bg-slate-800 text-cyan-300' : 'text-slate-200'
                }`}
              >
                <span className="font-semibold truncate">{s.name}</span>
                <span className="text-slate-400 whitespace-nowrap">
                  {s.basin} · {lastDay(s.lastSeen)}
                </span>
              </li>
            ))}
          </ul>
        </div>
      )}
    </div>
  );
};
