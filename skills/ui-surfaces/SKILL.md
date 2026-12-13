---
name: ui-surfaces
description: Use when rendering a surface, adding a component, or judging a layout in agentic-os.
tags: [ui, surface, components, lua]
---

# Surfaces: JSON in, HTML out

## Shape

```json
{"schemaVersion":"1.0","surfaceId":"main","root":"root",
 "components":{"root":{"id":"root","type":"Stack","props":{"gap":"md"},"children":["c1"]}}}
```

Children are ids, not nesting. `UiValidator` rejects unknown types, props that break the component's JSON
Schema, too many children, and broken references — the same gate for the JSON door and the Lua door.

## Order of work

1. `ui.render` (or `graph.write` + `ui.template`) — draw.
2. `ui.judge` — read the tree back as numbers: orphans, dangling children, depth > 6, fan-out > 12, text >
   1200, repeated blocks. Fix what it names before writing prose.
3. Rendered checks (`tools/layout-check.mjs`, `tools/mobile-check.mjs`) measure boxes, margins and tap
   targets in a real browser. Column alignment is measured, never eyeballed: `maxColumnDrift` must be 0.

## Adding a component

Registry entry (`ComponentType.leaf/container` with a JSON Schema) + `UiRenderer` case + CSS + a test that
proves valid props render and invalid props are refused. No component without a renderer case, and none
without a test.

## Lua door

LuaJ, `os/io/luajava/package/require/load*/debug` are nil, step budget 200 000. The module returns
`build(ctx) -> {root, components}`. It validates like any surface; it never gets its own validator.

## Limits that shape the loop

`maxTurns` 14; render closes the tool list (`toolsClosed`) so the next word is prose; repair budget 4 for
schema errors, each message carrying the broken rule, the schema, one valid example and the attempt count.

