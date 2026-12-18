import { MeshBasicMaterial } from 'three';

// The waiting pass of shelf-ink.mat, using the same two-channel insert as the native shelf.
export function shelfInk(map) {
  const material = new MeshBasicMaterial({ map, toneMapped: false });
  const sweep = { value: 0 };
  material.onBeforeRender = () => { sweep.value = (performance.now() % 1800) / 1800; };
  material.onBeforeCompile = shader => {
    shader.uniforms.sweep = sweep;
    shader.uniforms.aspect = { value: map.image.width / map.image.height };
    shader.fragmentShader = `
      uniform float sweep;
      uniform float aspect;
      float inkCoverage(float darkness, vec2 grid, float footprint) {
        float radius = 0.735 * pow(darkness, 0.67);
        float distanceToDot = length(fract(grid + 0.5) - 0.5);
        float edge = clamp(0.5 * footprint, 0.025, 0.4);
        float dotInk = 1.0 - smoothstep(radius - edge, radius + edge, distanceToDot);
        dotInk *= smoothstep(0.0, 0.05, darkness);
        return mix(dotInk, darkness, smoothstep(0.48, 1.1, footprint));
      }
    ` + shader.fragmentShader.replace('#include <map_fragment>', `
      vec2 sheet = mat2(0.961, -0.276, 0.276, 0.961) * (vMapUv * vec2(aspect, 1.0));
      float footprint = max(length(dFdx(sheet)), length(dFdy(sheet)));
      vec2 insert = sqrt(texture2D(map, vMapUv).rg);
      float mask = inkCoverage(1.0 - insert.r, sheet * 87.2, footprint * 87.2);
      mask = max(mask, insert.r - insert.g);
      float offset = vMapUv.y + 0.06 * (vMapUv.x - 0.5) - mix(-0.2, 1.2, sweep);
      float band = 1.0 - smoothstep(0.0, 0.15, abs(offset));
      float screen = inkCoverage(0.23 * band, sheet * 62.0, footprint * 62.0);
      vec3 stock = mix(vec3(175.0, 206.0, 175.0), vec3(117.0, 169.0, 147.0), screen);
      vec3 ink = mix(vec3(22.0, 77.0, 67.0), vec3(67.0, 128.0, 107.0), band);
      diffuseColor = sRGBTransferEOTF(vec4(mix(stock, ink, mask) / 255.0, 1.0));
    `);
  };
  return material;
}
