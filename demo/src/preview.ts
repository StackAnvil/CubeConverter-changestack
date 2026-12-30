import { actorFor, description, resourceKey, resources } from "./actors";
import type { Pack } from "./files";
import { Viewer, type Model } from "./runtime";
import type { Scene } from "./scene";
import { textureURL } from "./textures";

export function pairedTexture(pack: Pack, index: number) {
  const actor = actorFor(pack, index);
  const data = actor && description(actor);
  const alias = Object.entries(data?.geometry ?? {}).find(
    ([, id]) => resourceKey(id) === resourceKey(pack.models[index].label),
  )?.[0];
  const path =
    alias &&
    Object.entries(data?.textures ?? {}).find(([k]) => resourceKey(k) === resourceKey(alias))?.[1];
  const url = path && textureURL(pack, path);
  return pack.textures.findIndex((t) => t.url === url);
}

async function mask(java: Model, alias: string, url: string, gray = false) {
  const img = new Image();
  img.src = url;
  await img.decode();
  const { width, height } = img;
  if (width > 512 || height > 512) throw Error("Texture meshes support images up to 512 × 512.");
  const ctx = new OffscreenCanvas(width, height).getContext("2d")!;
  ctx.drawImage(img, 0, 0);
  const pixels = ctx.getImageData(0, 0, width, height).data;
  let mask = "";
  for (let i = gray ? 0 : 3; i < pixels.length; i += 4) mask += String.fromCharCode(pixels[i]);
  java.texture(alias, width, height, mask);
}

export async function prepare(
  pack: Pack,
  index: number,
  texture: number,
  automatic: boolean,
  follow: boolean,
  manual = false,
  composition?: { index: number; parent: string }[],
) {
  const entry = pack.models[index];
  const singleChannel = pack.javaModels?.has(entry.label) ? undefined : pack.singleChannel;
  const java = new Viewer(entry.doc, entry.index);
  if (pack.settings) java.packSettings(JSON.stringify(pack.settings));
  const actor = actorFor(pack, index);
  const data = actor && description(actor);
  const scenes: Scene[] = [];
  const names = new Set(Object.values(data?.geometry ?? {}).map(resourceKey));
  const query = data?.queryable_geometry;
  const alias = query && resourceKey(query.replace(/^geometry[.]/i, ""));
  const bound = Object.entries(data?.geometry ?? {}).find(([key]) => resourceKey(key) === alias);
  const queryId = query && resourceKey(bound?.[1] ?? query);
  const variants = pack.models.filter(
    (m) =>
      m !== entry &&
      ((automatic && follow && names.has(resourceKey(m.label))) || resourceKey(m.label) === queryId),
  );
  const skeleton = pack.skeletons?.find((m) => resourceKey(m.label) === queryId);
  if (skeleton) variants.push(skeleton);
  let fallback: string | undefined = pack.textures[texture]?.url;
  const graph = actor ? await resources(pack, actor, automatic) : undefined;
  if (graph) {
    java.actor(graph);
    java.follow(follow && automatic);
    if (!manual) {
      const pairs: Record<string, string[]> = JSON.parse(java.bindings());
      const choices = new Set(
        (pairs[entry.label] ?? []).map((path) => textureURL(pack, path)).filter(Boolean),
      );
      if (choices.size === 1) fallback = [...choices][0];
    }
  }
  if (variants.length > 64) throw Error("Too many geometry variants for this actor.");
  for (const item of [entry, ...variants]) {
    if (item !== entry) java.variant(item.doc, item.index);
    if (item === entry) {
      for (const { index, parent } of composition ?? []) {
        const part = pack.models[index];
        java.compose(part.doc, part.index, parent);
      }
    }
    const aliases: Record<string, string> = JSON.parse(java.meshTextures());
    for (const [alias, binding] of Object.entries(aliases)) {
      const path = follow && binding;
      const url = manual
        ? fallback
        : (textureURL(pack, path || alias) ?? (path ? undefined : fallback));
      if (url) await mask(java, alias, url, singleChannel?.has(url));
    }
    scenes.push(JSON.parse(java.scene()));
  }
  if (!scenes.some((s) => s.bones.some((b) => b.boxes.length || b.polygons.length)))
    throw Error("No visible geometry in this model.");
  const options: {
    enableAttachables?: boolean;
    heldItemIgnoresLighting?: boolean;
    hideArmor?: boolean;
    soundEffects: Record<string, string>;
    particleEffects: Record<string, string>;
    particleEmitters: Record<string, string>;
  } = JSON.parse(java.options());
  // Controllers can select material IDs that aren't in the actor's aliases.
  type Material = {
    defines: string[];
    states: string[];
    blendSource?: string;
    blendDestination?: string;
    depthFunction?: string;
    samplers: Record<number, { wrap?: string; filter?: string }>;
  };
  const materials = new Map<string, Material | null>();
  function material(id: string) {
    if (!materials.has(id)) materials.set(id, JSON.parse(java.material(id)));
    return materials.get(id);
  }
  return { java, scenes, options, data, pack, material, fallback, singleChannel, follow: follow && automatic };
}

export type Preview = Awaited<ReturnType<typeof prepare>>;
