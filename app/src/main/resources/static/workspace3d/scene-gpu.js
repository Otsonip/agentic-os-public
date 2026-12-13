// impl-B · WebGPU world renderer
// Layers, back to front: sky (gradient + sun), sand ground, floor grid + zone
// arcs, then the eight panels. One render pass per eye, same camera maths as
// the canvas-2D path.
//
//   const gpu = await initGpu(cv2);
//   gpu.render({ yaw, pitch, roll }, toeInRad, w, h, split, theme)

import { ZONES } from './world.js';
import { BAR_BOXES } from './props.js';

const GRID_Y = -1.5, GRID_MIN = -22, GRID_MAX = 22;
const DECK_R = 6, PW = 2.3, PH = 1.3;
const ARC_R = 12, ARC_SPAN = 25;   // must sit beyond ~9 m to be visible at eye level

const LABELS = [
  ['LOOP', '#5fd0ff'], ['GRAPH', '#7de3a0'], ['SIM', '#ffc861'], ['SURFACE', '#c39bff'],
  ['COORD', '#ff9f7a'], ['SANDBOX', '#66d9d0'], ['POSE', '#8ab4ff'], ['NEXT', '#ff8fb1'],
];

// ------------------------------------------------------------------ mat4
const mat4 = {
  mul(a, b) {
    const out = new Float32Array(16);
    for (let c = 0; c < 4; c++) {
      for (let r = 0; r < 4; r++) {
        out[c * 4 + r] = a[r] * b[c * 4] + a[4 + r] * b[c * 4 + 1] +
          a[8 + r] * b[c * 4 + 2] + a[12 + r] * b[c * 4 + 3];
      }
    }
    return out;
  },
  rotX(t) {
    const c = Math.cos(t), s = Math.sin(t);
    return new Float32Array([1, 0, 0, 0, 0, c, s, 0, 0, -s, c, 0, 0, 0, 0, 1]);
  },
  rotY(t) {
    const c = Math.cos(t), s = Math.sin(t);
    return new Float32Array([c, 0, -s, 0, 0, 1, 0, 0, s, 0, c, 0, 0, 0, 0, 1]);
  },
  rotZ(t) {
    const c = Math.cos(t), s = Math.sin(t);
    return new Float32Array([c, s, 0, 0, -s, c, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1]);
  },
  perspective(fovy, aspect, near, far) {
    const f = 1 / Math.tan(fovy / 2);
    return new Float32Array([
      f / aspect, 0, 0, 0,
      0, f, 0, 0,
      0, 0, far / (near - far), -1,
      0, 0, (near * far) / (near - far), 0,
    ]);
  },
  view(cam) {
    const v = mat4.mul(mat4.mul(mat4.rotY(-cam.yaw), mat4.rotX(-cam.pitch)),
      mat4.rotZ(-cam.roll));
    // view = Rᵀ · T(−e): the translation column becomes −(Rᵀ e). Without this the
    // camera can only rotate, which is what a 3DoF tracker gives you by default.
    const e = cam.pos;
    if (e) {
      for (let c = 0; c < 3; c++) {
        v[12 + c] = -(v[c] * e[0] + v[4 + c] * e[1] + v[8 + c] * e[2]);
      }
    }
    return v;
  },
  // camera basis in world space = transpose of the view rotation
  basis(cam) {
    const v = mat4.view(cam);
    const right = [v[0], v[4], v[8]];
    const up = [v[1], v[5], v[9]];
    const fwd = [-v[2], -v[6], -v[10]];
    return { right, up, fwd };
  },
};

// ------------------------------------------------------------------ atlas
function buildAtlas() {
  const cw = 512, ch = 288, cols = 2, rows = 4;
  const c = document.createElement('canvas');
  c.width = cw * cols;
  c.height = ch * rows;
  const g = c.getContext('2d');
  g.fillStyle = '#080e16';
  g.fillRect(0, 0, c.width, c.height);
  g.textAlign = 'center';
  g.textBaseline = 'middle';
  LABELS.forEach(([label, colour], i) => {
    const x = (i % cols) * cw, y = Math.floor(i / cols) * ch;
    g.strokeStyle = colour;
    g.lineWidth = 5;
    g.globalAlpha = 0.6;
    g.strokeRect(x + 3, y + 3, cw - 6, ch - 6);
    g.globalAlpha = 1;
    g.fillStyle = colour;
    g.font = '600 74px "Cascadia Mono", monospace';
    g.fillText(label, x + cw / 2, y + ch * 0.34);
    g.fillStyle = '#8ea7c2';
    g.font = '23px "Cascadia Mono", monospace';
    g.fillText('graph.load  simulate.run', x + cw / 2, y + ch * 0.63);
    g.fillText('ui.template  view.set', x + cw / 2, y + ch * 0.79);
  });
  return { canvas: c, cols, rows };
}

// ------------------------------------------------------------------ geometry
// line vertex: x, y, z, r, g, b, a
function buildLines() {
  const v = [];
  const push = (x1, y1, z1, x2, y2, z2, c, a) => v.push(x1, y1, z1, c[0], c[1], c[2], a,
    x2, y2, z2, c[0], c[1], c[2], a);

  const grid = [0.42, 0.62, 0.78];
  for (let x = GRID_MIN; x <= GRID_MAX; x += 2) push(x, GRID_Y, GRID_MIN, x, GRID_Y, GRID_MAX, grid, 0.34);
  for (let z = GRID_MIN; z <= GRID_MAX; z += 2) push(GRID_MIN, GRID_Y, z, GRID_MAX, GRID_Y, z, grid, 0.34);

  // one floor arc per zone, at its own accent colour
  for (const zone of ZONES) {
    const base = (zone.yaw * Math.PI) / 180;
    const steps = 16;
    for (let i = 0; i < steps; i++) {
      const a1 = base - (ARC_SPAN * Math.PI / 180) + (2 * ARC_SPAN * Math.PI / 180) * (i / steps);
      const a2 = base - (ARC_SPAN * Math.PI / 180) + (2 * ARC_SPAN * Math.PI / 180) * ((i + 1) / steps);
      push(Math.sin(a1) * ARC_R, GRID_Y + 0.01, -Math.cos(a1) * ARC_R,
        Math.sin(a2) * ARC_R, GRID_Y + 0.01, -Math.cos(a2) * ARC_R, zone.accent, 0.85);
    }
  }
  return new Float32Array(v);
}

const LINE_VERTS = buildLines();

const QUAD_VERTS = new Float32Array([
  -0.5, -0.5, -1, -1,
  0.5, -0.5, 1, -1,
  0.5, 0.5, 1, 1,
  -0.5, -0.5, -1, -1,
  0.5, 0.5, 1, 1,
  -0.5, 0.5, -1, 1,
]);

const GROUND_VERTS = (() => {
  const s = 60, y = GRID_Y - 0.02;
  return new Float32Array([
    -s, y, -s, s, y, -s, s, y, s,
    -s, y, -s, s, y, s, -s, y, s,
  ]);
})();

// ------------------------------------------------------------------ boxes
// solid massing for the bar zone: one instanced unit cube, per-instance colour
const BOX_STRIDE = 24;   // 4+4+4 matrix columns, colour, params(ry)
const BOX_VERTS = (() => {
  const faces = [
    [[0, 0, 1], [[-.5, -.5, .5], [.5, -.5, .5], [.5, .5, .5], [-.5, .5, .5]]],
    [[0, 0, -1], [[.5, -.5, -.5], [-.5, -.5, -.5], [-.5, .5, -.5], [.5, .5, -.5]]],
    [[1, 0, 0], [[.5, -.5, .5], [.5, -.5, -.5], [.5, .5, -.5], [.5, .5, .5]]],
    [[-1, 0, 0], [[-.5, -.5, -.5], [-.5, -.5, .5], [-.5, .5, .5], [-.5, .5, -.5]]],
    [[0, 1, 0], [[-.5, .5, .5], [.5, .5, .5], [.5, .5, -.5], [-.5, .5, -.5]]],
    [[0, -1, 0], [[-.5, -.5, -.5], [.5, -.5, -.5], [.5, -.5, .5], [-.5, -.5, .5]]],
  ];
  const v = [];
  for (const [n, corners] of faces) {
    for (const i of [0, 1, 2, 0, 2, 3]) v.push(...corners[i], ...n);
  }
  return new Float32Array(v);
})();

// static props: sorted far to near once (the camera never translates, so the
// order is rotation-invariant — painter's algorithm without a depth buffer)
function boxInstances(list) {
  const sorted = [...list].sort((a, b) =>
    (b.x * b.x + b.z * b.z) - (a.x * a.x + a.z * a.z));
  const data = new Float32Array(sorted.length * BOX_STRIDE);
  sorted.forEach((b, i) => {
    const c = Math.cos(b.ry), s = Math.sin(b.ry);
    const o = i * BOX_STRIDE;
    data.set([c * b.sx, 0, -s * b.sx, 0], o);      // local x
    data.set([0, b.sy, 0, 0], o + 4);              // local y
    data.set([s * b.sz, 0, c * b.sz, 0], o + 8);   // local z
    data.set([b.x, b.y, b.z, 1], o + 12);          // translation
    data.set([b.color[0], b.color[1], b.color[2], 1], o + 16);
    data.set([b.ry, 0, 0, 0], o + 20);
  });
  return data;
}

// ------------------------------------------------------------------ GLB
// Minimal glTF 2.0 binary loader: positions, normals, indices and the
// material base colour, flattened through the node hierarchy into two big
// arrays. Textures and skinning are out of scope for the massing stage.

const GLB_MAGIC = 0x46546C67;

function accessorData(json, bin, accIndex) {
  const acc = json.accessors[accIndex];
  const comps = { SCALAR: 1, VEC2: 2, VEC3: 3, VEC4: 4 }[acc.type];
  const readers = {
    5120: [DataView.prototype.getInt8, 1],
    5121: [DataView.prototype.getUint8, 1],
    5122: [DataView.prototype.getInt16, 2],
    5123: [DataView.prototype.getUint16, 2],
    5125: [DataView.prototype.getUint32, 4],
    5126: [DataView.prototype.getFloat32, 4],
  };
  const [read, size] = readers[acc.componentType];
  const stride = json.bufferViews[acc.bufferView].byteStride || comps * size;
  const base = (json.bufferViews[acc.bufferView].byteOffset || 0) + (acc.byteOffset || 0);
  const dv = new DataView(bin.buffer, bin.byteOffset);
  const out = new Float32Array(acc.count * comps);
  for (let i = 0; i < acc.count; i++) {
    for (let c = 0; c < comps; c++) {
      out[i * comps + c] = read.call(dv, base + i * stride + c * size, true);
    }
  }
  return { data: out, comps, count: acc.count };
}

function nodeMatrix(node) {
  if (node.matrix) return node.matrix;
  const [tx, ty, tz] = node.translation || [0, 0, 0];
  const [qx, qy, qz, qw] = node.rotation || [0, 0, 0, 1];
  const [sx, sy, sz] = node.scale || [1, 1, 1];
  const x2 = qx + qx, y2 = qy + qy, z2 = qz + qz;
  const xx = qx * x2, xy = qx * y2, xz = qx * z2;
  const yy = qy * y2, yz = qy * z2, zz = qz * z2;
  const wx = qw * x2, wy = qw * y2, wz = qw * z2;
  return [
    (1 - (yy + zz)) * sx, (xy + wz) * sx, (xz - wy) * sx, 0,
    (xy - wz) * sy, (1 - (xx + zz)) * sy, (yz + wx) * sy, 0,
    (xz + wy) * sz, (yz - wx) * sz, (1 - (xx + yy)) * sz, 0,
    tx, ty, tz, 1,
  ];
}

const mat4MulCols = (a, b) => mat4.mul(new Float32Array(a), new Float32Array(b));

export const SHOW_PANELS = !new URLSearchParams(location.search).has('panels') ||
  new URLSearchParams(location.search).get('panels') !== '0';

const MAT_ORDER = ['wood', 'steel', 'thatch', 'sand'];
const MAT_INDEX = (name) => {
  const n = (name || '').toLowerCase();
  const i = MAT_ORDER.findIndex((k) => n.includes(k));
  return i;
};

export async function loadGLB(url) {
  const buf = await (await fetch(url)).arrayBuffer();
  const dv = new DataView(buf);
  if (dv.getUint32(0, true) !== GLB_MAGIC) throw new Error('ei GLB-tiedosto');
  let offset = 12, json = null, bin = null;
  while (offset + 8 <= buf.byteLength) {
    const len = dv.getUint32(offset, true);
    const type = dv.getUint32(offset + 4, true);
    const chunk = new Uint8Array(buf, offset + 8, len);
    if (type === 0x4E4F534A) json = JSON.parse(new TextDecoder().decode(chunk));
    else if (type === 0x004E4942) bin = chunk;
    offset += 8 + len;
  }
  if (!json || !bin) throw new Error('GLB: JSON tai BIN puuttuu');

  const verts = [];
  const idx = [];
  const draws = [];
  let vbase = 0, ibase = 0;

  const walk = (nodeIndex, parent) => {
    const node = json.nodes[nodeIndex];
    const world = mat4MulCols(parent, nodeMatrix(node));
    if (node.mesh !== undefined) {
      for (const prim of json.meshes[node.mesh].primitives) {
        const pos = accessorData(json, bin, prim.attributes.POSITION);
        const nrm = prim.attributes.NORMAL !== undefined
          ? accessorData(json, bin, prim.attributes.NORMAL) : null;
        const uvs = prim.attributes.TEXCOORD_0 !== undefined
          ? accessorData(json, bin, prim.attributes.TEXCOORD_0) : null;
        const matName = prim.material !== undefined ? json.materials[prim.material].name : '';
        const matIdx = MAT_INDEX(matName);
        const material = prim.material !== undefined
          ? (json.materials[prim.material].pbrMetallicRoughness || {}).baseColorFactor
            || [0.7, 0.7, 0.7, 1] : [0.7, 0.7, 0.7, 1];

        for (let i = 0; i < pos.count; i++) {
          const x = pos.data[i * 3], y = pos.data[i * 3 + 1], z = pos.data[i * 3 + 2];
          verts.push(
            world[0] * x + world[4] * y + world[8] * z + world[12],
            world[1] * x + world[5] * y + world[9] * z + world[13],
            world[2] * x + world[6] * y + world[10] * z + world[14],
          );
          if (nrm) {
            const nx = nrm.data[i * 3], ny = nrm.data[i * 3 + 1], nz = nrm.data[i * 3 + 2];
            let ax = world[0] * nx + world[4] * ny + world[8] * nz;
            let ay = world[1] * nx + world[5] * ny + world[9] * nz;
            let az = world[2] * nx + world[6] * ny + world[10] * nz;
            const l = Math.hypot(ax, ay, az) || 1;
            verts.push(ax / l, ay / l, az / l);
          } else {
            verts.push(0, 1, 0);
          }
          if (uvs) {
            verts.push(uvs.data[i * 2], uvs.data[i * 2 + 1]);
          } else {
            verts.push(0, 0);
          }
          verts.push(matIdx);
          verts.push(material[0], material[1], material[2]);
        }

        const count = prim.indices !== undefined
          ? accessorData(json, bin, prim.indices)
          : null;
        if (count) {
          for (let i = 0; i < count.count; i++) idx.push(vbase + count.data[i]);
        } else {
          for (let i = 0; i < pos.count; i++) idx.push(vbase + i);
        }
        draws.push({ first: ibase, count: count ? count.count : pos.count });
        vbase += pos.count;
        ibase += count ? count.count : pos.count;
      }
    }
    for (const child of node.children || []) walk(child, world);
  };

  const identity = new Float32Array([1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1]);
  const scene = json.scenes[json.scene || 0] || json.scenes[0];
  for (const root of scene.nodes) walk(root, identity);

  const vertsArr = new Float32Array(verts);
  const bmin = [Infinity, Infinity, Infinity];
  const bmax = [-Infinity, -Infinity, -Infinity];
  for (let i = 0; i < vertsArr.length; i += 12) {
    for (let a = 0; a < 3; a++) {
      bmin[a] = Math.min(bmin[a], vertsArr[i + a]);
      bmax[a] = Math.max(bmax[a], vertsArr[i + a]);
    }
  }
  return {
    vertices: vertsArr,
    bbox: { min: bmin, max: bmax },
    indices: new Uint32Array(idx),
    draws,
  };
}

// ------------------------------------------------------------------ textures
// One 2D array per map channel: layer index comes from the material name, so a
// whole GLB samples four materials with a single bind group.
export async function loadTextureArray(device, urls, srgb) {
  const images = [];
  for (const u of urls) {
    try {
      const res = await fetch(u);
      if (!res.ok) throw new Error(res.status);
      images.push(await createImageBitmap(await res.blob()));
    } catch (e) {
      images.push(null);
    }
  }
  const first = images.find(Boolean);
  if (!first) throw new Error('no textures at all');
  const tex = device.createTexture({
    size: [first.width, first.height, urls.length],
    format: srgb ? 'rgba8unorm-srgb' : 'rgba8unorm',
    dimension: '2d',
    mipLevelCount: 1,
    usage: GPUTextureUsage.TEXTURE_BINDING | GPUTextureUsage.COPY_DST |
      GPUTextureUsage.RENDER_ATTACHMENT,
  });
  images.forEach((img, i) => {
    if (!img) return;
    device.queue.copyExternalImageToTexture(
      { source: img }, { texture: tex, origin: { x: 0, y: 0, z: i } },
      [img.width, img.height]);
  });
  return tex;
}

// per instance: 3 basis columns + translation + atlas uv offset
const INSTANCE_STRIDE = 18;
function instanceData() {
  const data = new Float32Array(LABELS.length * INSTANCE_STRIDE);
  LABELS.forEach((_, i) => {
    const a = (i / LABELS.length) * Math.PI * 2;
    const cx = Math.sin(a) * DECK_R, cz = -Math.cos(a) * DECK_R;
    const rx = Math.cos(a), rz = Math.sin(a);
    const o = i * INSTANCE_STRIDE;
    data.set([rx * PW, 0, rz * PW, 0], o);
    data.set([0, PH, 0, 0], o + 4);
    data.set([0, 0, 1, 0], o + 8);
    data.set([cx, 0.15, cz, 1], o + 12);
    data.set([(i % 2) * 0.5, Math.floor(i / 2) * 0.25], o + 16);
  });
  return data;
}

// ------------------------------------------------------------------ shaders
const WGSL = /* wgsl */ `
struct U {
  viewProj  : mat4x4<f32>,
  camRight  : vec4<f32>,
  camUp     : vec4<f32>,
  camFwd    : vec4<f32>,
  skyTop    : vec4<f32>,
  skyHor    : vec4<f32>,
  groundCol : vec4<f32>,   // rgb + grid strength
  sun       : vec4<f32>,   // xyz direction, w power
  params    : vec4<f32>,   // x tanX, y tanY
};
@group(0) @binding(0) var<uniform> u : U;

// filmic curve, applied to every opaque surface so the sky and the meshes
// share one response
fn aces(x : vec3<f32>) -> vec3<f32> {
  let a = 2.51; let b = 0.03; let c = 2.43; let d = 0.59; let e = 0.14;
  return clamp((x * (a * x + b)) / (x * (c * x + d) + e),
               vec3<f32>(0.0), vec3<f32>(1.0));
}

// ---------------- sky
struct SkyOut {
  @builtin(position) clip : vec4<f32>,
  @location(0) ndc : vec2<f32>,
};

@vertex
fn vs_sky(@builtin(vertex_index) i : u32) -> SkyOut {
  var p = array<vec2<f32>, 3>(
    vec2<f32>(-1.0, -1.0), vec2<f32>(3.0, -1.0), vec2<f32>(-1.0, 3.0));
  var o : SkyOut;
  o.clip = vec4<f32>(p[i], 0.0, 1.0);
  o.ndc = p[i];
  return o;
}

@fragment
fn fs_sky(i : SkyOut) -> @location(0) vec4<f32> {
  let dir = normalize(u.camFwd.xyz + u.camRight.xyz * (i.ndc.x * u.params.x)
                    + u.camUp.xyz * (i.ndc.y * u.params.y));
  let t = max(dir.y, 0.0);
  var col = mix(u.skyHor.rgb, u.skyTop.rgb, pow(t, 0.55));
  let sd = max(dot(dir, normalize(u.sun.xyz)), 0.0);
  col = col + vec3<f32>(1.0, 0.94, 0.82) * pow(sd, 240.0) * u.sun.w * 2.0;
  col = col + vec3<f32>(1.0, 0.86, 0.70) * pow(sd, 14.0) * u.sun.w * 0.22;
  return vec4<f32>(aces(col * 1.15), 1.0);
}

// ---------------- ground plane
struct GOut {
  @builtin(position) clip : vec4<f32>,
  @location(0) world : vec3<f32>,
};

@vertex
fn vs_ground(@location(0) pos : vec3<f32>) -> GOut {
  var o : GOut;
  o.clip = u.viewProj * vec4<f32>(pos, 1.0);
  o.world = pos;
  return o;
}

@fragment
fn fs_ground(i : GOut) -> @location(0) vec4<f32> {
  let d = length(i.world.xz);
  let fog = smoothstep(16.0, 52.0, d);
  let col = mix(u.groundCol.rgb, u.skyHor.rgb, fog);
  return vec4<f32>(aces(col * 1.10), 1.0);
}

// ---------------- lines (grid + zone arcs), per-vertex colour
struct LineIn {
  @location(0) pos : vec3<f32>,
  @location(1) col : vec4<f32>,
};
struct LineOut {
  @builtin(position) clip : vec4<f32>,
  @location(0) col : vec4<f32>,
};

@vertex
fn vs_line(v : LineIn) -> LineOut {
  var o : LineOut;
  o.clip = u.viewProj * vec4<f32>(v.pos, 1.0);
  o.col = v.col;
  return o;
}

@fragment
fn fs_line(i : LineOut) -> @location(0) vec4<f32> {
  return vec4<f32>(i.col.rgb, i.col.a * u.groundCol.w);
}

// ---------------- boxes (solid massing)
struct BoxIn {
  @location(0) pos   : vec3<f32>,
  @location(1) nrm   : vec3<f32>,
  @location(2) m0    : vec4<f32>,
  @location(3) m1    : vec4<f32>,
  @location(4) m2    : vec4<f32>,
  @location(5) trans : vec4<f32>,
  @location(6) col   : vec4<f32>,
  @location(7) extra : vec4<f32>,   // x = rotation about Y
};

struct BoxOut {
  @builtin(position) clip : vec4<f32>,
  @location(0) nrm  : vec3<f32>,
  @location(1) col  : vec3<f32>,
  @location(2) dist : f32,
};

@vertex
fn vs_box(v : BoxIn) -> BoxOut {
  let model = mat4x4<f32>(v.m0, v.m1, v.m2, v.trans);
  let world = model * vec4<f32>(v.pos, 1.0);
  let ry = v.extra.x;
  let c = cos(ry);
  let s = sin(ry);
  var o : BoxOut;
  o.clip = u.viewProj * world;
  o.nrm = normalize(vec3<f32>(c * v.nrm.x + s * v.nrm.z, v.nrm.y,
                              -s * v.nrm.x + c * v.nrm.z));
  o.col = v.col.rgb;
  o.dist = length(world.xyz);
  return o;
}

@fragment
fn fs_box(i : BoxOut) -> @location(0) vec4<f32> {
  let sunDir = normalize(u.sun.xyz);
  let d = max(dot(i.nrm, sunDir), 0.0);
  let amb = 0.45 + 0.20 * max(i.nrm.y, 0.0);
  var col = i.col * (amb + d * 0.80 * u.sun.w);
  let fog = smoothstep(12.0, 34.0, i.dist) * 0.85;
  col = mix(col, u.skyHor.rgb * 0.65 + u.skyTop.rgb * 0.35, fog);
  return vec4<f32>(aces(col), 1.0);
}

// ---------------- GLB meshes (textured, GGX, ACES)
@group(0) @binding(1) var albedoArr : texture_2d_array<f32>;
@group(0) @binding(2) var normalArr : texture_2d_array<f32>;
@group(0) @binding(3) var roughArr  : texture_2d_array<f32>;
@group(0) @binding(4) var texSamp   : sampler;

struct MeshIn {
  @location(0) pos : vec3<f32>,
  @location(1) nrm : vec3<f32>,
  @location(2) uv  : vec2<f32>,
  @location(3) mat : f32,
  @location(4) col : vec3<f32>,
};
struct MeshOut {
  @builtin(position) clip : vec4<f32>,
  @location(0) world : vec3<f32>,
  @location(1) nrm   : vec3<f32>,
  @location(2) uv    : vec2<f32>,
  @location(3) mat   : f32,
  @location(4) col   : vec3<f32>,
};

@vertex
fn vs_mesh(v : MeshIn) -> MeshOut {
  var o : MeshOut;
  o.clip = u.viewProj * vec4<f32>(v.pos, 1.0);
  o.world = v.pos;
  o.nrm = v.nrm;
  o.uv = v.uv;
  o.mat = v.mat;
  o.col = v.col;
  return o;
}

@fragment
fn fs_mesh(i : MeshOut) -> @location(0) vec4<f32> {
  // WGSL forbids textureSample inside non-uniform control flow, so every sample
  // and every derivative is taken unconditionally and the material choice is a
  // select afterwards. layer < 0 means an untextured material (brass).
  let layerRaw = i32(i.mat + 0.5);
  let layer = max(layerRaw, 0);
  let texMask = select(0.0, 1.0, layerRaw >= 0);

  let albSample = textureSample(albedoArr, texSamp, i.uv, layer).rgb;
  let roughSample = textureSample(roughArr, texSamp, i.uv, layer).r;
  let nSample = textureSample(normalArr, texSamp, i.uv, layer).xyz * 2.0 - 1.0;

  var n = normalize(i.nrm);

  // tangent basis from screen derivatives: no tangents needed in the GLB
  let dp1 = dpdx(i.world);
  let dp2 = dpdy(i.world);
  let duv1 = dpdx(i.uv);
  let duv2 = dpdy(i.uv);
  let dp2perp = cross(dp2, n);
  let dp1perp = cross(n, dp1);
  let t = dp2perp * duv1.x + dp1perp * duv2.x;
  let b = dp2perp * duv1.y + dp1perp * duv2.y;
  let invmax = inverseSqrt(max(dot(t, t), dot(b, b)) + 1e-8);
  let nPerturbed = normalize(vec3<f32>(dot(t * invmax, nSample),
                                       dot(b * invmax, nSample),
                                       dot(n, nSample)));

  var albedo = mix(i.col, albSample, texMask);
  var rough = mix(0.45, roughSample, texMask);
  // flat brass stays crisp; a perturbation on a flat colour would only add noise
  if (texMask > 0.5) { n = nPerturbed; }

  let L = normalize(u.sun.xyz);
  let V = normalize(-i.world);
  let H = normalize(L + V);
  let NoL = max(dot(n, L), 0.0);
  let NoH = max(dot(n, H), 0.0);
  let VoH = max(dot(V, H), 0.0);

  let a = max(rough * rough, 0.02);
  let dd = (a * a) / (3.14159 * pow(NoH * NoH * (a * a - 1.0) + 1.0, 2.0));
  let F = 0.04 + 0.96 * pow(1.0 - VoH, 5.0);
  let spec = dd * F * 0.25;

  let amb = 0.42 + 0.26 * max(n.y, 0.0);
  var col = albedo * (amb + NoL * 0.85 * u.sun.w);
  col = col + vec3<f32>(1.0, 0.93, 0.82) * spec * NoL * u.sun.w * 1.6;
  col = col + u.skyHor.rgb * 0.08 * F;

  let fog = smoothstep(12.0, 34.0, length(i.world)) * 0.85;
  col = mix(col, u.skyHor.rgb * 0.65 + u.skyTop.rgb * 0.35, fog);

  col = aces(col);
  let suv = i.clip.xy / vec2<f32>(u.params.z, u.params.w);
  let vg = distance(suv, vec2<f32>(0.5));
  col = col * (1.0 - vg * vg * 0.30);
  return vec4<f32>(col, 1.0);
}

// ---------------- panels
struct QuadIn {
  @location(0) pos   : vec2<f32>,
  @location(1) uv    : vec2<f32>,
  @location(2) m0    : vec4<f32>,
  @location(3) m1    : vec4<f32>,
  @location(4) m2    : vec4<f32>,
  @location(5) trans : vec4<f32>,
  @location(6) atlas : vec2<f32>,
};

struct QuadOut {
  @builtin(position) clip : vec4<f32>,
  @location(0) uv : vec2<f32>,
};

@vertex
fn vs_quad(v : QuadIn) -> QuadOut {
  let model = mat4x4<f32>(v.m0, v.m1, v.m2, v.trans);
  var o : QuadOut;
  o.clip = u.viewProj * model * vec4<f32>(v.pos, 0.0, 1.0);
  o.uv = v.atlas + vec2<f32>(v.uv.x * 0.5 + 0.5, 0.5 - v.uv.y * 0.5) * vec2<f32>(0.5, 0.25);
  return o;
}

@group(0) @binding(1) var tex : texture_2d<f32>;
@group(0) @binding(2) var smp : sampler;

@fragment
fn fs_quad(i : QuadOut) -> @location(0) vec4<f32> {
  return textureSample(tex, smp, i.uv);
}
`;

export async function initGpu(canvas) {
  if (!('gpu' in navigator)) throw new Error('WebGPU is not available in this browser');
  const adapter = await navigator.gpu.requestAdapter();
  if (!adapter) throw new Error('GPU-adapteria ei saatu');
  const device = await adapter.requestDevice();
  const context = canvas.getContext('webgpu');
  if (!context) throw new Error('webgpu-context ei auennut');
  const format = navigator.gpu.getPreferredCanvasFormat();

  const module = device.createShaderModule({ code: WGSL });

  const uboFloats = 48;
  const ubo = device.createBuffer({
    size: uboFloats * 4,
    usage: GPUBufferUsage.UNIFORM | GPUBufferUsage.COPY_DST,
  });

  const blend = {
    color: { srcFactor: 'src-alpha', dstFactor: 'one-minus-src-alpha', operation: 'add' },
    alpha: { srcFactor: 'one', dstFactor: 'one-minus-src-alpha', operation: 'add' },
  };

  const skyPipe = device.createRenderPipeline({
    layout: 'auto',
    vertex: { module, entryPoint: 'vs_sky' },
    fragment: { module, entryPoint: 'fs_sky', targets: [{ format }] },
    primitive: { topology: 'triangle-list' },
  });

  const groundBuf = device.createBuffer({
    size: GROUND_VERTS.byteLength,
    usage: GPUBufferUsage.VERTEX | GPUBufferUsage.COPY_DST,
  });
  device.queue.writeBuffer(groundBuf, 0, GROUND_VERTS);

  const groundPipe = device.createRenderPipeline({
    layout: 'auto',
    vertex: {
      module, entryPoint: 'vs_ground',
      buffers: [{ arrayStride: 12, attributes: [{ shaderLocation: 0, offset: 0, format: 'float32x3' }] }],
    },
    fragment: { module, entryPoint: 'fs_ground', targets: [{ format }] },
    primitive: { topology: 'triangle-list' },
  });

  const lineBuf = device.createBuffer({
    size: LINE_VERTS.byteLength,
    usage: GPUBufferUsage.VERTEX | GPUBufferUsage.COPY_DST,
  });
  device.queue.writeBuffer(lineBuf, 0, LINE_VERTS);

  const linePipe = device.createRenderPipeline({
    layout: 'auto',
    vertex: {
      module, entryPoint: 'vs_line',
      buffers: [{
        arrayStride: 28,
        attributes: [
          { shaderLocation: 0, offset: 0, format: 'float32x3' },
          { shaderLocation: 1, offset: 12, format: 'float32x4' },
        ],
      }],
    },
    fragment: { module, entryPoint: 'fs_line', targets: [{ format, blend }] },
    primitive: { topology: 'line-list' },
  });

  const boxInst = boxInstances(BAR_BOXES);
  const boxBuf = device.createBuffer({
    size: boxInst.byteLength,
    usage: GPUBufferUsage.VERTEX | GPUBufferUsage.COPY_DST,
  });
  device.queue.writeBuffer(boxBuf, 0, boxInst);
  const boxVertsBuf = device.createBuffer({
    size: BOX_VERTS.byteLength,
    usage: GPUBufferUsage.VERTEX | GPUBufferUsage.COPY_DST,
  });
  device.queue.writeBuffer(boxVertsBuf, 0, BOX_VERTS);

  const boxPipe = device.createRenderPipeline({
    layout: 'auto',
    vertex: {
      module, entryPoint: 'vs_box',
      buffers: [
        {
          arrayStride: 24,
          attributes: [
            { shaderLocation: 0, offset: 0, format: 'float32x3' },
            { shaderLocation: 1, offset: 12, format: 'float32x3' },
          ],
        },
        {
          arrayStride: BOX_STRIDE * 4,
          stepMode: 'instance',
          attributes: [
            { shaderLocation: 2, offset: 0, format: 'float32x4' },
            { shaderLocation: 3, offset: 16, format: 'float32x4' },
            { shaderLocation: 4, offset: 32, format: 'float32x4' },
            { shaderLocation: 5, offset: 48, format: 'float32x4' },
            { shaderLocation: 6, offset: 64, format: 'float32x4' },
            { shaderLocation: 7, offset: 80, format: 'float32x4' },
          ],
        },
      ],
    },
    fragment: { module, entryPoint: 'fs_box', targets: [{ format }] },
    primitive: { topology: 'triangle-list', cullMode: 'none' },
  });

  const bindBox = device.createBindGroup({
    layout: boxPipe.getBindGroupLayout(0),
    entries: [{ binding: 0, resource: { buffer: ubo } }],
  });

  // GLB props: loaded once, flattened to one vertex and one index buffer
  let mesh = null;
  let meshPipe = null, meshVB = null, meshIB = null, bindMesh = null;
  try {
    mesh = await loadGLB(new URL('art/bar_counter.glb', document.baseURI).href);
    // the GLB is authored with the floor at y = 0; our world puts it at -1.5
    for (let i = 1; i < mesh.vertices.length; i += 12) mesh.vertices[i] += GRID_Y;
    meshVB = device.createBuffer({
      size: mesh.vertices.byteLength,
      usage: GPUBufferUsage.VERTEX | GPUBufferUsage.COPY_DST,
    });
    device.queue.writeBuffer(meshVB, 0, mesh.vertices);
    meshIB = device.createBuffer({
      size: mesh.indices.byteLength,
      usage: GPUBufferUsage.INDEX | GPUBufferUsage.COPY_DST,
    });
    device.queue.writeBuffer(meshIB, 0, mesh.indices);
    meshPipe = device.createRenderPipeline({
      layout: 'auto',
      vertex: {
        module, entryPoint: 'vs_mesh',
        buffers: [{
          arrayStride: 48,
          attributes: [
            { shaderLocation: 0, offset: 0, format: 'float32x3' },
            { shaderLocation: 1, offset: 12, format: 'float32x3' },
            { shaderLocation: 2, offset: 24, format: 'float32x2' },
            { shaderLocation: 3, offset: 32, format: 'float32' },
            { shaderLocation: 4, offset: 36, format: 'float32x3' },
          ],
        }],
      },
      fragment: { module, entryPoint: 'fs_mesh', targets: [{ format }] },
      primitive: { topology: 'triangle-list', cullMode: 'none' },
    });

    const TEX = 'art/textures/';
    const base = new URL(TEX, document.baseURI).href;
    const albedoArr = await loadTextureArray(device,
      ['wood', 'steel', 'thatch', 'sand'].map((n) => new URL(n + '_albedo_seamless.png', base).href), true);
    const normalArr = await loadTextureArray(device,
      ['wood', 'steel', 'thatch', 'sand'].map((n) => new URL(n + '_albedo_normal.png', base).href), false);
    const roughArr = await loadTextureArray(device,
      ['wood', 'steel', 'thatch', 'sand'].map((n) => new URL(n + '_albedo_rough.png', base).href), false);
    const texSamp = device.createSampler({
      magFilter: 'linear', minFilter: 'linear',
      addressModeU: 'repeat', addressModeV: 'repeat',
    });

    bindMesh = device.createBindGroup({
      layout: meshPipe.getBindGroupLayout(0),
      entries: [
        { binding: 0, resource: { buffer: ubo } },
        { binding: 1, resource: albedoArr.createView({ dimension: '2d-array' }) },
        { binding: 2, resource: normalArr.createView({ dimension: '2d-array' }) },
        { binding: 3, resource: roughArr.createView({ dimension: '2d-array' }) },
        { binding: 4, resource: texSamp },
      ],
    });
  } catch (e) {
    console.warn('GLB ei latautunut:', e.message);
  }

  const inst = instanceData();
  const instBuf = device.createBuffer({
    size: inst.byteLength,
    usage: GPUBufferUsage.VERTEX | GPUBufferUsage.COPY_DST,
  });
  device.queue.writeBuffer(instBuf, 0, inst);

  const quadBuf = device.createBuffer({
    size: QUAD_VERTS.byteLength,
    usage: GPUBufferUsage.VERTEX | GPUBufferUsage.COPY_DST,
  });
  device.queue.writeBuffer(quadBuf, 0, QUAD_VERTS);

  const atlas = buildAtlas();
  const tex = device.createTexture({
    size: [atlas.canvas.width, atlas.canvas.height],
    format: 'rgba8unorm',
    usage: GPUTextureUsage.TEXTURE_BINDING | GPUTextureUsage.COPY_DST |
      GPUTextureUsage.RENDER_ATTACHMENT,
  });
  device.queue.copyExternalImageToTexture(
    { source: atlas.canvas }, { texture: tex }, [atlas.canvas.width, atlas.canvas.height]);

  const sampler = device.createSampler({
    magFilter: 'linear', minFilter: 'linear',
    addressModeU: 'clamp-to-edge', addressModeV: 'clamp-to-edge',
  });

  const quadPipe = device.createRenderPipeline({
    layout: 'auto',
    vertex: {
      module, entryPoint: 'vs_quad',
      buffers: [
        {
          arrayStride: 16,
          attributes: [
            { shaderLocation: 0, offset: 0, format: 'float32x2' },
            { shaderLocation: 1, offset: 8, format: 'float32x2' },
          ],
        },
        {
          arrayStride: INSTANCE_STRIDE * 4,
          stepMode: 'instance',
          attributes: [
            { shaderLocation: 2, offset: 0, format: 'float32x4' },
            { shaderLocation: 3, offset: 16, format: 'float32x4' },
            { shaderLocation: 4, offset: 32, format: 'float32x4' },
            { shaderLocation: 5, offset: 48, format: 'float32x4' },
            { shaderLocation: 6, offset: 64, format: 'float32x2' },
          ],
        },
      ],
    },
    fragment: { module, entryPoint: 'fs_quad', targets: [{ format }] },
    primitive: { topology: 'triangle-list', cullMode: 'none' },
  });

  const bindSky = device.createBindGroup({
    layout: skyPipe.getBindGroupLayout(0),
    entries: [{ binding: 0, resource: { buffer: ubo } }],
  });
  const bindGround = device.createBindGroup({
    layout: groundPipe.getBindGroupLayout(0),
    entries: [{ binding: 0, resource: { buffer: ubo } }],
  });
  const bindLines = device.createBindGroup({
    layout: linePipe.getBindGroupLayout(0),
    entries: [{ binding: 0, resource: { buffer: ubo } }],
  });
  const bindQuads = device.createBindGroup({
    layout: quadPipe.getBindGroupLayout(0),
    entries: [
      { binding: 0, resource: { buffer: ubo } },
      { binding: 1, resource: tex.createView() },
      { binding: 2, resource: sampler },
    ],
  });

  let configured = false;

  function render(cam, toeIn, width, height, split, theme) {
    if (canvas.width !== width || canvas.height !== height) {
      canvas.width = width;
      canvas.height = height;
      configured = false;
    }
    if (!configured) {
      context.configure({ device, format, alphaMode: 'opaque' });
      configured = true;
    }

    const hfov = 40 * Math.PI / 180;
    const vw = split ? width / 2 : width;
    const aspect = vw / height;
    const vfov = 2 * Math.atan(Math.tan(hfov / 2) / aspect);
    const proj = mat4.perspective(vfov, aspect, 0.1, 160);

    const enc = device.createCommandEncoder();
    const target = context.getCurrentTexture().createView();

    for (let e = 0; e < (split ? 2 : 1); e++) {
      const sign = split ? (e === 0 ? -1 : 1) : 0;
      const eye = { yaw: cam.yaw + sign * toeIn, pitch: cam.pitch, roll: cam.roll, pos: cam.pos };
      const view = mat4.view(eye);
      const vp = mat4.mul(proj, view);
      const basis = mat4.basis(eye);

      const u = new Float32Array(uboFloats);
      u.set(vp, 0);
      u.set([...basis.right, 0], 16);
      u.set([...basis.up, 0], 20);
      u.set([...basis.fwd, 0], 24);
      u.set([...theme.skyTop, 1], 28);
      u.set([...theme.skyHorizon, 1], 32);
      u.set([theme.ground[0], theme.ground[1], theme.ground[2], theme.gridScale ?? 1], 36);
      u.set([...theme.sunDir, theme.sunPower], 40);
      u.set([Math.tan(hfov / 2), Math.tan(vfov / 2), vw, height], 44);
      device.queue.writeBuffer(ubo, 0, u);

      const pass = enc.beginRenderPass({
        colorAttachments: [{
          view: target,
          clearValue: { r: 0.02, g: 0.03, b: 0.05, a: 1 },
          loadOp: e === 0 ? 'clear' : 'load',
          storeOp: 'store',
        }],
      });
      pass.setViewport(e * vw, 0, vw, height, 0, 1);

      pass.setPipeline(skyPipe);
      pass.setBindGroup(0, bindSky);
      pass.draw(3);

      pass.setPipeline(groundPipe);
      pass.setBindGroup(0, bindGround);
      pass.setVertexBuffer(0, groundBuf);
      pass.draw(6);

      pass.setPipeline(linePipe);
      pass.setBindGroup(0, bindLines);
      pass.setVertexBuffer(0, lineBuf);
      pass.draw(LINE_VERTS.length / 7);

      pass.setPipeline(boxPipe);
      pass.setBindGroup(0, bindBox);
      pass.setVertexBuffer(0, boxVertsBuf);
      pass.setVertexBuffer(1, boxBuf);
      pass.draw(BOX_VERTS.length / 6, BAR_BOXES.length);

      if (meshPipe) {
        pass.setPipeline(meshPipe);
        pass.setBindGroup(0, bindMesh);
        pass.setVertexBuffer(0, meshVB);
        pass.setIndexBuffer(meshIB, 'uint32');
        for (const d of mesh.draws) pass.drawIndexed(d.count, 1, d.first);
      }

      if (SHOW_PANELS) {
        pass.setPipeline(quadPipe);
        pass.setBindGroup(0, bindQuads);
        pass.setVertexBuffer(0, quadBuf);
        pass.setVertexBuffer(1, instBuf);
        pass.draw(6, LABELS.length);
      }

      pass.end();
    }
    device.queue.submit([enc.finish()]);
  }

  return { render, device, bbox: mesh ? mesh.bbox : null, draws: mesh ? mesh.draws.length : 0 };
}