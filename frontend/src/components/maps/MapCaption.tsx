import React, { useContext } from 'react';
import { LATEST_STORMS } from '../../services/cycloneService';
import { StormListContext } from '../ui/StormPicker';

/** Says which storms have a marker on the map. */
export const MapCaption: React.FC = () => {
  const total = useContext(StormListContext).length;
  if (total <= LATEST_STORMS) return null;
  return (
    <p className="px-1 text-[11px] text-slate-400">
      Showing the {LATEST_STORMS} latest of {total} storms, plus the demo storm and any storm you open. Find the others
      with the search box at the top.
    </p>
  );
};
