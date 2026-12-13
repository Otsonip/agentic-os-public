// Rantabaari world definition: four zones around the ring, three times of day.
// Colour values are linear-ish (0..1) and used by both the WebGPU and the
// canvas-2D path, so the two renderers stay comparable.

export const ZONES = [
  { id: 'baari',    name: 'BAARI',    yaw: 0,   accent: [1.00, 0.69, 0.40], props: 'tiski + palapa' },
  { id: 'komento',  name: 'COMMAND',  yaw: 90,  accent: [0.40, 0.88, 1.00], props: 'data wall' },
  { id: 'bunkkeri', name: 'BUNKER',   yaw: 180, accent: [0.54, 0.71, 1.00], props: 'racks + map table' },
  { id: 'terassi',  name: 'TERASSI',  yaw: 270, accent: [0.49, 0.89, 0.63], props: 'meri + avolava' },
];

export const MODES = ['day', 'evening', 'night'];

export const THEMES = {
  day: {
    skyTop: [0.26, 0.56, 0.83],
    skyHorizon: [0.78, 0.88, 0.93],
    ground: [0.78, 0.68, 0.47],
    sunDir: [0.18, 0.70, -0.66],   // high, ahead over the sea
    sunPower: 1.0,
    gridScale: 1.0,
    panelTint: 1.0,
  },
  evening: {
    skyTop: [0.09, 0.17, 0.30],
    skyHorizon: [0.96, 0.52, 0.27],
    ground: [0.52, 0.36, 0.25],
    sunDir: [0.10, 0.09, -1.0],    // low, straight over the water
    sunPower: 1.35,
    gridScale: 0.8,
    panelTint: 1.0,
  },
  night: {
    skyTop: [0.015, 0.03, 0.07],
    skyHorizon: [0.06, 0.10, 0.17],
    ground: [0.09, 0.11, 0.15],
    sunDir: [-0.30, 0.45, 0.72],   // moon behind and high
    sunPower: 0.30,
    gridScale: 0.5,
    panelTint: 0.9,
  },
};

export function themeFor(mode) {
  return THEMES[mode] || THEMES.day;
}

// which zone a given yaw belongs to
export function zoneAt(yaw) {
  const y = ((yaw % 360) + 360) % 360;
  const i = Math.round(y / 90) % 4;
  return ZONES[i];
}