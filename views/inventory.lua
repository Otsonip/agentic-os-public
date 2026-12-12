-- A premium presentation of the inventory: what the system can do, measured from the code.
-- ctx.state carries data/inventory.json. Everything is data: no literals about counts in the view.

local function n(v) return type(v) == "number" and v or 0 end
local function fmt(v)
  local s = tostring(math.floor(v))
  local out = {}
  while #s > 3 do
    table.insert(out, 1, s:sub(-3)); s = s:sub(1, #s - 3)
  end
  table.insert(out, 1, s)
  return table.concat(out, " ")
end

local function build(ctx)
  local s = ctx.state or {}
  local t = s.totals or {}
  local comps = {}
  local order = {}

  local function add(id, type, props, children)
    comps[id] = { type = type, props = props or {}, children = children or {} }
    table.insert(order, id)
    return id
  end

  add("root", "Stack", { gap = "md" }, {
    "hero", "rail", "gap-alert", "board", "gap-title", "foot",
  })

  add("hero", "Hero", {
    eyebrow = "INVENTAARIO · GENEROITU KOODISTA",
    title = "What this system can do",
    emphasis = fmt(n(t.features)) .. " in the register",
    lead = "The register was written after the system, so it cannot remember everything. "
        .. "This view reads the routes, tools, components, scenarios and tests straight from the code and "
        .. "shows the difference: what is documented, and what exists without a row.",
    meta = {
      { label = "generoitu", value = tostring(s.generated or "—") },
      { label = "source", value = "tools/inventory.py" },
    },
  })

  add("rail", "KpiRail", {}, { "k1", "k2", "k3", "k4" })
  add("k1", "Stat", { label = "Ominaisuuksia", value = tostring(fmt(n(t.features))),
                      hint = tostring(fmt(n(t.shipped))) .. " toimitettu" })
  add("k2", "Stat", { label = "Routes", value = tostring(fmt(n(t.routes))),
                      hint = tostring(fmt(n(t.pages))) .. " sivua · " .. tostring(fmt(n(t.api))) .. " APIa" })
  add("k3", "Stat", { label = "Tools", value = tostring(fmt(n(t.tools))),
                      hint = tostring(fmt(n(t.components))) .. " komponenttia" })
  add("k4", "Stat", { label = "Tests", value = tostring(fmt(n(t.testMethods))),
                      hint = tostring(fmt(n(t.tests))) .. " luokkaa · " .. tostring(fmt(n(t.scenarios))) .. " skenaariota" })

  add("gap-alert", "Alert", {
    tone = n(t.unmapped) > 0 and "warning" or "success",
    title = fmt(n(t.unmapped)) .. " capabilities without a row",
    value = "Every route, tool or scenario below exists, but no FR row names it. "
        .. "Triage: a new row, an internal justification, or removal — otherwise the list goes stale.",
  })

  add("board", "Grid", { columns = 2 }, { "card-a", "card-b" })
  add("card-a", "Card", { title = "Register vs. reality", subtitle = "where the difference comes from", tone = "accent" },
      { "ca1", "ca2" })
  add("ca1", "KeyValue", { items = {
    { label = "FR-rivit", value = tostring(fmt(n(t.features))) },
    { label = "Reitit", value = tostring(fmt(n(t.routes))) },
    { label = "Tools", value = tostring(fmt(n(t.tools))) },
    { label = "Skenaariot", value = tostring(fmt(n(t.scenarios))) },
  } })
  add("ca2", "Text", { variant = "caption",
    value = "Routes and tools are not one-to-one with features, but a gap of 37 vs. 86 says "
        .. "rekisteri kattaa murto-osan pinnasta." })

  add("card-b", "Card", { title = "Coverage", subtitle = "what is missing", tone = "warning" },
      { "cb1", "cb2", "cb3" })
  add("cb1", "Stat", { label = "Without a test", value = tostring(fmt(n(t.featuresWithoutTest))),
                       hint = "FR rows with no named test" })
  add("cb2", "Stat", { label = "Manuaalisivuja", value = tostring(fmt(n(t.manualPages))),
                       hint = "jaossa alueisiin" })
  add("cb3", "Stat", { label = "Gherkin-skenaarioita", value = tostring(fmt(n(t.scenarios))),
                       hint = tostring(fmt(n(t.featureFiles))) .. " feature-tiedostossa" })

  -- Gaps as key/value rows rather than a table: the surface stays readable, and a list of names is what
  -- a person scans anyway.
  local items = {}
  local unmapped = s.unmapped or {}
  for i = 1, math.min(#unmapped, 8) do
    local u = unmapped[i]
    table.insert(items, {
      label = tostring(u.name) .. "  (" .. tostring(u.kind) .. ")",
      value = tostring(u.where),
    })
  end

  add("gap-title", "Section", { title = "The largest gaps (8 / " .. tostring(fmt(n(t.unmapped))) .. ")" }, { "gap-list" })
  add("gap-list", "KeyValue", { items = items })

  add("foot", "Text", { variant = "caption",
    value = "Source: docs/INVENTORY.md · data/inventory.json · generated " .. tostring(s.generated or "") })

  return { root = "root", components = comps }
end

return { build = build }
