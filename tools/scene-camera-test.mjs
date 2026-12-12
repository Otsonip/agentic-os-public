#!/usr/bin/env node
/*
 * Camera interaction, tested without a browser: `nextCamera` is pure, so drag and wheel can be
 * asserted exactly. Run by SceneCameraInteractionTest through maven.
 */
import assert from "node:assert/strict";
import {
  nextCamera,
  wrapYaw,
  PITCH_MIN,
  PITCH_MAX,
  ZOOM_MIN,
  ZOOM_MAX,
} from "../app/src/main/resources/static/scene-view.js";

let checks = 0;
const check = (name, fn) => {
  try {
    fn();
    checks++;
  } catch (e) {
    console.error("FAIL: " + name + " — " + e.message);
    process.exit(1);
  }
};
const close = (a, b, eps = 1e-9) => assert.ok(Math.abs(a - b) < eps, a + " != " + b);

const base = { yaw: 35, pitch: 28, zoom: 1 };

check("horizontal drag turns the view", () => {
  close(nextCamera(base, { dx: 100 }).yaw, 70);
});
check("vertical drag tilts it and dragging down looks down", () => {
  close(nextCamera(base, { dy: 100 }).pitch, 3);
  close(nextCamera(base, { dy: -100 }).pitch, 53);
});
check("pitch stops at the poles instead of flipping", () => {
  close(nextCamera(base, { dy: 100000 }).pitch, PITCH_MIN);
  close(nextCamera(base, { dy: -100000 }).pitch, PITCH_MAX);
});
check("yaw wraps without jumping", () => {
  close(nextCamera({ ...base, yaw: 170 }, { dx: 100 }).yaw, -155);
  close(wrapYaw(180), 180);
  close(wrapYaw(-180), 180);
});
check("wheel zooms in and out", () => {
  assert.ok(nextCamera(base, { wheel: -100 }).zoom > 1);
  assert.ok(nextCamera(base, { wheel: 100 }).zoom < 1);
});
check("zoom is bounded", () => {
  close(nextCamera(base, { wheel: -100000 }).zoom, ZOOM_MAX);
  close(nextCamera(base, { wheel: 100000 }).zoom, ZOOM_MIN);
});
check("a gesture with no wheel leaves zoom alone", () => {
  close(nextCamera({ ...base, zoom: 2.5 }, { dx: 10 }).zoom, 2.5);
});
check("values stay readable to three decimals", () => {
  const c = nextCamera(base, { dx: 7 });
  assert.equal(c.yaw, Math.round(c.yaw * 1000) / 1000);
});

process.stdout.write(JSON.stringify({ checks }));
