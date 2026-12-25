export type WindUnit = 'kt' | 'kmh' | 'mph';
export type PressureUnit = 'hpa' | 'mb';

export interface Units {
  wind: WindUnit;
  pressure: PressureUnit;
}

const STORAGE_KEY = 'vorticast_units';
const WIND = {
  kt: { label: 'kt', perKnot: 1 },
  kmh: { label: 'km/h', perKnot: 1.852 },
  mph: { label: 'mph', perKnot: 1.15078 },
};
const PRESSURE = { hpa: 'hPa', mb: 'mb' };

const load = (): Units => {
  try {
    const saved = JSON.parse(localStorage.getItem(STORAGE_KEY) ?? '{}');
    return { wind: saved.wind in WIND ? saved.wind : 'kt', pressure: saved.pressure in PRESSURE ? saved.pressure : 'hpa' };
  } catch {
    return { wind: 'kt', pressure: 'hpa' };
  }
};

// App keeps the same value in its state, so changing it redraws every page.
let units = load();

export const getUnits = (): Units => units;

export const saveUnits = (next: Units): void => {
  units = next;
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(next));
  } catch {
    // Without storage the choice lasts until the page is reloaded.
  }
};

export const windLabel = (): string => WIND[units.wind].label;
export const pressureLabel = (): string => PRESSURE[units.pressure];

/** A wind speed in the chosen unit. Knots are stored values, so they are never rounded here. */
export const windValue = (knots: number, digits = 0): number =>
  units.wind === 'kt' ? knots : Number((knots * WIND[units.wind].perKnot).toFixed(digits));

/** Converts the knots inside a sentence from the server, such as "by 7.4 kts (30.5 -> 23.1 kts)". */
export const windText = (text: string): string =>
  units.wind === 'kt'
    ? text
    : text.replace(/(\d+(?:\.\d+)?)(?: -> (\d+(?:\.\d+)?))? (?:kts?|knots)\b/g, (_, from: string, to?: string) =>
        [from, to].filter((n): n is string => n !== undefined).map((n) => windValue(Number(n), n.includes('.') ? 1 : 0)).join(' -> ') +
        ` ${windLabel()}`
      );
