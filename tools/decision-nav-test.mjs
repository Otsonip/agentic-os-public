#!/usr/bin/env node
/* Arrow-key movement through the decision list, tested where the maths lives. */
import assert from "node:assert/strict";
import { nextIndex } from "../app/src/main/resources/static/decision-review.js";

let checks = 0;
const check = (name, fn) => {
  try { fn(); checks++; } catch (e) {
    console.error("FAIL: " + name + " — " + e.message);
    process.exit(1);
  }
};

check("down moves forward", () => assert.equal(nextIndex(10, 3, "ArrowDown"), 4));
check("up moves back", () => assert.equal(nextIndex(10, 3, "ArrowUp"), 2));
check("down stops at the last item", () => assert.equal(nextIndex(10, 9, "ArrowDown"), 9));
check("up stops at the first item", () => assert.equal(nextIndex(10, 0, "ArrowUp"), 0));
check("Home and End jump to the ends", () => {
  assert.equal(nextIndex(10, 5, "Home"), 0);
  assert.equal(nextIndex(10, 5, "End"), 9);
});
check("j and k do the same as the arrows", () => {
  assert.equal(nextIndex(10, 1, "j"), 2);
  assert.equal(nextIndex(10, 1, "k"), 0);
});
check("other keys do not move", () => assert.equal(nextIndex(10, 4, "a"), 4));
check("an empty list has no position", () => assert.equal(nextIndex(0, 0, "ArrowDown"), -1));

process.stdout.write(JSON.stringify({ checks }));
