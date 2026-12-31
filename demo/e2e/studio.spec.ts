import { expect, test } from "@playwright/test";
import { Studio } from "../src/runtime";

test("inspect the sample stack across workspaces", async ({ page }) => {
  const errors: string[] = [];
  page.on("pageerror", (error) => errors.push(String(error)));
  await page.goto("/?example=pip");
  await page.getByRole("button", { name: "Load sample stack" }).click();
  const tab = (name: string) => page.getByRole("tab", { name, exact: true }).click();
  await expect(page.locator(".layers")).toContainText("Pip workshop");
  for (const name of [
    "Packs",
    "Textures",
    "Entities",
    "MoLang",
    "Particles",
    "Sounds",
    "Environment",
    "JSON UI",
    "Languages",
    "Skins",
    "Conversion",
    "Validation",
  ]) {
    await tab(name);
    const panel = page.locator(".inspector");
    await expect(panel).toBeVisible({ timeout: 5000 });

    await expect(panel).not.toContainText("No matching resources");
    await expect(page.getByRole("alert")).toHaveCount(0, { timeout: 1500 });
    if (name === "Environment") await expect(panel).toContainText("90000 lux");
    if (name === "JSON UI") {
      await page.locator(".list").getByText("studio.welcome").click();
      await expect(panel.locator(".control")).toHaveText("Workshop");
    }
    if (name === "MoLang") {
      await expect(panel.locator("output")).toHaveText(["2.0", "2.0", "2.0"]);
      await panel.getByText("Compare operator precedence").click();
      await expect(panel.locator("output")).toHaveText(["0.0", "0.0", "1.0"]);
    }
    if (name === "Sounds") {
      await panel.getByText("Play weighted sample").click();
      await expect
        .poll(() => panel.locator("audio").evaluate((a: HTMLAudioElement) => a.readyState))
        .toBeGreaterThan(1);
    }
    if (name === "Languages") await expect(panel).toContainText("Good evening, Alex!");
    if (name === "Skins") await expect(panel.locator("canvas")).toBeVisible();
  }
  await page.getByLabel("Pack index target").selectOption("1.17.0");
  await expect(page.locator(".list")).toContainText("requires a newer engine");
  await page.getByLabel("Pack index target").selectOption("1.26.70");
  await tab("Packs");
  await page.getByLabel("Raise Pip workshop.mcpack").click();
  await expect(page.locator(".layers")).toContainText("1 · Night shift");
  await tab("Languages");
  await expect(page.locator(".inspector")).toContainText("Welcome, Alex!");
  await tab("Models");
  await expect(page.getByLabel("Interactive model")).toBeVisible();
  expect(errors).toEqual([]);
});
test("open language and invalid JSON files without geometry", async ({ page }) => {
  await page.goto("/?example=pip");
  await page.locator("input[type=file]").setInputFiles([
    { name: "en_US.lang", mimeType: "text/plain", buffer: Buffer.from("hello=Hi %s") },
    { name: "broken.json", mimeType: "application/json", buffer: Buffer.from("{\n invalid") },
  ]);
  await expect(page.locator(".layers")).toBeVisible();
  await page.getByRole("tab", { name: "Languages" }).click();
  await expect(page.locator(".inspector")).toContainText("Hi Alex");
  await page.getByRole("tab", { name: "Validation" }).click();
  await expect(page.locator(".list")).toContainText("broken.json");
});

test("inspect subpack provenance and language fallback on a phone", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto("/?example=pip");
  await page.getByRole("button", { name: "Load sample stack" }).click();
  await page.getByLabel("Subpack for Pip workshop.mcpack").selectOption("dusk");
  await page.getByLabel("Filter resources").fill("de_DE");
  await expect(page.locator(".inspector")).toContainText("subpacks/dusk/texts/de_DE.lang");
  await page.getByRole("tab", { name: "Languages" }).click();
  await expect(page.locator(".inspector")).toContainText("Guten Abend, Alex!");
  await page.getByLabel("Filter resources").fill("skin.pip");
  await expect(page.locator(".inspector")).toContainText("Workshop pilot (en_US)");
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390);
});

test("particle settings fold constant MoLang without guessing runtime values", () => {
  expect(Studio.particleNumber("math.clamp(3 * 2, 0, 5)")).toBe(5);
  expect(Studio.particleNumber("v.emitter_age * 2")).toBeNaN();
  expect(Studio.particleNumber("math.random(0, 1)")).toBeNaN();
  expect(Studio.particleNumber("1 +")).toBeNaN();
  expect(JSON.parse(Studio.particleColors(JSON.stringify(["1 / 4", 1, 0, "0.5 * 3"])))).toEqual([
    [0.25, 1, 0, 1],
  ]);
});

test("a scripted particle stop keeps its slot between static colors", () => {
  const gradient = ["#ffff0000", [0, "v.particle_age", 0, 1], "#ff0000ff"];
  const colors = Studio.particleColors(JSON.stringify({ gradient, interpolant: "v.particle_age" }));
  expect(JSON.parse(colors)).toEqual([
    [1, 0, 0, 1],
    [1, 1, 1, 1],
    [0, 0, 1, 1],
  ]);
});

const particleEffect = (
  name: string,
  texture: string,
  material: string,
  tint?: string | number[],
  size = [0.2, 0.1],
  flipbook?: {
    base_UV: number[];
    size_UV: number[];
    step_UV?: number[];
    max_frame?: number | { expression: string; version: number };
    frames_per_second?: number;
  },
) => ({
  name: name + ".json",
  mimeType: "application/json",
  buffer: Buffer.from(
    JSON.stringify({
      format_version: "1.10.0",
      particle_effect: {
        description: {
          identifier: "demo:" + name,
          basic_render_parameters: { material, texture },
        },
        components: {
          "minecraft:emitter_rate_steady": { spawn_rate: 1, max_particles: 1 },
          "minecraft:particle_initial_speed": 0,
          "minecraft:particle_appearance_billboard": {
            size,
            uv: {
              texture_width: 4,
              texture_height: 1,
              flipbook,
              uv: flipbook ? undefined : [tint ? 1 : 0, 0],
              uv_size: flipbook ? undefined : [tint ? 2 : 4, 1],
            },
          },
          "minecraft:particle_appearance_tinting": tint ? { color: tint } : undefined,
        },
      },
    }),
  ),
});
const particleImage = (name: string, depth: number, pixels: number[]) => {
  const header = Buffer.alloc(18);
  header[2] = depth === 8 ? 3 : 2;
  header.writeUInt16LE(4, 12);
  header.writeUInt16LE(1, 14);
  header[16] = depth;
  header[17] = depth === 8 ? 32 : 40;
  return {
    name: name + ".tga",
    mimeType: "image/x-tga",
    buffer: Buffer.concat([header, Buffer.from(pixels)]),
  };
};

test("paused emitters keep grayscale opacity and tint only visible sprite pixels", async ({
  page,
}) => {
  await page.emulateMedia({ reducedMotion: "reduce" });
  await page.goto("/?example=pip");
  await page
    .locator("input[type=file]")
    .setInputFiles([
      particleImage("gray", 8, [0, 127, 128, 255]),
      particleEffect("atlas", "gray", "particles_blend", undefined, undefined, {
        base_UV: [1, 0], size_UV: [2, 1],
      }),
      particleEffect("gray", "gray", "particles_blend"),
      particleEffect("cutout", "gray", "particles_alpha"),
      particleEffect("sprite", "sprite", "particles_alpha", "#804080c0"),
      particleEffect("argb", "sprite", "particles_blend", "#8000ff00"),
      particleEffect("short", "sprite", "particles_blend", "#00ff00"),
      particleEffect("rgba", "sprite", "particles_blend", [0, 1, 0, 0.5]),
      particleImage("sprite", 32, [0, 0, 0, 255, 0, 0, 0, 0, 255, 255, 255, 255, 0, 0, 0, 255]),
    ]);
  await expect(page.locator(".layers")).toBeVisible();
  await page.getByRole("tab", { name: "Particles" }).click();
  const canvas = page.getByLabel("Emitter preview");
  const pixels = () =>
    canvas.evaluate((c: HTMLCanvasElement) =>
      [363, 369, 375, 381].map((x) => [...c.getContext("2d")!.getImageData(x, 287, 1, 1).data]),
    );
  await page.getByLabel("Filter resources").fill("demo:gray");
  await expect(page.getByRole("button", { name: "Play particles" })).toBeVisible();
  const opacity = async () => (await pixels()).map((p) => p[3]);
  await expect.poll(opacity).toEqual([0, 127, 128, 255]);
  await page.getByLabel("Filter resources").fill("demo:atlas");
  await expect.poll(opacity).toEqual([127, 127, 128, 128]);
  await page.getByLabel("Filter resources").fill("demo:cutout");
  await expect.poll(opacity).toEqual([0, 0, 255, 255]);
  await page.getByLabel("Filter resources").fill("demo:sprite");
  await expect.poll(pixels).toEqual([
    [0, 0, 0, 0],
    [0, 0, 0, 0],
    [64, 128, 192, 255],
    [64, 128, 192, 255],
  ]);
  const below = await canvas.evaluate(
    (c: HTMLCanvasElement) => c.getContext("2d")!.getImageData(381, 300, 1, 1).data[3],
  );
  expect(below).toBe(0);
  for (const name of ["argb", "rgba"]) {
    await page.getByLabel("Filter resources").fill("demo:" + name);
    await expect.poll(async () => (await pixels())[3]).toEqual([0, 255, 0, 128]);
  }
  await page.getByLabel("Filter resources").fill("demo:short");
  await expect(canvas).toHaveAttribute("aria-busy", "false");
  expect(await opacity()).toEqual([0, 0, 0, 0]);
});

test("a 301-stop gradient reuses sprites across animation frames", async ({ page }) => {
  await page.goto("/?example=pip");
  const file = particleEffect("rainbow", "white", "particles_blend");
  const effect = JSON.parse(file.buffer.toString());
  const components = effect.particle_effect.components;
  components["minecraft:emitter_rate_steady"] = { spawn_rate: 300, max_particles: 300 };
  components["minecraft:particle_appearance_tinting"] = {
    color: { gradient: Array.from({ length: 301 }, (_, i) => [i / 300, 1, 0, 1]) },
  };
  await page.locator("input[type=file]").setInputFiles([
    particleImage("white", 8, [255, 255, 255, 255]),
    { ...file, buffer: Buffer.from(JSON.stringify(effect)) },
  ]);
  await expect(page.locator(".layers")).toBeVisible();
  await page.getByRole("tab", { name: "Particles" }).click();
  await page.getByLabel("Filter resources").fill("demo:rainbow");
  const canvas = page.getByLabel("Emitter preview");
  await expect(canvas).toHaveAttribute("aria-busy", "false");
  const sprites = await canvas.evaluate(async (c: HTMLCanvasElement) => {
    const ctx = c.getContext("2d")!;
    const seen = new Set<CanvasImageSource>();
    const draw = ctx.drawImage;
    ctx.drawImage = new Proxy(draw, {
      apply(target, receiver, args) {
        seen.add(args[0]);
        return Reflect.apply(target, receiver, args);
      },
    });
    try {
      for (let i = 0; i < 10; i++) await new Promise(requestAnimationFrame);
      return seen.size;
    } finally {
      ctx.drawImage = draw;
    }
  });
  expect(sprites).toBeGreaterThanOrEqual(300);
  expect(sprites).toBeLessThanOrEqual(301);
});

test("fractional cutout sprites keep a hard alpha edge", async ({ page }) => {
  await page.emulateMedia({ reducedMotion: "reduce" });
  await page.goto("/?example=pip");
  await page.locator("input[type=file]").setInputFiles([
    particleImage("mask", 8, [0, 0, 255, 255]),
    particleEffect("edge", "mask", "particles_alpha", undefined, [0.07, 0.07]),
  ]);
  await expect(page.locator(".layers")).toBeVisible();
  await page.getByRole("tab", { name: "Particles" }).click();
  await page.getByLabel("Filter resources").fill("demo:edge");
  const canvas = page.getByLabel("Emitter preview");
  await expect(canvas).toHaveAttribute("aria-busy", "false");
  const alpha = await canvas.evaluate((c: HTMLCanvasElement) =>
    [...c.getContext("2d")!.getImageData(360, 287, 8, 1).data].filter((_, i) => i % 4 === 3),
  );
  expect([...new Set(alpha)]).toEqual([0, 255]);
});

test("large and thin billboards retain their proportions in the particle preview", async ({ page }) => {
  await page.emulateMedia({ reducedMotion: "reduce" });
  await page.goto("/?example=pip");
  await page.locator("input[type=file]").setInputFiles([
    particleImage("white", 8, [255, 255, 255, 255]),
    particleEffect("wide", "white", "particles_blend", undefined, [2, 1]),
    particleEffect("thin", "white", "particles_blend", undefined, [0.5, 1 / 120]),
    particleEffect("flat", "white", "particles_blend", undefined, [0, 0.1]),
    particleEffect("negative", "white", "particles_alpha", undefined, [0.2, -0.1]),
  ]);
  await expect(page.locator(".layers")).toBeVisible();
  await page.getByRole("tab", { name: "Particles" }).click();
  const canvas = page.getByLabel("Emitter preview");
  const extent = () =>
    canvas.evaluate((c: HTMLCanvasElement) => {
      const { data } = c.getContext("2d")!.getImageData(0, 0, c.width, c.height);
      const columns = new Set<number>();
      const rows = new Set<number>();
      for (let i = 0; i < data.length / 4; i++) {
        if (data[i * 4 + 3] < 128) continue;
        columns.add(i % c.width);
        rows.add(Math.floor(i / c.width));
      }
      return [columns.size, rows.size];
    });
  for (const [name, expected] of [
    ["wide", [128, 64]],
    ["flat", [0, 0]],
    ["thin", [60, 1]],
    ["negative", [0, 0]],
  ] as const) {
    await page.getByLabel("Filter resources").fill("demo:" + name);
    await expect(canvas).toHaveAttribute("aria-busy", "false");
    expect.soft(await extent(), name).toEqual(expected);
  }
});

test("manual emission waits for a trigger and releases capacity after expiry", async ({ page }) => {
  await page.emulateMedia({ reducedMotion: "reduce" });
  await page.goto("/?example=pip");
  const file = particleEffect("manual", "white", "particles_blend", [1, 1, 1, 0.5]);
  const effect = JSON.parse(file.buffer.toString());
  const components = effect.particle_effect.components;
  delete components["minecraft:emitter_rate_steady"];
  components["minecraft:emitter_rate_manual"] = { max_particles: 1 };
  components["minecraft:particle_lifetime_expression"] = { max_lifetime: 0.2 };
  await page.locator("input[type=file]").setInputFiles([
    particleImage("white", 8, [255, 255, 255, 255]),
    { ...file, buffer: Buffer.from(JSON.stringify(effect)) },
  ]);
  await expect(page.locator(".layers")).toBeVisible();
  await page.getByRole("tab", { name: "Particles" }).click();
  await page.getByLabel("Filter resources").fill("demo:manual");
  const canvas = page.getByLabel("Emitter preview");
  await expect(canvas).toHaveAttribute("aria-busy", "false");
  const alpha = () => canvas.evaluate((c: HTMLCanvasElement) =>
    c.getContext("2d")!.getImageData(370, 288, 1, 1).data[3],
  );
  expect(await alpha()).toBe(0);
  const emit = page.getByRole("button", { name: "Emit particle", exact: true });
  await emit.click();
  await emit.click();
  expect(await alpha()).toBe(128);
  await page.getByRole("button", { name: "Play particles" }).click();
  await expect.poll(alpha).toBe(0);
  await page.getByRole("button", { name: "Pause particles" }).click();
  await expect(canvas).toHaveAttribute("aria-busy", "false");
  await emit.click();
  expect(await alpha()).toBe(128);
});

test("paused emitters respect steady limits and spawn instant particles together", async ({ page }) => {
  await page.emulateMedia({ reducedMotion: "reduce" });
  await page.goto("/?example=pip");
  const emitter = (name: string, mode: string, settings: Record<string, number | string>) => {
    const file = particleEffect(name, "white", "particles_blend", [1, 1, 1, 0.5]);
    const json = JSON.parse(file.buffer.toString());
    const components = json.particle_effect.components;
    delete components["minecraft:emitter_rate_steady"];
    components["minecraft:emitter_rate_" + mode] = settings;
    components["minecraft:particle_initial_speed"] = 1;
    return { ...file, buffer: Buffer.from(JSON.stringify(json)) };
  };
  await page.locator("input[type=file]").setInputFiles([
    particleImage("white", 8, [255, 255, 255, 255]),
    emitter("burst", "instant", { num_particles: 2 }),
    emitter("empty", "instant", { num_particles: 0 }),
    emitter("computed", "steady", { spawn_rate: "2 - 2" }),
    emitter("off", "steady", { spawn_rate: 0 }),
    emitter("capped", "steady", { spawn_rate: 2, max_particles: 0 }),
  ]);
  await expect(page.locator(".layers")).toBeVisible();
  await page.getByRole("tab", { name: "Particles" }).click();
  const canvas = page.getByLabel("Emitter preview");
  for (const name of ["burst", "computed", "empty", "off", "capped"]) {
    await page.getByLabel("Filter resources").fill("demo:" + name);
    await expect(canvas).toHaveAttribute("aria-busy", "false");
    // Two half-opaque sprites overlap at the origin on the first frame of a burst.
    const alpha = await canvas.evaluate((c: HTMLCanvasElement) =>
      c.getContext("2d")!.getImageData(370, 288, 1, 1).data[3],
    );
    if (name === "burst") expect(alpha / 255).toBeCloseTo(0.75, 2);
    else expect(alpha).toBe(0);
  }
});

test("particles with the same tint sample different rounded flipbook frames by age", async ({ page }) => {
  await page.emulateMedia({ reducedMotion: "reduce" });
  await page.goto("/?example=pip");
  const file = particleEffect("frames", "atlas", "particles_alpha", undefined, undefined, {
    base_UV: [0, 0],
    size_UV: [1, 1],
    step_UV: [1, 0],
    max_frame: { expression: "2 + 2", version: 1 },
    frames_per_second: 1.5,
  });
  const effect = JSON.parse(file.buffer.toString());
  effect.particle_effect.components["minecraft:emitter_rate_steady"].max_particles = 2;
  effect.particle_effect.components["minecraft:particle_lifetime_expression"] = { max_lifetime: 2 };
  await page.locator("input[type=file]").setInputFiles([
    particleImage("atlas", 32, [0, 0, 255, 255, 0, 255, 0, 255, 255, 0, 0, 255, 0, 0, 0, 255]),
    { ...file, buffer: Buffer.from(JSON.stringify(effect)) },
  ]);
  await expect(page.locator(".layers")).toBeVisible();
  await page.getByRole("tab", { name: "Particles" }).click();
  await page.getByLabel("Filter resources").fill("demo:frames");
  const canvas = page.getByLabel("Emitter preview");
  await expect(canvas).toHaveAttribute("aria-busy", "false");
  // The second stationary particle is one second old. Frame 1.5 rounds to blue, over red.
  expect(await canvas.evaluate((c: HTMLCanvasElement) =>
    [...c.getContext("2d")!.getImageData(370, 288, 1, 1).data],
  )).toEqual([0, 0, 255, 255]);
});
