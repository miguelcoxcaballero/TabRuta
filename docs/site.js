"use strict";

const tabs = Array.from(document.querySelectorAll('[role="tab"]'));
const switchTo = (target, focus) => {
  for (const tab of tabs) {
    const current = tab === target;
    tab.setAttribute("aria-selected", String(current));
    tab.tabIndex = current ? 0 : -1;
    const panel = document.getElementById(tab.getAttribute("aria-controls"));
    panel.hidden = !current;
    panel.tabIndex = 0;
  }
  if (focus) target.focus();
};

for (const tab of tabs) {
  tab.addEventListener("click", () => switchTo(tab, false));
  tab.addEventListener("keydown", (event) => {
    const index = tabs.indexOf(tab);
    const targets = {
      ArrowRight: (index + 1) % tabs.length,
      ArrowLeft: (index + tabs.length - 1) % tabs.length,
      Home: 0,
      End: tabs.length - 1,
    };
    if (Object.hasOwn(targets, event.key)) {
      event.preventDefault();
      switchTo(tabs[targets[event.key]], true);
    }
  });
}
document.querySelector('[role="tablist"]').hidden = false;
document.querySelectorAll(".fallback").forEach((el) => { el.hidden = true; });
switchTo(tabs[location.hash === "#aire" ? 1 : 0], false);

for (const id of ["alternativa", "ejecucion"]) {
  const open = () => { document.getElementById(id).open = true; };
  document.querySelector('a[href="#' + id + '"]').addEventListener("click", open);
  if (location.hash === "#" + id) open();
}
window.addEventListener("hashchange", () => {
  if (["#alternativa", "#ejecucion"].includes(location.hash)) {
    document.getElementById(location.hash.slice(1)).open = true;
  }
  if (["#aire", "#cable"].includes(location.hash)) switchTo(tabs[location.hash === "#aire" ? 1 : 0], false);
});

const digest = document.getElementById("digest");
const copy = document.getElementById("copy");
if (navigator.clipboard?.writeText && digest.textContent.length === 64) {
  copy.hidden = false;
  copy.setAttribute("aria-live", "polite");
  copy.addEventListener("click", async () => {
    try {
      await navigator.clipboard.writeText(digest.textContent);
      copy.textContent = "Huella copiada";
    } catch {
      const selection = window.getSelection();
      selection.selectAllChildren(digest);
      copy.textContent = "Copia el texto seleccionado";
    }
  });
}

const links = [...document.querySelectorAll("nav a")];
const sections = links.map(a => document.querySelector(a.hash));
function highlight() {
  let index = 0;
  if (location.hash === "#preguntas" || location.hash === "#alternativa") index = 2;
  else if (sections[1].getBoundingClientRect().top < 180) index = 1;
  if (sections[2].getBoundingClientRect().top < 106 && sections[2].getBoundingClientRect().left < 100) index = 2;
  if (window.scrollY < 70) index = 0;
  links.forEach((link, i) => {
    if (i === index) link.setAttribute("aria-current", "location");
    else link.removeAttribute("aria-current");
  });
}
window.addEventListener("scroll", highlight, {passive: true});
window.addEventListener("hashchange", highlight);
highlight();

const gallery = document.getElementById("gallery");
const captures = Array.from(gallery.querySelectorAll("a"));
const controls = document.querySelector(".rail");
const back = controls.querySelector(".prev");
const next = controls.querySelector(".next");
function refreshArrows() {
  back.hidden = gallery.scrollLeft <= 5;
  next.hidden = gallery.scrollLeft >= gallery.scrollWidth - gallery.clientWidth - 5;
}
function advance(amount) {
  const pitch = captures[1].parentElement.offsetLeft - captures[0].parentElement.offsetLeft;
  gallery.scrollBy({left: pitch * amount});
}
back.addEventListener("click", () => advance(-1));
next.addEventListener("click", () => advance(1));
gallery.addEventListener("scroll", refreshArrows, {passive: true});
window.addEventListener("resize", refreshArrows);
refreshArrows();

const viewer = document.getElementById("viewer");
const photo = document.getElementById("large");
const title = document.getElementById("image-title");
const counter = document.getElementById("counter");
let seen = 0;
function select(index) {
  seen = (index + captures.length) % captures.length;
  const shot = captures[seen];
  photo.src = shot.href;
  photo.alt = shot.querySelector("img").alt;
  title.textContent = shot.dataset.title;
  counter.textContent = (seen + 1) + " de " + captures.length;
}
if (typeof viewer.showModal === "function") {
  captures.forEach((shot, i) => {
    shot.addEventListener("click", event => {
      if (event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
      event.preventDefault();
      select(i);
      viewer.showModal();
    });
  });
  viewer.querySelector(".dismiss").addEventListener("click", () => viewer.close());
  viewer.querySelector(".prev").addEventListener("click", () => select(seen - 1));
  viewer.querySelector(".next").addEventListener("click", () => select(seen + 1));
  viewer.addEventListener("click", event => { if (event.target === viewer) viewer.close(); });
  viewer.addEventListener("keydown", event => {
    if (event.key === "ArrowRight") select(seen + 1);
    if (event.key === "ArrowLeft") select(seen - 1);
  });
  let touch = null;
  photo.addEventListener("touchstart", event => { touch = event.touches.length === 1 ? event.touches[0] : null; }, {passive: true});
  photo.addEventListener("touchend", event => {
    if (!touch || event.touches.length !== 0) return;
    const dx = event.changedTouches[0].clientX - touch.clientX;
    const dy = event.changedTouches[0].clientY - touch.clientY;
    if (Math.abs(dx) >= 45 && Math.abs(dx) > Math.abs(dy) * 1.4) select(seen + (dx > 0 ? -1 : 1));
    touch = null;
  }, {passive: true});
}
