// Only the render states the viewer uses from Bedrock 1.26.70.3 entity materials.
// Give the regular material resolver these parents first. An uploaded .material
// file can then replace a definition or add and remove inherited states.
const clamp = (...slots: number[]) =>
  slots.map((samplerIndex) => ({ samplerIndex, textureWrap: "Clamp" }));

const materials: Record<string, unknown> = {
  entity_static: {},
  "entity:entity_static": {},
  "entity_nocull:entity": { "+states": ["DisableCulling"] },
  "entity_change_color:entity_nocull": { "+defines": ["USE_COLOR_MASK"] },
  "entity_alphatest:entity_nocull": { "+defines": ["ALPHA_TEST"] },
  "entity_alphatest_one_sided:entity": { "+defines": ["ALPHA_TEST"] },
  "entity_alphatest_change_color:entity_change_color": { "+defines": ["ALPHA_TEST"] },
  "entity_alphatest_multicolor_tint:entity": { "+defines": ["ALPHA_TEST", "MULTI_COLOR_TINT"] },
  "entity_alphablend:entity": { "+states": ["Blending"] },
  "entity_custom:entity": { "+defines": ["ALPHA_TEST"], "+states": ["Blending"] },
  "entity_glint:entity": { "+defines": ["GLINT"] },
  "entity_change_color_glint:entity_glint": { "+defines": ["USE_COLOR_MASK"] },
  "entity_alphatest_glint:entity_alphatest": { "+defines": ["GLINT"] },
  "entity_alphatest_change_color_glint:entity_change_color": { "+defines": ["ALPHA_TEST", "GLINT"] },
  "entity_emissive:entity": { "+defines": ["USE_EMISSIVE"] },
  "entity_emissive_alpha:entity_nocull": { "+defines": ["ALPHA_TEST", "USE_EMISSIVE"] },
  "entity_emissive_alpha_one_sided:entity": { "+defines": ["ALPHA_TEST", "USE_EMISSIVE"] },
  "entity_emissive_layer_alpha_test:entity_nocull": {
    "+defines": ["USE_COLOR_MASK", "ALPHA_TEST"], depthFunc: "Equal",
  },
  "entity_emissive_layer_alpha_blend:entity_nocull": {
    "+defines": ["USE_COLOR_MASK", "ALPHA_TEST"], "+states": ["Blending"], depthFunc: "Equal",
    blendSrc: "SourceAlpha", blendDst: "OneMinusSrcAlpha",
  },
  "charged_creeper:entity_static": {
    "+defines": ["ALPHA_TEST"], "+states": ["DisableCulling", "Blending"],
    blendSrc: "One", blendDst: "One",
  },
  "breeze_wind:entity_static": {
    "+defines": ["ALPHA_TEST"], "+states": ["DisableCulling", "Blending", "DisableDepthWrite"],
  },
  "breeze_wind_charge:entity_static": {
    "+defines": ["ALPHA_TEST"], "+states": ["DisableCulling", "Blending", "DisableDepthWrite"],
    blendSrc: "SourceAlpha", blendDst: "One",
  },
  "bat_v2:bat": { "-states": ["DisableCulling"] },
  "beacon_beam_transparent:entity": {
    "+states": ["Blending", "DisableCulling", "DisableDepthWrite"],
    blendSrc: "SourceAlpha", blendDst: "OneMinusSrcAlpha",
  },
  "entity_beam_additive:entity_alphablend": {
    "+states": ["Blending", "DisableDepthWrite"], blendSrc: "SourceAlpha", blendDst: "One",
  },
  "entity_dissolve_layer0:entity": { "+states": ["DisableColorWrite"] },
  "entity_dissolve_layer1:entity": { "+defines": ["ALPHA_TEST"], depthFunc: "Equal" },
  "entity_multitexture:entity": { "+samplerStates": clamp(0, 1, 2) },
  "entity_multitexture_masked:entity_alphatest": { "+samplerStates": clamp(0, 1) },
  "entity_multitexture_multiplicative_blend:entity": {
    "+samplerStates": clamp(0, 1),
    "+states": ["DisableCulling"], "+defines": ["ALPHA_TEST", "USE_COLOR_MASK"],
  },
  banner: { depthFunc: "LessEqual", "+states": ["Blending"] },
  "banner_pole:banner": { "-states": ["Blending"] },
  pattern: { depthFunc: "LessEqual", "+samplerStates": clamp(0, 2) },
  "pattern_glint:pattern": { "+defines": ["GLINT"] },
  entity_flat_color_line: {},
  map_marker: { "+defines": ["ALPHA_TEST"] },
  map_decoration: { "+defines": ["ALPHA_TEST"] },
  moving_block: { "+samplerStates": [{ samplerIndex: 1, textureFilter: "Bilinear" }] },
  "moving_block_alpha_seasons:moving_block_seasons": { "+defines": ["ALPHA_TEST"], "+states": ["DisableCulling"] },
};

function aliases(parent: string, names: string[], fields = {}) {
  for (const name of names) materials[name + ":" + parent] = fields;
}

aliases("charged_creeper", ["wither_boss_armor"]);
aliases("entity", [
  "agent", "bell", "boat", "camera", "chalkboard", "chest", "chest_boat", "chicken", "copper_golem",
  "cow", "creeper", "cushion", "dolphin", "enchanting_table_book", "fox", "leash_knot",
  "llama_spit", "mooshroom", "panda", "pig", "piston_arm", "player", "polar_bear", "rabbit",
  "shield", "silverfish", "snow_golem", "snow_golem_pumpkin", "squid", "trident", "turtle",
]);
aliases("entity_static", ["alpha_block", "opaque_block", "sign"]);
aliases("alpha_block", ["alpha_block_color"], { "+defines": ["ALPHA_TEST"] });
aliases("opaque_block", ["opaque_block_color", "opaque_block_color_uv2"]);
aliases("moving_block", ["moving_block_seasons"]);
aliases("moving_block", ["moving_block_alpha_single_side"], { "+defines": ["ALPHA_TEST"] });
aliases("moving_block", ["moving_block_double_side"], { "+states": ["DisableCulling"] });
aliases("moving_block", ["moving_block_blend"], { "+states": ["Blending"] });
aliases("moving_block_alpha_single_side", ["moving_block_alpha"], { "+states": ["DisableCulling"] });
aliases("entity", ["item_in_hand"]);
aliases("entity", ["experience_orb"], { "+defines": ["ALPHA_TEST"] });
aliases("entity", ["entity_lead_base"], { "+states": ["DisableCulling"] });
aliases("entity", ["slime_outer", "sulfur_cube_outer"], { "+states": ["Blending"] });
aliases("entity_alphablend", ["entity_alphablend_nocolor"]);
aliases("entity_alphablend_nocolor", ["guardian_ghost", "player_spectator"], { "+defines": ["USE_COLOR_MASK"] });
aliases("entity_nocull", ["beacon_beam"]);
aliases("entity_nocull", ["entity_beam"], { "+defines": ["ALPHA_TEST"] });
aliases("entity_multitexture", ["entity_multitexture_color_mask", "llama"]);
aliases("entity_multitexture", ["entity_multitexture_alpha_test"], {
  "+states": ["DisableCulling"], "+defines": ["ALPHA_TEST"],
});
aliases("entity_multitexture_color_mask", ["entity_multitexture_alpha_test_color_mask"], {
  "+states": ["DisableCulling"], "+defines": ["ALPHA_TEST"],
});
aliases("entity_multitexture_alpha_test_color_mask", ["horse_leather_armor"]);
aliases("entity_multitexture_multiplicative_blend", ["tropicalfish", "wolf_armor"]);
aliases("entity_multitexture_masked", ["villager_v2_masked", "zombie_villager_v2_masked"], { depthFunc: "LessEqual" });
aliases("item_in_hand", ["item_in_hand_glint"], { "+defines": ["GLINT"] });
aliases("item_in_hand", ["item_in_hand_multicolor_tint"], { "+defines": ["MULTI_COLOR_TINT"] });
aliases("item_in_hand_entity_alphatest", ["item_in_hand_entity_alphatest_color"]);
aliases("mob_head", ["wither_skull"]);
aliases("entity_glint", ["entity_loyalty_rope"], { "+states": ["DisableCulling"] });
aliases("entity_alphatest", ["entity_alphatest_glint_item"], { "+defines": ["GLINT"] });
aliases("entity_alphatest", ["on_screen_effect"], { "+states": ["Blending"] });
aliases("entity_alphatest", [
  "allay", "armadillo", "armor", "armor_stand", "arrow", "axolotl", "bat", "bed", "bee", "bogged",
  "bogged_clothes", "breeze", "camel", "chicken_cold", "chicken_legs", "clownfish", "cod",
  "conduit", "copper_golem_flower", "cow_cold", "creaking", "dragon_head", "egg", "elytra",
  "conduit_wind", "ender_crystal", "ender_pearl", "endermite", "evoker",
  "eye_of_ender_signal", "fang", "fireball", "fireworks_rocket", "fishing_hook", "frog",
  "frostbite", "goat", "guardian", "harness", "hoglin", "horse", "husk", "husk_clothes", "ice_ball",
  "item_in_hand_entity_alphatest", "map", "minecart", "mob_head", "mooshroom_mushrooms", "nautilus",
  "nautilus_armor", "npc", "ocelot", "parrot", "pig_v3", "piglin", "piglin_brute", "pillager",
  "player_alphatest", "player_animated", "pufferfish", "ravager", "saddle", "salmon", "shulker",
  "shulker_box", "shulker_bullet", "silverfish_layers", "skeleton", "slime", "sniffer", "snowball",
  "stray", "stray_clothes", "strider", "sulfur_cube", "tadpole", "trial_spawner", "trident_riptide",
  "vex", "villager", "vindicator", "wandering_trader", "warden", "witch", "wither_boss", "zoglin",
  "zombie", "zombie_villager",
]);
aliases("entity_alphatest_change_color", ["armor_leather", "cat"]);
aliases("entity_alphatest_change_color_glint", ["armor_leather_enchanted"]);
aliases("entity_alphatest_glint", [
  "armor_enchanted", "elytra_glint", "lingering_potion_enchanted",
  "splash_potion_enchanted", "xp_bottle",
]);
aliases("entity_alphatest_one_sided", [
  "axolotl_limbs", "item_in_hand_entity_alphatest_one_sided_color",
]);
aliases("entity_change_color", ["sheep", "wolf"]);
aliases("entity_emissive", ["blaze_body", "glow_squid"]);
aliases("entity_emissive_alpha", [
  "blaze_head", "drowned", "enderman", "ghast", "magma_cube", "phantom", "spider",
]);
aliases("entity_emissive_alpha_one_sided", ["ender_dragon"]);
aliases("entity_emissive_layer_alpha_blend", ["warden_bioluminescent_layer"]);
aliases("entity_emissive_layer_alpha_test", ["breeze_eyes", "copper_golem_eyes", "creaking_eyes"]);
aliases("entity_glint", ["dragon_head_glint", "mob_head_glint", "shield_glint", "trident_glint"]);
aliases("entity_emissive_alpha", ["enderman_invisible", "phantom_invisible", "spider_invisible"], {
  "+defines": ["USE_ONLY_EMISSIVE"],
});
aliases("entity_alphatest", ["iron_golem", "villager_v2", "zombie_villager_v2"], { depthFunc: "LessEqual" });

export const entityMaterials = { materials };
