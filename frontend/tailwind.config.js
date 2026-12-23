/**
 * Look: a weather control room. Near-black screens in graphite panels, radar green for whatever is
 * live or selected, and the radar colour scale for storm strength.
 *
 * The colour names read as roles: navy = surfaces, slate = text and rules, cyan = the green accent,
 * emerald = the teal step of the storm scale (also "good"). Charts and the map take their colours
 * from src/config/theme.ts.
 *
 * @type {import('tailwindcss').Config}
 */
export default {
  content: [
    "./index.html",
    "./src/**/*.{js,ts,jsx,tsx}",
  ],
  theme: {
    extend: {
      colors: {
        navy: {
          950: '#090B0B', // Room and inset screens
          900: '#15191A', // Panels
          850: '#1B2021', // Card surfaces
          800: '#262D2E', // Hover/elevated surfaces
          700: '#36403F', // Active/selected states
        },
        rack: { DEFAULT: '#1D2223', dark: '#121616' },
        slate: {
          950: '#0C0F0F', 900: '#171C1C', 800: '#2B3334', 700: '#404B4B', 600: '#5B6867',
          500: '#8A9795', 400: '#A3AFAD', 300: '#C3CCCA', 200: '#DCE3E1', 100: '#F0F4F2', 50: '#FAFCFB',
        },
        cyan: {
          950: '#0A2A17', 900: '#0F3D21', 800: '#17592F', 700: '#1F7A40', 600: '#1F8A47',
          500: '#35C46A', 400: '#4BE383', 300: '#86F2AB', 200: '#B8F8CD',
        },
        blue: { 600: '#14532D' },
        emerald: {
          950: '#06292E', 900: '#0A3D45', 800: '#0F5661', 700: '#157583', 600: '#1C94A5',
          500: '#25B0C4', 400: '#2EC8DC', 300: '#7FE0ED', 200: '#B5EEF5',
        },
        purple: { 950: '#33082F', 700: '#94248A', 600: '#B52FA9', 400: '#F05BE0', 300: '#F7A0EE' },
      },
      fontFamily: {
        sans: ['"IBM Plex Sans"', 'system-ui', '-apple-system', 'sans-serif'],
        mono: ['"IBM Plex Mono"', 'Menlo', 'monospace'],
      },
      borderRadius: { sm: '1px', DEFAULT: '2px', md: '3px', lg: '3px', xl: '4px' },
      boxShadow: {
        // A panel's lit top edge and the dark gap around it
        'panel': 'inset 0 1px 0 rgba(255, 255, 255, 0.07), 0 0 0 1px #000000, 0 6px 16px rgba(0, 0, 0, 0.55)',
        'glow-cyan': '0 0 10px rgba(75, 227, 131, 0.28)',
      },
    },
  },
  plugins: [],
}
