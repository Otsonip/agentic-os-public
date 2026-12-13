// Orientation filter: quaternion integration + gravity feedback (Mahony-style).
// No Euler decomposition in the loop, so looking straight up or down cannot
// leak rotation into the wrong axis — the failure mode of the rate-splitting
// approach. Yaw stays free (no absolute heading); pitch/roll are pulled to
// gravity continuously.

const EPS = 1e-9;

export function qMul(a, b) {
  return [
    a[0] * b[0] - a[1] * b[1] - a[2] * b[2] - a[3] * b[3],
    a[0] * b[1] + a[1] * b[0] + a[2] * b[3] - a[3] * b[2],
    a[0] * b[2] - a[1] * b[3] + a[2] * b[0] + a[3] * b[1],
    a[0] * b[3] + a[1] * b[2] - a[2] * b[1] + a[3] * b[0],
  ];
}

export const qConj = (q) => [q[0], -q[1], -q[2], -q[3]];

export function qNorm(q) {
  const n = Math.hypot(q[0], q[1], q[2], q[3]) || 1;
  return [q[0] / n, q[1] / n, q[2] / n, q[3] / n];
}

// rotate vector v by quaternion q (device -> world)
export function qRot(q, v) {
  const [w, x, y, z] = q;
  const [vx, vy, vz] = v;
  const tx = 2 * (y * vz - z * vy);
  const ty = 2 * (z * vx - x * vz);
  const tz = 2 * (x * vy - y * vx);
  return [
    vx + w * tx + (y * tz - z * ty),
    vy + w * ty + (z * tx - x * tz),
    vz + w * tz + (x * ty - y * tx),
  ];
}

// rotation matrix (row-major 3x3) of a quaternion
export function qMatrix(q) {
  const [w, x, y, z] = q;
  return [
    [1 - 2 * (y * y + z * z), 2 * (x * y - w * z), 2 * (x * z + w * y)],
    [2 * (x * y + w * z), 1 - 2 * (x * x + z * z), 2 * (y * z - w * x)],
    [2 * (x * z - w * y), 2 * (y * z + w * x), 1 - 2 * (x * x + y * y)],
  ];
}

// shortest-arc rotation that maps unit vector a onto unit vector b
function qBetween(a, b) {
  const d = a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
  if (d > 1 - 1e-7) return [1, 0, 0, 0];
  if (d < -1 + 1e-7) {
    // 180 degrees: any perpendicular axis
    let axis = Math.abs(a[0]) < 0.9 ? [1, 0, 0] : [0, 1, 0];
    const cx = [a[1] * axis[2] - a[2] * axis[1], a[2] * axis[0] - a[0] * axis[2],
      a[0] * axis[1] - a[1] * axis[0]];
    const n = Math.hypot(cx[0], cx[1], cx[2]) || 1;
    return [0, cx[0] / n, cx[1] / n, cx[2] / n];
  }
  const c = [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]];
  return qNorm([1 + d, c[0], c[1], c[2]]);
}

export function createFilter(opts = {}) {
  const kp = opts.kp ?? 1.6;        // gravity feedback gain (1/s)
  const ki = opts.ki ?? 0.02;       // integral (bias tracking)
  const worldUp = [0, 1, 0];

  let q = [1, 0, 0, 0];             // device -> world
  let qRef = [1, 0, 0, 0];          // orientation when the user pressed C
  let integral = [0, 0, 0];
  let ready = false;

  // initialise from gravity: world up is +Y, yaw arbitrary (reference pose)
  function reset(accel) {
    const n = Math.hypot(accel[0], accel[1], accel[2]);
    if (n < 1e-3) return false;
    const a = [accel[0] / n, accel[1] / n, accel[2] / n];
    q = qBetween(a, worldUp);
    qRef = q.slice();
    integral = [0, 0, 0];
    ready = true;
    return true;
  }

  function update(gyroDeg, accel, dt) {
    if (!ready) reset(accel);
    if (!ready || !(dt > 0) || dt > 0.25) return;

    const w = [
      gyroDeg[0] * Math.PI / 180,
      gyroDeg[1] * Math.PI / 180,
      gyroDeg[2] * Math.PI / 180,
    ];

    const an = Math.hypot(accel[0], accel[1], accel[2]);
    const trustAccel = an > 5 && an < 12;

    if (trustAccel) {
      const a = [accel[0] / an, accel[1] / an, accel[2] / an];
      const up = qRot(qConj(q), worldUp);          // world up expressed in the device frame
      // error = a x up
      const e = [
        a[1] * up[2] - a[2] * up[1],
        a[2] * up[0] - a[0] * up[2],
        a[0] * up[1] - a[1] * up[0],
      ];
      for (let i = 0; i < 3; i++) {
        integral[i] += e[i] * dt;
        w[i] += kp * e[i] + ki * integral[i];
      }
    }

    // q' = 0.5 * q (x) (0, w)
    const dq = qMul(q, [0, w[0], w[1], w[2]]);
    q = qNorm([
      q[0] + 0.5 * dq[0] * dt,
      q[1] + 0.5 * dq[1] * dt,
      q[2] + 0.5 * dq[2] * dt,
      q[3] + 0.5 * dq[3] * dt,
    ]);
  }

  // yaw/pitch/roll in the renderer's convention: R = Rz(roll) Rx(pitch) Ry(yaw)
  function euler() {
    const p = qMul(q, qConj(qRef));            // rotation since reference
    const m = qMatrix(p);
    const bend = Math.max(-1, Math.min(1, m[2][1]));
    const pitch = Math.asin(bend);
    const cp = Math.cos(pitch) || EPS;
    const yaw = Math.atan2(-m[2][0] / cp, m[2][2] / cp);
    const roll = Math.atan2(-m[0][1] / cp, m[1][1] / cp);
    const deg = 180 / Math.PI;
    return { yaw: yaw * deg, pitch: pitch * deg, roll: roll * deg };
  }

  function setReference() { qRef = q.slice(); }

  return {
    reset,
    update,
    euler,
    setReference,
    get quaternion() { return q.slice(); },
    get ready() { return ready; },
  };
}