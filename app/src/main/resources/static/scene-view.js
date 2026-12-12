/*
 * scene-view.js — the client half of "one model, two views".
 *
 * The server stores a Scene.Model as JSON (`/api/scene/{id}`); this module projects it with the
 * same closed-form maths as `core/scene/Projector.java`: orthographic, yaw then pitch, SVG y down,
 * fit-to-bounds with the same padding, painter's sort by depth ascending, culling by the world-space
 * face normal. There is no depth buffer and no accumulation, so the output is deterministic — which
 * is what makes `SceneEquivalenceTest` able to demand less than half a pixel of difference.
 *
 * Loaded as a module in the browser and imported directly by `tools/scene-check.mjs` in tests.
 */

const PAD = 26.0;
const PRISM_SIDES = 10;

const radians = (deg) => (deg * Math.PI) / 180;

const vec = (x, y, z) => ({ x, y, z });
const add = (a, b) => vec(a.x + b.x, a.y + b.y, a.z + b.z);
const sub = (a, b) => vec(a.x - b.x, a.y - b.y, a.z - b.z);
const cross = (a, b) => vec(a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x);
const dot = (a, b) => a.x * b.x + a.y * b.y + a.z * b.z;
const length = (a) => Math.sqrt(dot(a, a));
const normalize = (a) => {
  const l = length(a) || 1;
  return vec(a.x / l, a.y / l, a.z / l);
};

/* ------------------------------------------------------------------ mesh */

/** Local-space vertices that bound a primitive — the same list the Java bounds use. */
export function vertices(node) {
  const g = node.geometry || { type: "Box", w: 1, h: 1, d: 1 };
  switch (g.type) {
    case "Box":
      return boxCorners(g);
    case "Plane": {
      const x = (g.w || 1) / 2;
      const z = (g.d || 1) / 2;
      return [vec(-x, 0, -z), vec(x, 0, -z), vec(x, 0, z), vec(-x, 0, z)];
    }
    case "Cylinder":
      return prismRing(g);
    case "Sphere": {
      const r = g.r || 1;
      return [vec(-r, -r, -r), vec(r, r, r)];
    }
    case "Polyline":
      return (g.points || []).map((p) => vec(p.x, p.y, p.z));
    case "Mesh": {
      const s = g.scale || 1;
      return [vec(-s, -s, -s), vec(s, s, s)];
    }
    default:
      return [];
  }
}

function boxCorners(b) {
  const x = (b.w || 1) / 2;
  const y = (b.h || 1) / 2;
  const z = (b.d || 1) / 2;
  return [
    vec(-x, -y, -z), vec(x, -y, -z), vec(x, y, -z), vec(-x, y, -z),
    vec(-x, -y, z), vec(x, -y, z), vec(x, y, z), vec(-x, y, z),
  ];
}

function prismRing(c) {
  const r = c.r || 1;
  const h = (c.h || 1) / 2;
  const out = [];
  for (let i = 0; i < PRISM_SIDES; i++) {
    const a = (2 * Math.PI * i) / PRISM_SIDES;
    out.push(vec(Math.cos(a) * r, -h, Math.sin(a) * r));
    out.push(vec(Math.cos(a) * r, h, Math.sin(a) * r));
  }
  return out;
}

/* ----------------------------------------------------------------- projector */

export function makeProjector(yawDeg, pitchDeg, scale, offsetX, offsetY) {
  const yaw = radians(yawDeg);
  const pitch = radians(pitchDeg);
  const cosYaw = Math.cos(yaw);
  const sinYaw = Math.sin(yaw);
  const cosPitch = Math.cos(pitch);
  const sinPitch = Math.sin(pitch);
  const toCamera = normalize(vec(sinYaw * cosPitch, sinPitch, cosYaw * cosPitch));

  const projectRaw = (w) => {
    const x1 = w.x * cosYaw - w.z * sinYaw;
    const z1 = w.x * sinYaw + w.z * cosYaw;
    const y2 = w.y * cosPitch - z1 * sinPitch;
    const z2 = w.y * sinPitch + z1 * cosPitch;
    return { x: x1, y: -y2, depth: z2 };
  };

  const world = (node, local) => {
    let p = vec(local.x * (node.scale?.x ?? 1), local.y * (node.scale?.y ?? 1),
      local.z * (node.scale?.z ?? 1));
    p = rotateEuler(p, node.rotation || { x: 0, y: 0, z: 0 });
    return add(p, node.position || { x: 0, y: 0, z: 0 });
  };

  return {
    world,
    projectRaw,
    toCamera,
    scale,
    project: (w) => {
      const raw = projectRaw(w);
      return { x: raw.x * scale + offsetX, y: raw.y * scale + offsetY, depth: raw.depth };
    },
    depthOf: (w) => dot(w, toCamera),
  };
}

function rotateEuler(p, rot) {
  const rx = radians(rot.x || 0);
  const ry = radians(rot.y || 0);
  const rz = radians(rot.z || 0);
  let y = p.y * Math.cos(rx) - p.z * Math.sin(rx);
  let z = p.y * Math.sin(rx) + p.z * Math.cos(rx);
  p = vec(p.x, y, z);
  let x = p.x * Math.cos(ry) + p.z * Math.sin(ry);
  z = -p.x * Math.sin(ry) + p.z * Math.cos(ry);
  p = vec(x, p.y, z);
  x = p.x * Math.cos(rz) - p.y * Math.sin(rz);
  y = p.x * Math.sin(rz) + p.y * Math.cos(rz);
  return vec(x, y, p.z);
}

/** Same fit as Projector.fit: bounds of every vertex, then scale and centre with PAD. */
export function fit(model, width, height) {
  const cam = model.camera || { yaw: 35, pitch: 28, zoom: 1 };
  const raw = makeProjector(cam.yaw ?? 35, cam.pitch ?? 28, 1, 0, 0);
  let minX = Infinity, maxX = -Infinity, minY = Infinity, maxY = -Infinity;
  for (const node of model.nodes || []) {
    for (const local of vertices(node)) {
      const p = raw.projectRaw(raw.world(node, local));
      minX = Math.min(minX, p.x);
      maxX = Math.max(maxX, p.x);
      minY = Math.min(minY, p.y);
      maxY = Math.max(maxY, p.y);
    }
  }
  if (minX > maxX) {
    return makeProjector(cam.yaw ?? 35, cam.pitch ?? 28, 1, width / 2, height / 2);
  }
  const ex = Math.max(1e-6, maxX - minX);
  const ey = Math.max(1e-6, maxY - minY);
  const s = Math.min((width - 2 * PAD) / ex, (height - 2 * PAD) / ey) * (cam.zoom ?? 1);
  const ox = (width - (maxX - minX) * s) / 2.0 - minX * s;
  const oy = (height - (maxY - minY) * s) / 2.0 - minY * s;
  return makeProjector(cam.yaw ?? 35, cam.pitch ?? 28, s, ox, oy);
}

/* ------------------------------------------------------------------ faces */

/** World-space faces for planar primitives; polylines produce none. */
export function faces(node, projector) {
  const color = node.material?.color || "#7b86d6";
  const opacity = node.material?.opacity ?? 1;
  const out = [];
  const emit = (...local) => {
    const pts = local.map((v) => projector.world(node, v));
    const normal = pts.length >= 3
      ? normalize(cross(sub(pts[1], pts[0]), sub(pts[2], pts[0])))
      : vec(0, 1, 0);
    out.push({ points: pts, normal, color, opacity });
  };
  const g = node.geometry || { type: "Box", w: 1, h: 1, d: 1 };
  switch (g.type) {
    case "Box": {
      const x = (g.w || 1) / 2, y = (g.h || 1) / 2, z = (g.d || 1) / 2;
      const v0 = vec(-x, -y, -z), v1 = vec(x, -y, -z), v2 = vec(x, y, -z), v3 = vec(-x, y, -z);
      const v4 = vec(-x, -y, z), v5 = vec(x, -y, z), v6 = vec(x, y, z), v7 = vec(-x, y, z);
      emit(v4, v5, v6, v7);
      emit(v1, v0, v3, v2);
      emit(v5, v1, v2, v6);
      emit(v0, v4, v7, v3);
      emit(v7, v6, v2, v3);
      emit(v0, v1, v5, v4);
      break;
    }
    case "Plane": {
      const x = (g.w || 1) / 2, z = (g.d || 1) / 2;
      emit(vec(-x, 0, z), vec(x, 0, z), vec(x, 0, -z), vec(-x, 0, -z));
      break;
    }
    case "Cylinder": {
      const r = g.r || 1, h = (g.h || 1) / 2;
      const bottom = [], top = [];
      for (let i = 0; i < PRISM_SIDES; i++) {
        const a = (2 * Math.PI * i) / PRISM_SIDES;
        bottom.push(vec(Math.cos(a) * r, -h, Math.sin(a) * r));
        top.push(vec(Math.cos(a) * r, h, Math.sin(a) * r));
      }
      for (let i = 0; i < PRISM_SIDES; i++) {
        const j = (i + 1) % PRISM_SIDES;
        emit(bottom[i], bottom[j], top[j], top[i]);
      }
      emit(...top);
      emit(...bottom.slice().reverse());
      break;
    }
    default:
      break;
  }
  return out;
}

/** World-space polylines, one per Polyline node. */
export function lines(node, projector) {
  if ((node.geometry || {}).type !== "Polyline") return [];
  return [(node.geometry.points || []).map((p) => projector.world(node, vec(p.x, p.y, p.z)))];
}

/**
 * The draw list: back faces culled by the world normal, everything sorted far-to-near.
 * Returned as plain polygons so a test can compare coordinates without a DOM.
 */
export function drawList(model, width, height) {
  const projector = fit(model, width, height);
  const items = [];
  for (const node of model.nodes || []) {
    for (const face of faces(node, projector)) {
      if (dot(face.normal, projector.toCamera) <= 0) continue;
      const pts = face.points.map((w) => projector.project(w));
      const depth = pts.reduce((s, p) => s + p.depth, 0) / Math.max(1, pts.length);
      items.push({ kind: "polygon", points: pts, depth, color: face.color, opacity: face.opacity });
    }
    for (const line of lines(node, projector)) {
      const pts = line.map((w) => projector.project(w));
      const depth = pts.reduce((s, p) => s + p.depth, 0) / Math.max(1, pts.length);
      items.push({ kind: "path", points: pts, depth, color: node.material?.color || "#7b86d6", opacity: 1 });
    }
  }
  items.sort((a, b) => a.depth - b.depth);
  return items;
}

/* ------------------------------------------------------------------ camera */

export const PITCH_MIN = -89;
export const PITCH_MAX = 89;
export const ZOOM_MIN = 0.2;
export const ZOOM_MAX = 6;
const DEG_PER_PX_X = 0.35;
const DEG_PER_PX_Y = 0.25;

const clamp = (v, lo, hi) => Math.min(hi, Math.max(lo, v));
const round = (v) => Math.round(v * 1000) / 1000;

/** yaw lives in (-180, 180]: turning past either end continues the turn, it does not jump. */
export function wrapYaw(deg) {
  let y = ((deg + 180) % 360 + 360) % 360 - 180;
  return y === -180 ? 180 : y;
}

/**
 * The camera after a gesture. Pure, so the interaction is testable without a browser — and so the
 * server never has to be asked: turning the view is a projection change, not a new version.
 */
export function nextCamera(camera, gesture = {}) {
  const yaw = camera?.yaw ?? 35;
  const pitch = camera?.pitch ?? 28;
  const zoom = camera?.zoom ?? 1;
  return {
    yaw: round(wrapYaw(yaw + (gesture.dx || 0) * DEG_PER_PX_X)),
    pitch: round(clamp(pitch - (gesture.dy || 0) * DEG_PER_PX_Y, PITCH_MIN, PITCH_MAX)),
    zoom: round(gesture.wheel ? clamp(zoom * Math.pow(1.0015, -gesture.wheel), ZOOM_MIN, ZOOM_MAX) : zoom),
  };
}

/* ----------------------------------------------------------------- browser */

function svgFor(model, width, height) {
  const items = drawList(model, width, height);
  const parts = items.map((item) => {
    const d = item.points.map((p) => `${p.x.toFixed(2)},${p.y.toFixed(2)}`).join(" ");
    if (item.kind === "path") {
      return `<polyline points="${d}" fill="none" stroke="${item.color}" stroke-width="1.6" opacity="${item.opacity}"/>`;
    }
    return `<polygon points="${d}" fill="${item.color}" opacity="${item.opacity}" stroke="rgba(0,0,0,0.18)"/>`;
  });
  return `<svg viewBox="0 0 ${width} ${height}" width="100%" height="100%" role="img"
    aria-label="${(model.title || "3D").replace(/"/g, "'")}">${parts.join("")}</svg>`;
}

/** Fills every `[data-scene]` mount point on the page with the stored scene. */
export async function mountAll(root = document) {
  const mounts = [...root.querySelectorAll("[data-scene]")];
  await Promise.all(mounts.map(async (el) => {
    const id = el.getAttribute("data-scene");
    try {
      const response = await fetch(`/api/scene/${encodeURIComponent(id)}`);
      if (!response.ok) {
        el.innerHTML = `<div class="scene3d-error">No such scene: ${id} (${response.status})</div>`;
        return;
      }
      const model = await response.json();
      attach(el, model, el.getAttribute("data-eye"));
    } catch (e) {
      el.innerHTML = `<div class="scene3d-error">The scene failed to load: ${e.message}</div>`;
    }
  }));
}

/**
 * Makes a mount point turnable. Dragging changes yaw/pitch, the wheel changes zoom, and every change
 * is a re-projection of the model already in memory — no request, no version, no history entry.
 */
const EYE_DEG = 1.2;

function attach(el, model, eye) {
  const base = model.camera || { yaw: 35, pitch: 28, zoom: 1 };
  // A stereo pair is the same model seen from two camera positions: the eyes are an offset,
  // never a second scene, so switching 2D/3D changes no data.
  const offset = eye === "left" ? EYE_DEG : eye === "right" ? -EYE_DEG : 0;
  let camera = { ...base, yaw: wrapYaw((base.yaw ?? 35) + offset) };
  const render = () => {
    const width = el.clientWidth || 720;
    const height = el.clientHeight || parseInt(el.dataset.height || "420", 10);
    el.innerHTML = svgFor({ ...model, camera }, width, height);
    el.dataset.yaw = String(round(camera.yaw));
    el.dataset.pitch = String(round(camera.pitch));
    el.dataset.zoom = String(round(camera.zoom));
    el.dataset.cameraSource = "client";
  };
  const move = (gesture) => {
    camera = nextCamera(camera, gesture);
    render();
  };

  let dragging = null;
  el.style.touchAction = "none";
  el.style.cursor = "grab";
  el.addEventListener("pointerdown", (e) => {
    dragging = { x: e.clientX, y: e.clientY };
    el.setPointerCapture?.(e.pointerId);
    el.style.cursor = "grabbing";
    e.preventDefault();
  });
  el.addEventListener("pointermove", (e) => {
    if (!dragging) return;
    const dx = e.clientX - dragging.x;
    const dy = e.clientY - dragging.y;
    dragging = { x: e.clientX, y: e.clientY };
    move({ dx, dy });
  });
  const release = () => {
    dragging = null;
    el.style.cursor = "grab";
  };
  el.addEventListener("pointerup", release);
  el.addEventListener("pointercancel", release);
  el.addEventListener("pointerleave", (e) => {
    if (dragging && e.buttons === 0) release();
  });
  el.addEventListener("wheel", (e) => {
    move({ wheel: e.deltaY });
    e.preventDefault();
  }, { passive: false });
  el.addEventListener("dblclick", () => {
    camera = { ...base, yaw: wrapYaw((base.yaw ?? 35) + offset) };
    render();
  });
  // Keyboard is not a nicety: a view you can only turn with a mouse is a view half the users
  // cannot turn at all.
  el.tabIndex = 0;
  el.setAttribute("aria-label", "3D view: the arrow keys orbit, + and − zoom");
  el.addEventListener("keydown", (e) => {
    const step = 40;
    const map = {
      ArrowLeft: { dx: -step }, ArrowRight: { dx: step },
      ArrowUp: { dy: -step }, ArrowDown: { dy: step },
      "+": { wheel: -120 }, "=": { wheel: -120 }, "-": { wheel: 120 },
    };
    const gesture = map[e.key];
    if (!gesture) return;
    move(gesture);
    e.preventDefault();
  });

  el.classList.add("scene3d-interactive");
  render();
}

if (typeof document !== "undefined") {
  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", () => mountAll());
  } else {
    mountAll();
  }
}
