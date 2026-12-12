// Acceptance checks are restricted to the disposable H2 fixture.
const { chromium } = require("playwright");
const assert = require("node:assert/strict");
const { Client, base, access, delay } = require("./verify.cjs");
async function main() {
  assert.ok(Number(new URL(base).port) === 16864);
  const client = new Client();
  await client.login(access.user, access.password);
  const app = (await client.api("/applications")).find(
    (r) => r.path === "/fixture",
  );
  const source = (await client.api("/datasources")).find(
    (s) => s.name === "jdbc/JerryDemo",
  );
  const browser = await chromium.launch({
    headless: true,
    executablePath: process.env.JERRY_TEST_CHROMIUM,
  });
  try {
    const context = await browser.newContext({
      locale: "de-DE",
      viewport: { width: 1440, height: 940 },
    });
    await context.addCookies(
      [...client.cookies].map(([name, value]) => ({ name, value, url: base })),
    );
    const page = await context.newPage(),
      errors = [],
      requests = [],
      overflow = [];
    page.on("pageerror", (e) => errors.push(e.message));
    page.on("request", (r) => requests.push(r.url()));
    page.setDefaultTimeout(11000);
    const goto = async (route) => {
      await page.goto(base + "/jerry/#" + route);
      await page.locator(".page-title h1").first().waitFor();
    };
    await goto("dashboard");
    await page.locator(".stats-grid").first().waitFor();
    assert.equal(
      requests.some((r) => /\/(editor|formatter|SqlWorkspace)-/.test(r)),
      false,
    );
    await goto("timeline?app=" + app.id);
    await page.locator(".incident-tools select").first().waitFor();
    assert.equal(
      await page.locator(".incident-tools select").first().inputValue(),
      app.id,
    );
    await page.waitForFunction(
      () =>
        JSON.parse(
          document.querySelector(".incident-preview")?.textContent || "{}",
        ).samples?.length > 0,
    );
    await page.locator("summary").first().click();
    const report = JSON.parse(
      await page.locator(".incident-preview").first().innerText(),
    );
    assert.ok(report.samples.length);
    assert.ok(!JSON.stringify(report).includes("SELECT "));
    await goto("logs?from=" + report.from + "&to=" + report.to);
    const date = page.locator("input[type=datetime-local]").first();
    await date.waitFor();
    assert.ok(await date.inputValue());
    console.log("PASS lazy editor, incident report, log time window");
    await goto("system");
    const inventory = page
      .locator("section.panel")
      .filter({ hasText: "Upgrade-Vergleich" })
      .last();
    await inventory
      .getByRole("button", { name: "Öffnen", exact: true })
      .click();
    await inventory.locator("summary").click();
    const local = JSON.parse(
      await inventory.locator(".incident-preview").innerText(),
    );
    assert.match(local.Tomcat, /8\.5/);
    const uploaded = [];
    page.on("request", (r) => {
      if (r.postData()?.includes("test-comparison")) uploaded.push(r.url());
    });
    await inventory
      .locator("input[type=file]")
      .setInputFiles({
        name: "inventory.json",
        mimeType: "application/json",
        buffer: Buffer.from(
          JSON.stringify({ ...local, Java: "test-comparison" }),
        ),
      });
    await inventory.getByText("test-comparison", { exact: true }).waitFor();
    assert.equal(await inventory.locator("tbody tr").count(), 1);
    assert.deepEqual(uploaded, []);
    await goto("datasources");
    await page.getByText("jdbc/JerrySingle", { exact: true }).first().waitFor();
    const declarations = page.locator("tbody tr");
    assert.equal(await declarations.count(), 3);
    await page.locator(".panel-actions input[type=checkbox]").first().check();
    assert.equal(await declarations.count(), 2);
    console.log("PASS local inventory comparison and ResourceLink grouping");
    const sql = "sql?source=" + source.id;
    await goto(sql);
    const editor = page.locator(".cm-content").first();
    await editor.waitFor();
    async function execute(text) {
      await editor.click();
      await page.keyboard.press("Escape");
      await page.keyboard.press("Control+A");
      await page.keyboard.insertText(text);
      await page.keyboard.press("Control+Home");
      const sent = page.waitForRequest((r) => r.url().endsWith("/execute"));
      await page.keyboard.press("Control+Enter");
      return (await sent).postDataJSON();
    }
    const sent = await execute("SELECT 'DELIMITER'; SELECT 2;");
    assert.equal(sent.single, true);
    assert.ok(!sent.sql.includes("SELECT 2"));
    const range = page.locator(".result-footer div span").first();
    await range.waitFor();
    await execute("SELECT X,REPEAT('a',32000) FROM SYSTEM_RANGE(1,270);");
    await page.waitForFunction(() =>
      document
        .querySelector(".result-footer span")
        ?.textContent.includes("270"),
    );
    await page.getByLabel("Weitere Ergebnisse").first().click();
    const next = page.getByLabel("Weitere Ergebnisse").first();
    await page.waitForFunction(
      () =>
        document
          .querySelector(".result-footer div span")
          ?.innerText.split("–")[0] !== "1",
    );
    const second = await range.innerText();
    await next.click();
    await page.waitForFunction(() =>
      document
        .querySelector(".result-footer div span")
        ?.innerText.endsWith("270"),
    );
    await page.getByLabel("Vorherige Ergebnisse").first().click();
    await page.waitForFunction(
      (s) => document.querySelector(".result-footer div span")?.innerText === s,
      second,
    );
    const sessions = await client.api("/sql");
    assert.equal(sessions.length, 1);
    await client.api("/sql/" + sessions[0].id, { method: "DELETE", json: {} });
    await page
      .locator(".sql-warning")
      .filter({ hasText: "Sitzung abgelaufen" })
      .first()
      .waitFor();
    await page.getByLabel("SQL-Tab schließen").click();
    await goto("datasources");
    await goto(sql);
    await editor.waitFor();
    assert.equal((await client.api("/sql")).length, 1);
    await page.getByLabel("SQL-Tab schließen").click();
    console.log(
      "PASS single-statement shortcut, wide result paging, expiry and reopening",
    );
    let pending = 0,
      peak = 0;
    await page.route("**/api/threads*", async (r) => {
      peak = Math.max(peak, ++pending);
      await delay(5300);
      pending--;
      await r.continue();
    });
    await goto("threads");
    await page.locator("tbody tr").first().waitFor();
    assert.equal(peak, 1);
    await page.unroute("**/api/threads*");
    console.log("PASS slow polling");
    const pages = [
      "dashboard",
      "applications",
      "timeline",
      "memory",
      "processors",
      "connectors",
      "threads",
      "cluster",
      "sql",
      "datasources",
      "logs",
      "certificates",
      "system",
    ];
    for (const lang of ["de", "en", "ar"]) {
      await page.locator(".language-picker select").first().selectOption(lang);
      await page.waitForFunction(
        (l) => document.documentElement.lang === l,
        lang,
      );
      for (const name of pages) {
        await goto(name);
        await delay(130);
        for (const width of [360, 390, 768]) {
          await page.setViewportSize({ width, height: 900 });
          const state = await page.evaluate(() => {
            const w = document.documentElement.clientWidth;
            const excess = document.documentElement.scrollWidth - w;
            const broken = [
              ...document.querySelectorAll(".topbar button,.topbar select"),
            ].some((item) => {
              const rect = item.getBoundingClientRect();
              return rect.left < 0 || rect.right > w + 1;
            });
            return excess > 1 || broken
              ? {
                  excess,
                  broken,
                  items: [...document.querySelectorAll(".content-container *")]
                    .filter(
                      (el) =>
                        el.getBoundingClientRect().right > w + 1 ||
                        el.getBoundingClientRect().left < -1,
                    )
                    .slice(0, 4)
                    .map((el) => el.className?.toString()),
                }
              : null;
          });
          if (state) overflow.push({ lang, name, width, ...state });
        }
      }
    }
    assert.deepEqual(errors, []);
    if (overflow.length) console.log(JSON.stringify(overflow.slice(0, 15)));
    assert.equal(overflow.length, 0);
    console.log("PASS all 13 main views in DE/EN/AR at 360, 390 and 768px");
  } finally {
    await browser.close();
  }
}
main().catch((e) => {
  console.error(e);
  process.exitCode = 1;
});
