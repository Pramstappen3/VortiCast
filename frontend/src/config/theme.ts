/**
 * Colours for charts and the map, which take values and not CSS classes.
 * They match the shades with the same names in tailwind.config.js, so change both together.
 */
export const theme = {
  ink: '#A3AFAD', // axes and labels
  grid: '#2B3334',
  sheet: '#15191A',
  sheetBorder: '#404B4B',
  text: '#F0F4F2',
  observed: '#FBBF24', // amber-400
  forecast: '#4BE383', // cyan-400
  secondBar: '#FB923C', // orange-400
  pressure: '#FBBF24',
  forecastPressure: '#4BE383',
  increase: '#F2606B',
  decrease: '#3E93E0',
  // Storm classes in radar order, used by the map markers. The legend uses the same shades as classes.
  storm: {
    super: '#F05BE0', // purple-400
    extremelySevere: '#FB7185', // rose-400
    verySevere: '#FB923C', // orange-400
    severe: '#FBBF24', // amber-400
    cyclonicStorm: '#2EC8DC', // emerald-400
    weaker: '#38BDF8', // sky-400
  },
} as const;
