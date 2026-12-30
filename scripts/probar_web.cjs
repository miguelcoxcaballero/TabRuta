/** Prueba la web real en Chromium. El pequeño servidor local solo sirve docs/. */
"use strict";

const assert = require("node:assert/strict");
const http = require("node:http");
const fs = require("node:fs/promises");
const path = require("node:path");
const { chromium } = require("playwright");

const root = path.join(__dirname, "..", "docs");
const resources = new Map([
  ["/", ["index.html", "text/html; charset=utf-8"]],
  ["/styles.css", ["styles.css", "text/css"]],
  ["/site.js", ["site.js", "application/javascript"]],
  ["/assets/icon.svg", ["assets/icon.svg", "image/svg+xml"]],
  ...["inicio", "moviles", "pantalla", "audio", "energia", "ejecucion", "ayuda", "noche"].map(id =>
    ["/assets/" + id + ".webp", ["assets/" + id + ".webp", "image/webp"]]),
  ["/assets/google-sans.woff2", ["assets/google-sans.woff2", "font/woff2"]],
]);
const server = http.createServer(async (req, res) => {
  const resource = resources.get(req.url);
  if (!resource) return res.writeHead(404).end();
  try {
    const data = await fs.readFile(path.join(root, resource[0]));
    res.writeHead(200, { "Content-Type": resource[1] }).end(data);
  } catch {
    res.writeHead(404).end();
  }
});

const errors = [];
async function check(browser, url, width) {
  const page = await browser.newPage({
    viewport: { width, height: width < 580 ? 844 : 920 },
    colorScheme: [390, 1280].includes(width) ? "dark" : "light",
    reducedMotion: "reduce",
    permissions: ["clipboard-read", "clipboard-write"],
  });
  page.on("pageerror", e => errors.push(e.message));
  page.on("response", r => { if (!r.ok()) errors.push(r.url()); });
  try {
    await page.goto(url);
    await page.evaluate(async () => {
      await document.fonts.ready;
      await Promise.all(Array.from(document.images, img => { img.loading = "eager"; return img.decode(); }));
    });
    assert.deepEqual(await page.evaluate(() => ({
      width: document.documentElement.scrollWidth,
      images: Array.from(document.images).every(img => img.naturalWidth && img.hasAttribute("alt")),
      anchors: Array.from(document.links).filter(a => a.hash && a.pathname === location.pathname
        && !document.getElementById(a.hash.slice(1))).map(a => a.href),
      ids: document.querySelectorAll("[id]").length === new Set(
        Array.from(document.querySelectorAll("[id]"), n => n.id)
      ).size,
    })), {width, images: true, anchors: [], ids: true});
    assert.equal(await page.locator("#apk").getAttribute("href"),
      "https://github.com/miguelcoxcaballero/TabRuta/releases/download/v1.1.9/TabRuta-1.1.9.apk");
    assert.equal(await page.locator(".specs dd").first().textContent(), "1.1.9");
    assert.equal(await page.locator(".capture[data-title='Energía'] img").count(), 1);
    assert.match(await page.locator("#energia").textContent(), /Conectar al cargar/);
    assert.match(await page.locator("#energia").textContent(), /Tras 3 segundos sin corriente/);
    assert.match(await page.locator("#energia").textContent(), /círculo sobre fondo negro.*primera imagen.*Toca la pantalla.*sin interrumpir la conexión/);
    assert.equal(await page.locator(".specs dd").nth(2).textContent(), "Android 10+");
    assert.match(await page.locator("#size").textContent(), /^\d+,\d MB$/);
    assert(await page.locator("nav a[href='#guia']").isVisible());
    assert.equal(await page.locator(".capture img").count(), 8);
    assert(await page.locator(".capture img").evaluateAll(images =>
      images.every(i => i.naturalWidth === 2560 && i.naturalHeight === 1600 && i.alt.length > 0)));
    assert.equal(await page.evaluate(() => getComputedStyle(document.documentElement).backgroundColor),
      [390, 1280].includes(width) ? "rgb(19, 19, 20)" : "rgb(255, 255, 255)");
    assert(!await page.locator(".rail .prev").isVisible());
    await page.locator(".rail .next").click();
    await page.locator(".rail .prev").waitFor({ state: "visible", timeout: 5000 });
    await page.locator(".rail .prev").click();
    await page.locator(".rail .prev").waitFor({ state: "hidden", timeout: 5000 });
    await page.locator(".capture").first().click();
    assert(await page.locator("#viewer[open]").isVisible());
    assert.equal(await page.locator("#image-title").textContent(), "Conexión");
    await page.keyboard.press("ArrowRight");
    assert.equal(await page.locator("#image-title").textContent(), "Sin cables");
    await page.keyboard.press("ArrowRight");
    assert.equal(await page.locator("#image-title").textContent(), "Pantalla");
    await page.keyboard.press("ArrowRight");
    await page.keyboard.press("ArrowRight");
    assert.equal(await page.locator("#image-title").textContent(), "Energía");
    await page.keyboard.press("ArrowRight");
    assert.equal(await page.locator("#image-title").textContent(), "Esta tablet");
    await page.keyboard.press("ArrowLeft");
    await page.keyboard.press("ArrowLeft");
    await page.keyboard.press("ArrowLeft");
    await page.locator("#viewer .prev").click();
    await page.locator("#viewer .prev").click();
    await page.keyboard.press("ArrowLeft");
    assert.equal(await page.locator("#image-title").textContent(), "Tema oscuro");
    await page.keyboard.press("Escape");
    assert(!await page.locator("#viewer").isVisible());
    assert(await page.locator(".capture").first().evaluate(element => document.activeElement === element));
    assert(await page.locator("#cable").isVisible());
    await page.locator("#tab-wifi").click();
    assert(await page.locator("#aire").isVisible());
    assert(!await page.locator("#cable").isVisible());
    await page.keyboard.press("ArrowRight");
    assert(await page.locator("#cable").isVisible());
    await page.keyboard.press("End");
    assert(await page.locator("#aire").isVisible());
    await page.locator('a[href="#ejecucion"]').click();
    assert(await page.locator("#ejecucion[open]").isVisible());
    assert.match(await page.locator("#ejecucion").textContent(), /Conexión → Esta tablet.*Descargar última versión.*Importar paquete.*Servidor automático.*Accesibilidad.*Iniciar servidor de la unidad principal.*Conectar en esta tablet.*Usar mi móvil/s);
    assert.match(await page.locator("details").filter({ hasText: "Quitar bordes negros" }).textContent(), /30 segundos.*720p.*1440p.*Automática.*cuatro lados.*zoom suave.*Diagnóstico y permisos/s);
    await page.locator('a[href="#alternativa"]').click();
    assert(await page.locator("#alternativa[open]").isVisible());
    await page.locator("summary").first().click();
    const digest = await page.locator("#digest").textContent();
    assert.match(digest, /^[0-9a-f]{64}$/);
    await page.locator("#copy").click();
    await page.getByText("Huella copiada", {exact: true}).waitFor();
    assert.equal(await page.evaluate(() => navigator.clipboard.readText()), digest);
    assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), width);
    console.log("Ancho comprobado", width);
  } finally {
    await page.close();
  }
}

async function main() {
  await new Promise(resolve => server.listen(0, "127.0.0.1", resolve));
  const url = "http://127.0.0.1:" + server.address().port + "/";
  const browser = await chromium.launch({executablePath: process.env.CHROME_BIN || undefined});
  try {
    for (const width of [320, 390, 480, 768, 821, 1024, 1280, 1440, 1920]) {
      await check(browser, url, width);
    }
    const page = await browser.newPage({ javaScriptEnabled: false, viewport: { width: 375, height: 720 } });
    await page.goto(url);
    assert(await page.locator("#aire").isVisible() && await page.locator("#cable").isVisible());
    assert(!await page.locator('[role="tablist"]').isVisible());
    await page.close();
    assert.deepEqual(errors, []);
    console.log("Web validada con JavaScript y sin él.");
  } finally {
    await browser.close();
  }
}
main().catch(error => {
  console.error(error);
  process.exitCode = 1;
}).finally(() => server.close());
