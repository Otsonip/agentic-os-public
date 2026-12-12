// Bar zone massing (blockout): plain boxes, no materials yet.
//
// World: x right, y up, -z forward (the sea). Eye at y = 0, floor at y = -1.5.
// bearing 0 = sea, 90 = right (north), 180 = behind (east), 270 = left.
//
// Every object is placed by its BOTTOM, not its centre — that is what kept the
// first pass floating above the floor and sinking the truck into the sand.

export const FLOOR = -1.5;

const WOOD = [0.66, 0.45, 0.25];
const WOOD_DARK = [0.40, 0.26, 0.15];
const THATCH = [0.50, 0.38, 0.21];
const STEEL = [0.40, 0.45, 0.51];
const AMBER = [0.85, 0.55, 0.22];
const GLASS_GREEN = [0.42, 0.55, 0.36];
const TRUCK = [0.28, 0.34, 0.38];

const rad = (deg) => (deg * Math.PI) / 180;

const boxes = [];

// bearing/radius placement; rotation aligns local x with the tangent and
// local z with the radial direction
function place(bearing, r, { bottom, w, h, d, color, dx = 0, dz = 0 }) {
  const a = rad(bearing);
  boxes.push({
    x: Math.sin(a) * r + dx,
    y: bottom + h / 2,
    z: -Math.cos(a) * r + dz,
    sx: w, sy: h, sz: d,
    ry: rad(-bearing),
    color,
  });
}

// counter body, top, foot rail and backbar now come from art/bar_counter.glb

// ---------------------------------------------------------------- palapa
// four posts from the floor, a thatched canopy above them
for (const b of [-42, 42, 128, 202]) {
  place(b, 5.2, { bottom: FLOOR, w: 0.22, h: 3.4, d: 0.22, color: WOOD_DARK });
}
place(0, 4.6, { bottom: FLOOR + 3.4, w: 10.4, h: 0.12, d: 9.6, color: THATCH });
place(0, 6.9, { bottom: FLOOR + 3.1, w: 10.4, h: 0.10, d: 2.4, color: THATCH });
// two roof beams for silhouette
for (const b of [-70, 70]) {
  place(b, 3.4, { bottom: FLOOR + 3.3, w: 0.12, h: 0.12, d: 6.4, color: WOOD_DARK });
}

// ---------------------------------------------------------------- terrace
// table at 6.5 m: top 0.75 above the sand
place(0, 6.5, { bottom: FLOOR + 0.71, w: 1.30, h: 0.08, d: 0.82, color: WOOD });
for (const dx of [-0.52, 0.52]) {
  for (const dz of [-0.28, 0.28]) {
    place(0, 6.5, { bottom: FLOOR, w: 0.06, h: 0.71, d: 0.06, color: WOOD_DARK, dx, dz });
  }
}
for (const bearing of [-9, 9]) {
  place(bearing, 7.4, { bottom: FLOOR + 0.42, w: 0.36, h: 0.06, d: 0.36, color: WOOD });
  for (const [dx, dz] of [[-0.14, -0.14], [0.14, -0.14], [-0.14, 0.14], [0.14, 0.14]]) {
    place(bearing, 7.4, { bottom: FLOOR, w: 0.04, h: 0.42, d: 0.04, color: WOOD_DARK, dx, dz });
  }
}

// ---------------------------------------------------------------- bunker
// steel block behind the backbar, doorway gap in the middle
place(180, 2.9, { bottom: FLOOR, w: 1.7, h: 3.2, d: 2.6, color: STEEL, dx: -1.6 });
place(180, 2.9, { bottom: FLOOR, w: 1.7, h: 3.2, d: 2.6, color: STEEL, dx: 1.6 });
place(180, 2.9, { bottom: FLOOR + 2.3, w: 1.6, h: 0.9, d: 2.6, color: STEEL });

// ---------------------------------------------------------------- radio
place(-90, 1.55, { bottom: FLOOR + 1.05, w: 0.34, h: 0.24, d: 0.20, color: [0.22, 0.17, 0.14], dz: -0.575 });
place(-90, 1.55, { bottom: FLOOR + 1.07, w: 0.30, h: 0.06, d: 0.16, color: AMBER, dz: -0.575 });

// ---------------------------------------------------------------- truck
// far left on the sand, 9 m out, facing the sea
place(315, 9.0, { bottom: FLOOR, w: 4.2, h: 1.5, d: 1.9, color: TRUCK });
place(315, 9.0, { bottom: FLOOR + 1.5, w: 1.7, h: 1.0, d: 1.8, color: TRUCK, dx: 1.0 });
place(315, 9.0, { bottom: FLOOR + 2.5, w: 0.9, h: 0.55, d: 0.9, color: [0.72, 0.74, 0.76], dx: 0.9 });

export const BAR_BOXES = boxes;