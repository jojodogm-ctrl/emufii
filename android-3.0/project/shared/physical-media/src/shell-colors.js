import { Color } from 'three';

const cardboard = ['black_carton_print', 'coated_cardboard', 'compressed_fold'];
const cases = {
  'nes-carton': cardboard,
  'snes-carton': cardboard,
  'n64-carton': cardboard,
  'gb-carton': cardboard,
  'gba-carton': ['gba_silver_print', ...cardboard],
  'ds-eu': ['translucent_polypropylene', 'thick_polypropylene', 'frosted_exterior_edges', 'moulded_raised_markings'],
  '3ds-oem': ['white_polypropylene', 'moulded_relief'],
  'switch-retail': ['frosted_shell', 'edge'],
  'ps2-pal': ['ps2_blue_polypropylene', 'ps2_polished_edges'],
  'gc-retail': ['black polypropylene', 'fine grained finger relief', 'polished moulded lip', 'satin tool engraving'],
  'wii-retail': ['white polypropylene', 'moulded edges'],
  'wiiu-retail': ['blue polypropylene', 'moulded edges'],
  'psp-retail': ['frosted polypropylene', 'moulded edges'],
  jewel: ['case_body_plastic', 'cd_glass_clear_x'],
};

const cartridges = {
  nes: ['NESCartridge'],
  snes: ['snes_PAL_ABS', 'shell_join', 'recessed_plastic'],
  n64: ['n64_ABS'],
  gb: ['moulded_grey_ABS', 'moulded_relief', 'recessed_shell_joint'],
  gba: ['moulded_charcoal_ABS', 'moulded_relief', 'recessed_shell_joint'],
  ds: ['DefaultMaterial'],
  '3ds': ['ctr005_white_polycarbonate', 'recessed_moulding', 'ultrasonic_weld_seam'],
  switch: ['graphite'],
  card: ['shell'],
};

export function caseShellMaterials(model) {
  return cases[model] || (model?.startsWith('retail-') ? ['shell'] : []);
}

export function shellPainter(root, names, { clone = false, ds = false } = {}) {
  const materials = new Map();
  root.traverse(mesh => {
    if (!mesh.isMesh) return;
    const paintable = original => {
      if (!original?.color || !names.includes(original.name)) return original;
      if (!materials.has(original)) {
        const material = clone ? original.clone() : original;
        const source = material.color.clone();
        const tint = ds && material.metalnessMap ? dsTint(material) : null;
        materials.set(original, { material, source, tint });
      }
      return materials.get(original).material;
    };
    mesh.material = Array.isArray(mesh.material) ? mesh.material.map(paintable) : paintable(mesh.material);
  });
  return rgb => {
    const custom = Number.isInteger(rgb) && rgb >= 0 && rgb <= 0xffffff;
    const color = custom ? new Color(rgb) : null;
    for (const { material, source, tint } of materials.values()) {
      if (tint) {
        tint.amount.value = custom ? 1 : 0;
        if (color) tint.color.value.copy(color);
      } else {
        material.color.copy(color || source);
        if (color && material.userData.authoredTranslucency) material.color.multiply(source);
      }
    }
  };
}

export function cartridgeShellPainter(root, media, options) {
  return shellPainter(root, cartridges[media] || [], { ...options, ds: media === 'ds' });
}

function dsTint(material) {
  const color = { value: new Color() };
  const amount = { value: 0 };
  // The DS card bakes the contacts and the plastic into the same PBR textures.
  material.onBeforeCompile = shader => {
    shader.uniforms.shellColor = color;
    shader.uniforms.shellAmount = amount;
    shader.fragmentShader = shader.fragmentShader
      .replace('#include <common>', '#include <common>\nuniform vec3 shellColor;\nuniform float shellAmount;')
      .replace('#include <metalnessmap_fragment>', `#include <metalnessmap_fragment>
        float shellMask = 1.0 - smoothstep(0.15, 0.6, metalnessFactor);
        float detail = dot(diffuseColor.rgb, vec3(0.2126, 0.7152, 0.0722));
        diffuseColor.rgb = mix(diffuseColor.rgb, shellColor * mix(0.65, 1.0, detail), shellMask * shellAmount);`);
  };
  return { color, amount };
}
