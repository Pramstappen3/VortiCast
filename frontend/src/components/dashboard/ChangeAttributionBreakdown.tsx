import React from 'react';
import { ChangeAttribution } from '../../types/prediction';
import { windLabel, windValue } from '../../utils/units';
import { theme } from '../../config/theme';

interface ChangeAttributionBreakdownProps {
  attribution: ChangeAttribution;
  totalWindChangeKts: number;
}

const INCREASE = theme.increase;
const DECREASE = theme.decrease;

const signed = (value: number, digits = 1): string => {
  const text = Math.abs(value).toFixed(digits);
  if (Number(text) === 0) return text;
  return `${value > 0 ? '+' : '\u2212'}${text}`;
};

const trackShift = (northKm: number, eastKm: number): string => {
  const parts = [
    Math.abs(northKm) >= 0.5 ? `${Math.abs(northKm).toFixed(0)} km ${northKm > 0 ? 'N' : 'S'}` : '',
    Math.abs(eastKm) >= 0.5 ? `${Math.abs(eastKm).toFixed(0)} km ${eastKm > 0 ? 'E' : 'W'}` : '',
  ].filter(Boolean);
  return parts.length > 0 ? parts.join(', ') : '\u2013';
};

/** Shows how much each model factor moved the wind and track forecast between two runs. */
export const ChangeAttributionBreakdown: React.FC<ChangeAttributionBreakdownProps> = ({
  attribution,
  totalWindChangeKts,
}) => {
  const maxChange = Math.max(...attribution.factors.map((f) => Math.abs(f.windChangeKts)), 0.1);

  return (
    <div className="mt-3 text-xs">
      <div className="mb-1.5 flex flex-wrap items-center justify-between gap-2">
        <span className="font-medium text-slate-300">What moved the forecast</span>
        <div className="flex items-center gap-3 text-[11px] text-slate-400" aria-hidden="true">
          <span className="flex items-center gap-1.5">
            <span className="h-2 w-2 rounded-sm" style={{ backgroundColor: DECREASE }} />
            Lowers wind
          </span>
          <span className="flex items-center gap-1.5">
            <span className="h-2 w-2 rounded-sm" style={{ backgroundColor: INCREASE }} />
            Raises wind
          </span>
        </div>
      </div>

      <div className="overflow-x-auto">
        <table className="w-full text-left">
          <thead className="text-[11px] text-slate-400">
            <tr>
              <th scope="col" className="py-1 pr-3 font-medium">Factor</th>
              <th scope="col" className="py-1 font-medium" colSpan={2}>Wind change ({windLabel()})</th>
              <th scope="col" className="py-1 pl-4 font-medium">Track shift</th>
            </tr>
          </thead>
          <tbody className="text-slate-200">
            {attribution.factors.map((f) => {
              const width = (Math.abs(f.windChangeKts) / maxChange) * 50;
              const raises = f.windChangeKts > 0;
              const imputed = attribution.imputedFactors.includes(f.factor);
              return (
                <tr
                  key={f.factor}
                  className="hover:bg-navy-900/60"
                  title={`${f.label}: ${signed(windValue(f.windChangeKts, 2), 2)} ${windLabel()}, track ${trackShift(f.trackNorthKm, f.trackEastKm)}`}
                >
                  <th scope="row" className="py-1 pr-3 font-normal">
                    {f.label}
                    {imputed && <span className="block text-[11px] text-slate-400">Estimated input</span>}
                  </th>
                  <td className="w-2/5 min-w-[80px] py-1">
                    <div className="relative h-3 min-w-[80px]" aria-hidden="true">
                      <div className="absolute inset-y-[-4px] left-1/2 w-px bg-slate-600" />
                      <div
                        className={`absolute inset-y-0 ${raises ? 'left-1/2 rounded-r' : 'right-1/2 rounded-l'}`}
                        style={{ width: `${width}%`, backgroundColor: raises ? INCREASE : DECREASE }}
                      />
                    </div>
                  </td>
                  <td className="py-1 pl-2 text-right font-mono tabular-nums">{signed(windValue(f.windChangeKts, 2))}</td>
                  <td className="py-1 pl-4 text-slate-300">
                    {trackShift(f.trackNorthKm, f.trackEastKm)}
                  </td>
                </tr>
              );
            })}
          </tbody>
          <tfoot className="border-t border-slate-700 text-slate-200">
            {Math.abs(attribution.unattributedWindKts) >= 0.1 && (
              <tr>
                <th scope="row" className="py-1 pr-3 font-normal text-slate-400">Rounding and limits</th>
                <td />
                <td className="py-1 pl-2 text-right font-mono tabular-nums">{signed(windValue(attribution.unattributedWindKts, 2))}</td>
                <td />
              </tr>
            )}
            <tr>
              <th scope="row" className="py-1 pr-3 font-semibold">Total change</th>
              <td />
              <td className="py-1 pl-2 text-right font-mono font-semibold tabular-nums">{signed(windValue(totalWindChangeKts, 2))}</td>
              <td />
            </tr>
          </tfoot>
        </table>
      </div>
    </div>
  );
};
