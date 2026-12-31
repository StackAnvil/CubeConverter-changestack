import { useEffect, useRef, useState } from "react";
import { pretty, audioURL, type Sample, type Document, type Catalog, type Entry } from "./catalog";
import type { Pack } from "./files";
import { textureURL } from "./textures";
import { prepare } from "./preview";
import { mount } from "./scene";
import { inputs } from "./actors";
import { Studio } from "./runtime";

function Sound({ samples, pack }: { samples: Sample[]; pack: Pack }) {
  const [index, select] = useState(0),
    [speed, pitch] = useState(1),
    [gain, volume] = useState(1);
  const audio = useRef<HTMLAudioElement>(null);
  const sample = samples[index] ?? samples[0];
  function play(i: number) {
    const s = samples[i],
      url = audioURL(pack, s.name);
    select(i);
    if (!url) return;
    const player = audio.current!;
    player.src = url;
    player.preservesPitch = false;
    player.playbackRate = Math.max(0.25, Math.min(4, speed * s.pitch));
    player.volume = Math.max(0, Math.min(1, gain * s.volume));
    void player.play().catch(() => {
      /* The browser's native controls report unsupported formats. */
    });
  }
  const total = samples.reduce((n, s) => n + s.weight, 0);
  if (!sample) return <p>No samples resolved.</p>;
  return (
    <>
      <audio controls ref={audio} />
      <label>
        Pitch multiplier · {speed}
        <input
          type="range"
          min=".25"
          max="2"
          step=".05"
          value={speed}
          onChange={(e) => pitch(+e.target.value)}
        />
      </label>
      <label>
        Volume · {Math.round(gain * 100)}%
        <input
          type="range"
          min="0"
          max="1"
          step=".01"
          value={gain}
          onChange={(e) => volume(+e.target.value)}
        />
      </label>
      <button
        onClick={() => {
          let r = Math.random() * total;
          const i = samples.findIndex((s) => (r -= s.weight) < 0);
          play(Math.max(0, i));
        }}
      >
        Play weighted sample
      </button>
      {samples.map((s, i) => (
        <button
          key={i}
          aria-pressed={i === index}
          disabled={!audioURL(pack, s.name)}
          onClick={() => play(i)}
        >
          {s.name} · {s.pitch}× · {Math.round((100 * s.weight) / total)}%
        </button>
      ))}
    </>
  );
}
function Strip({ url, book }: { url: string; book: Document }) {
  const canvas = useRef<HTMLCanvasElement>(null);
  const [paused, pause] = useState(false);
  const [error, set] = useState("");
  useEffect(() => {
    const image = new Image(),
      ctx = canvas.current!.getContext("2d")!;
    let frame = 0;
    image.onload = () => {
      const size = image.width,
        count = book.count || image.height / size,
        frames: number[] = book.frames;
      if (
        !Number.isInteger(image.height / size) ||
        count > image.height / size ||
        frames.some((i) => i >= image.height / size)
      )
        return set("Frame outside the image.");
      ctx.imageSmoothingEnabled = false;
      const draw = (time: number) => {
        const n = time / (50 * book.ticks);
        const paint = (i: number, opacity: number) => {
          ctx.globalAlpha = opacity;
          ctx.drawImage(
            image,
            0,
            size * (frames.length ? frames[i % frames.length] : i % count),
            size,
            size,
            0,
            0,
            256,
            256,
          );
        };
        ctx.clearRect(0, 0, 256, 256);
        paint(Math.floor(n), 1);
        if (book.blend) paint(Math.floor(n) + 1, n % 1);
        if (!paused) frame = requestAnimationFrame(draw);
      };
      draw(performance.now());
    };
    image.src = url;
    return () => {
      image.onload = null;
      cancelAnimationFrame(frame);
    };
  }, [book, url, paused]);
  return (
    <>
      <div className="checker">
        <canvas width="256" height="256" ref={canvas} />
      </div>
      {error || (
        <button onClick={() => pause(!paused)}>{paused ? "Play" : "Pause"} flipbook</button>
      )}
    </>
  );
}
function Skin({ skin, pack }: { skin: Document; pack: Pack }) {
  const canvas = useRef<HTMLCanvasElement>(null);
  const [error, set] = useState("");
  useEffect(() => {
    let disposed = false,
      display: ReturnType<typeof mount> | undefined;
    async function render() {
      const url = textureURL(pack, skin.texture);
      if (!url) throw Error("Missing skin image");
      const image = new Image();
      image.src = url;
      await image.decode();
      if (disposed) return;
      const legacy = image.height * 2 === image.width,
        arm = skin.geometry.endsWith("Slim") ? 3 : 4;
      const cubes: Document[] = [];
      function part(
        origin: number[],
        size: number[],
        uv: number[],
        overlay: number[],
        mirror = false,
      ) {
        cubes.push({ origin, size, uv, mirror });
        if (!legacy || (size[0] === 8 && size[1] === 8))
          cubes.push({ origin, size, uv: overlay, inflate: 0.25 });
      }
      part([-4, 24, -4], [8, 8, 8], [0, 0], [32, 0]);
      part([-4, 12, -2], [8, 12, 4], [16, 16], [16, 32]);
      part([-4 - arm, 12, -2], [arm, 12, 4], [40, 16], [40, 32]);
      part([4, 12, -2], [arm, 12, 4], legacy ? [40, 16] : [32, 48], [48, 48], legacy);
      part([-4, 0, -2], [4, 12, 4], [0, 16], [0, 32]);
      part([0, 0, -2], [4, 12, 4], legacy ? [0, 16] : [16, 48], [0, 48], legacy);
      const doc = JSON.stringify({
        format_version: "1.12.0",
        "minecraft:geometry": [
          {
            description: {
              identifier: "geometry.preview",
              texture_width: 64,
              texture_height: legacy ? 32 : 64,
            },
            bones: [{ name: "body", pivot: [0, 0, 0], cubes }],
          },
        ],
      });
      const model = pack.models.find((m) => m.label === skin.geometry) ?? {
        label: "geometry.preview",
        index: 0,
        doc,
      };
      const preview = await prepare(
        { models: [model], textures: [{ label: skin.texture, url }], clips: [] },
        0,
        0,
        false,
        false,
      );
      if (!disposed)
        display = mount(canvas.current!, preview, preview.java.sample(0, 1, inputs(0, {})));
    }
    render().catch((e) => {
      if (!disposed) set(String(e));
    });
    return () => {
      disposed = true;
      display?.dispose();
    };
  }, [skin, pack]);
  return (
    <>
      {error}
      <div className="viewport">
        <canvas ref={canvas} aria-label="Interactive skin" />
      </div>
    </>
  );
}
function number(x: unknown, fallback: number) {
  if (x && typeof x === "object" && "expression" in x && typeof x.expression === "string") {
    x = x.expression;
  }
  const value = typeof x === "string" ? Studio.particleNumber(x) : Number(x);
  return Number.isFinite(value) ? value : fallback;
}
const maxParticles = 300;

type ParticleColor = [number, number, number, number];
const white: ParticleColor = [1, 1, 1, 1];

// Keep one tinted sprite per visible particle and a small set of source crops.
function particleSprite(
  image: HTMLImageElement,
  uv: Document | undefined,
  width: number,
  height: number,
  gray: boolean,
  cutout: boolean,
) {
  const sprite = new OffscreenCanvas(width, height);
  const ctx = sprite.getContext("2d")!;
  const flipbook = uv?.flipbook;
  const origin = flipbook ? flipbook.base_UV : uv?.uv;
  const size = flipbook ? flipbook.size_UV : uv?.uv_size;
  const sx = image.width / number(uv?.texture_width, image.width);
  const sy = image.height / number(uv?.texture_height, image.height);
  const u = number(origin?.[0], 0), v = number(origin?.[1], 0);
  const du = number(flipbook?.step_UV?.[0], 0), dv = number(flipbook?.step_UV?.[1], 0);
  const sw = number(size?.[0], flipbook ? 1 : image.width / sx) * sx;
  const sh = number(size?.[1], flipbook ? 1 : image.height / sy) * sy;
  const count = number(flipbook?.max_frame, 0);
  const fps = number(flipbook?.frames_per_second, 0);
  ctx.imageSmoothingEnabled = false;
  const frames = new Map<number, Map<ParticleColor, OffscreenCanvas>>();
  // Reserve a few untinted crops so alternating frames can share readbacks.
  const cropLimit = 8;
  const crops = new Map<number, Uint8ClampedArray>();
  const slots: { index: number; tint: ParticleColor; frame: OffscreenCanvas }[] = [];
  let next = 0;
  const pixels = new ImageData(width, height);
  return (age: number, lifetime: number, tint = white) => {
    const index = count > 0 && (du || dv)
      ? Studio.particleFrame(age, lifetime, count, fps, !!flipbook.stretch_to_lifetime, !!flipbook.loop)
      : 0;
    const cached = frames.get(index)?.get(tint);
    if (cached) return cached;
    let data = crops.get(index);
    if (!data) {
      ctx.clearRect(0, 0, width, height);
      ctx.drawImage(image, (u + du * index) * sx, (v + dv * index) * sy, sw, sh, 0, 0, width, height);
      data = ctx.getImageData(0, 0, width, height).data;
      for (let i = 0; i < data.length; i += 4) {
        const alpha = data[gray ? i : i + 3];
        data[i + 3] = cutout ? (alpha < 128 ? 0 : 255) : alpha;
      }
      if (crops.size === cropLimit) crops.delete(crops.keys().next().value!);
      crops.set(index, data);
    }
    // Recycle the oldest canvas so late frames can also become cache hits.
    const oldest = slots[next];
    if (oldest) {
      const tints = frames.get(oldest.index)!;
      tints.delete(oldest.tint);
      if (!tints.size) frames.delete(oldest.index);
    }
    const frame = oldest?.frame ?? new OffscreenCanvas(width, height);
    slots[next] = { index, tint, frame };
    next = (next + 1) % maxParticles;
    pixels.data.set(data);
    for (let channel = 0; channel < 3; channel++) {
      for (let i = channel; i < data.length; i += 4) pixels.data[i] *= tint[channel];
    }
    frame.getContext("2d")!.putImageData(pixels, 0, 0);
    const tints = frames.get(index) ?? new Map<ParticleColor, OffscreenCanvas>();
    tints.set(tint, frame);
    frames.set(index, tints);
    return frame;
  };
}

function Particles({ effect, pack }: { effect: Document; pack: Pack }) {
  const canvas = useRef<HTMLCanvasElement>(null);
  const [rate, set] = useState(1);
  const [paused, pause] = useState(() => matchMedia("(prefers-reduced-motion: reduce)").matches);
  const elapsed = useRef(0);
  const manual = effect.components?.["minecraft:emitter_rate_manual"];
  const births = useRef<{ time: number; angle: number }[]>([]);
  const emit = useRef<(() => void) | null>(null);
  useEffect(() => {
    elapsed.current = 0;
    births.current = [];
  }, [effect, pack]);
  useEffect(() => {
    const ctx = canvas.current!.getContext("2d")!,
      c = effect.components ?? {};
    const get = (key: string) => c["minecraft:" + key];
    const steady = get("emitter_rate_steady"),
      burst = get("emitter_rate_instant"),
      bill = get("particle_appearance_billboard");
    const age = Math.max(
      0.05,
      Math.min(60, number(get("particle_lifetime_expression")?.max_lifetime, 2)),
    );
    const requested = manual
      ? number(manual.max_particles, maxParticles)
      : burst
        ? number(burst.num_particles, 1)
        : Math.min(number(steady?.max_particles, maxParticles), Math.ceil(number(steady?.spawn_rate, 16) * age));
    const count = Math.max(0, Math.min(maxParticles, Math.floor(requested)));
    const speed = number(get("particle_initial_speed"), 1);
    const gravity = number(get("particle_motion_dynamic")?.linear_acceleration?.[1], 0);
    const tint = get("particle_appearance_tinting")?.color;
    const colors: ParticleColor[] =
      tint == null ? [] : JSON.parse(Studio.particleColors(JSON.stringify(tint)));
    const render = effect.description?.basic_render_parameters;
    const cutout = render?.material === "particles_alpha";
    const texture = textureURL(pack, String(render?.texture ?? ""));
    const image = new Image();
    let sprite: ReturnType<typeof particleSprite> | undefined;
    const authoredWidth = number(bill?.size?.[0], 0.07);
    const authoredHeight = number(bill?.size?.[1] ?? bill?.size?.[0], 0.07);
    const scale = authoredWidth > 0 && authoredHeight > 0
      ? Math.min(120, 128 / Math.max(authoredWidth, authoredHeight))
      : 0;
    const width = authoredWidth * scale;
    const height = authoredHeight * scale;
    let frame = 0,
      last = performance.now();
    function draw(now: number) {
      if (!paused) elapsed.current += Math.max(0, now - last) * 0.001 * rate;
      last = now;
      ctx.clearRect(0, 0, 720, 360);
      if (!scale || !count) return;
      ctx.imageSmoothingEnabled = !cutout;
      const live = births.current;
      while (live.length && elapsed.current - live[0].time >= age) live.shift();
      for (let i = 0; i < (manual ? live.length : count); i++) {
        const t = manual
          ? elapsed.current - live[i].time
          : (elapsed.current + (burst ? 0 : (age * i) / count)) % age,
          angle = manual ? live[i].angle : i * 2.4;
        const x = 360 + Math.sin(angle) * t * speed * 55,
          y = 284 - 64 * (t * speed * (0.6 + 0.4 * Math.cos(angle)) + (gravity * t * t) / 2);
        const color = colors[Math.floor((t / age) * colors.length)];
        // particles_alpha tests the texture alone and writes opaque color for surviving pixels.
        ctx.globalAlpha = cutout ? 1 : Math.min(1, (1 - t / age) * 4) * (color?.[3] ?? 1);
        if (sprite) {
          ctx.drawImage(sprite(t, age, color), x, y, width, height);
        } else {
          ctx.fillStyle = color
            ? `rgb(${color[0] * 255} ${color[1] * 255} ${color[2] * 255})`
            : "#ffbb67";
          ctx.fillRect(x, y, width, height);
        }
      }
      if (!paused) frame = requestAnimationFrame(draw);
    }
    let ready = false;
    if (manual) {
      emit.current = () => {
        if (births.current.length >= count) return;
        const previous = births.current.at(-1);
        births.current.push({ time: elapsed.current, angle: previous ? previous.angle + 2.4 : 0 });
        if (ready && paused) draw(last);
      };
    }
    function start() {
      last = performance.now();
      ready = true;
      draw(last);
      ctx.canvas.setAttribute("aria-busy", "false");
    }
    if (texture && scale > 0) {
      ctx.canvas.setAttribute("aria-busy", "true");
      image.onload = () => {
        sprite = particleSprite(
          image,
          bill?.uv,
          // Only the backing canvas needs integral dimensions.
          Math.ceil(width),
          Math.ceil(height),
          !!pack.singleChannel?.has(texture),
          cutout,
        );
        start();
      };
      image.onerror = start;
      image.src = texture;
    } else start();
    return () => {
      emit.current = null;
      image.onload = image.onerror = null;
      cancelAnimationFrame(frame);
    };
  }, [effect, rate, pack, paused, manual]);
  return (
    <>
      <canvas width="720" height="360" ref={canvas} aria-label="Emitter preview" />
      <button onClick={() => pause(!paused)}>{paused ? "Play" : "Pause"} particles</button>
      {manual && <button onClick={() => emit.current?.()}>Emit particle</button>}
      <label>
        Simulation speed · {rate}×
        <input
          type="range"
          min=".1"
          max="2"
          step=".1"
          value={rate}
          onChange={(e) => set(+e.target.value)}
        />
      </label>
      <p>
        The 2D preview uses numbers, constant MoLang expressions and sprite UVs. Instant bursts
        repeat each particle lifetime. Runtime expressions and events remain in the definition.
      </p>
      {Object.entries<Document>(effect.curves ?? {}).map(([name, curve]) => (
        <div key={name}>
          {name} · {curve.type}
          {Array.isArray(curve.nodes) && (
            <svg className="plot" viewBox="0 0 300 80">
              <polyline
                stroke="currentColor"
                fill="none"
                strokeWidth="2"
                points={curve.nodes
                  .map((n: unknown, i: number) =>
                    [(i * 300) / Math.max(1, curve.nodes.length - 1), 70 - number(n, 0) * 60].join(
                      ",",
                    ),
                  )
                  .join(" ")}
              />
            </svg>
          )}
        </div>
      ))}
    </>
  );
}
function Environment({ value }: { value: Document }) {
  const [time, set] = useState(12);
  const color = (x: unknown, base: string) =>
    typeof x === "string" && /^#[0-9a-f]{6}$/i.test(x) ? x : base;
  const fog = (value.settings?.fog ?? value).distance?.air;
  const curve = Object.entries<number>(
    value.sunIlluminance ?? value.directional_lights?.orbital?.sun?.illuminance ?? {},
  )
    .map(([k, v]) => [Number(k), Number(v)])
    .sort((a, b) => a[0] - b[0]);
  const t = time / 24;
  const before = curve.filter(([x]) => x <= t).at(-1) ?? curve[0],
    after = curve.find(([x]) => x > t) ?? before;
  const lux = before
    ? before[1] + ((after[1] - before[1]) * (t - before[0])) / (after[0] - before[0] || 1)
    : undefined;
  const daylight =
    lux === undefined ? Math.sin((time * Math.PI) / 24) : Math.min(1, Math.max(0, lux / 90000));
  return (
    <>
      <svg className="landscape" viewBox="0 0 640 280" aria-label="Biome color study">
        <rect width="640" height="280" fill={color(value.sky, "#688ab7")} />
        <circle cx={time * 26.7} cy={198 - daylight * 148} r="24" fill="#ffeaab" />
        <path d="M0 130L90 112L190 160L295 90L380 170L510 108L640 154V230H0Z" fill="#33475c" />
        <rect
          width="640"
          height="215"
          fill={color(fog?.fog_color, "#ffd9a1")}
          opacity={fog?.fog_color ? 0.34 : 0.1}
        />
        <rect y="210" width="640" height="70" fill={color(value.water, "#206587")} />
        <rect width="640" height="280" fill="#101426" opacity={0.88 * (1 - daylight)} />
      </svg>
      <label>
        Time of day · {time}:00 {lux !== undefined && " · " + Math.round(lux) + " lux"}
        <input type="range" min="0" max="23" value={time} onChange={(e) => set(+e.target.value)} />
      </label>
      <p>Color study with illustrative daylight and fallback colors for absent settings.</p>
    </>
  );
}
export function Media({
  entry,
  pack,
  page,
  data,
}: {
  entry: Entry;
  pack: Pack;
  page: string;
  data: Catalog;
}) {
  const { kind, value, name } = entry;
  if (page === "Skins")
    return (
      <>
        {/^geometry\.humanoid\.custom(Slim)?$/.test(kind) ||
        pack.models.some((m) => m.label === kind) ? (
          <Skin skin={value} pack={pack} />
        ) : (
          <p>Custom geometry unavailable · {kind}</p>
        )}
        <p>
          {kind} · {value.type}
        </p>
      </>
    );
  if (page === "Sounds")
    return (
      <>
        {value.audio && (
          <p>
            {value.audio.rate} Hz · {value.audio.bits} bit · {value.audio.channels} channels ·{" "}
            {(value.audio.frames / value.audio.rate).toFixed(2)} s
          </p>
        )}
        {kind === "Music" && (
          <p>
            {value.event} · Delay {value.minDelay}–{value.maxDelay}
          </p>
        )}
        <Sound samples={value.samples} pack={pack} />
      </>
    );
  if (page === "Environment")
    return (
      <>
        <Environment value={value} />
        <pre>{pretty(value)}</pre>
      </>
    );
  if (page === "Particles") return <Particles effect={value} pack={pack} />;
  const path = (key: string) =>
    textureURL(pack, key) ?? pack.textures.find((t) => t.label === key)?.url;
  const url = value.path && path(value.path);
  const dir = name.slice(0, name.lastIndexOf("/") + 1);
  const variants =
    kind === "Item"
      ? Object.values<string>(value.icons).flatMap(
          (id) => data.index.tiles["Items / " + id]?.variants.flat() ?? [],
        )
      : value.variants?.flat();
  return (
    <>
      {kind === "Flipbook" && url ? (
        <Strip book={value} url={url} />
      ) : (
        url && (
          <div className="checker">
            <img src={url} alt={name} />
          </div>
        )
      )}
      {kind === "Texture set" &&
        Object.entries(value).map(([k, v]) => (
          <div key={k}>
            <strong>{k}</strong> · {pretty(v)}
            {typeof v === "string" && path(dir + v) && (
              <div className="checker">
                <img src={path(dir + v)} alt={k} />
              </div>
            )}
          </div>
        ))}
      {variants?.map((v: Document, i: number) => (
        <div key={i}>
          {v.path} · Weight {v.weight}
          <div className="checker">
            {path(v.path) ? <img src={path(v.path)} alt={v.path} /> : "Missing texture"}
          </div>
        </div>
      ))}
      <pre>{pretty(value)}</pre>
    </>
  );
}
