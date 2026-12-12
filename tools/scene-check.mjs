#!/usr/bin/env node
/*
 * Projects scenes with the browser module, so the Java projector and the client projector can be
 * compared on identical input. Reads {"cases":[{model,width,height}]} on stdin, writes
 * {"results":[[{kind,points}]...]} on stdout. One process for every case: the comparison must be
 * about maths, not about how fast a test can spawn node.
 */
import { drawList } from "../app/src/main/resources/static/scene-view.js";

let input = "";
process.stdin.setEncoding("utf8");
process.stdin.on("data", (chunk) => { input += chunk; });
process.stdin.on("end", () => {
  const { cases } = JSON.parse(input);
  const results = cases.map(({ model, width, height }) =>
    drawList(model, width, height).map((item) => ({
      kind: item.kind,
      points: item.points.map((p) => [p.x, p.y]),
    })),
  );
  process.stdout.write(JSON.stringify({ results }));
});
