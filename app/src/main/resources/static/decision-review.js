/*
 * decision-review.js — moving through a list without a mouse.
 *
 * The queue is the thing a person reviews, so it has to be a listbox: one tab stop, arrow keys
 * inside, and every move announced. The maths is a pure function so it can be tested without a DOM;
 * Enter only dispatches an event — recording a decision stays the model's job, through the tool.
 */

export function nextIndex(count, index, key) {
  if (count <= 0) return -1;
  const current = Math.min(Math.max(index, 0), count - 1);
  switch (key) {
    case "ArrowDown":
    case "j":
      return Math.min(count - 1, current + 1);
    case "ArrowUp":
    case "k":
      return Math.max(0, current - 1);
    case "Home":
      return 0;
    case "End":
      return count - 1;
    default:
      return current;
  }
}

function announce(list, item, position, total) {
  let live = document.getElementById("decision-live");
  if (!live) {
    live = document.createElement("p");
    live.id = "decision-live";
    live.className = "sr-only";
    live.setAttribute("role", "status");
    live.setAttribute("aria-live", "polite");
    list.closest("section")?.appendChild(live) || document.body.appendChild(live);
  }
  live.textContent = `${position}/${total}: ${item.getAttribute("data-label") || item.textContent.trim()}`;
}

function wire(list) {
  const items = [...list.querySelectorAll('[role="option"]')];
  if (items.length === 0) return;
  let index = 0;
  const focus = (next) => {
    index = next;
    items.forEach((item, i) => item.setAttribute("tabindex", i === index ? "0" : "-1"));
    list.setAttribute("aria-activedescendant", items[index].id || "");
    announce(list, items[index], index + 1, items.length);
  };
  focus(0);
  list.addEventListener("keydown", (event) => {
    if (event.key === "Enter" || event.key === " ") {
      const item = items[index];
      list.dispatchEvent(new CustomEvent("hermes:decision-focus", {
        bubbles: true,
        detail: { label: item.getAttribute("data-label"), position: index + 1, total: items.length },
      }));
      event.preventDefault();
      return;
    }
    if (event.key === "Tab") return;
    const next = nextIndex(items.length, index, event.key);
    if (next !== index) {
      focus(next);
      event.preventDefault();
    }
  });
}

export function wireAll(root = document) {
  root.querySelectorAll('ol.rank-list[role="listbox"]').forEach(wire);
}

if (typeof document !== "undefined") {
  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", () => wireAll());
  } else {
    wireAll();
  }
}

/* htmx swaps surfaces in place: a list that arrives later must still work. */
if (typeof document !== "undefined" && document.body) {
  document.body.addEventListener("htmx:afterSwap", () => wireAll());
}
