import * as T from 'three';
import sharp from 'sharp';

// Eight independent strips (tray/lid × four edges). Coordinates are in the
// panel's own millimetres, so the blurred image travels with its hinge.
const width = 320, rows = 32, span = 150, height = 16, bottom = -3;

export function splitWall(geometry, centreX, panel) {
  const source = geometry.index ? geometry.toNonIndexed() : geometry;
  const { position, normal, uv } = source.attributes;
  const parts = [[], []], normals = [[], []], uvs = [[], []];
  const a = new T.Vector3(), b = new T.Vector3(), c = new T.Vector3();
  for (let i = 0; i < position.count; i += 3) {
    a.fromBufferAttribute(position, i);
    b.fromBufferAttribute(position, i + 1);
    c.fromBufferAttribute(position, i + 2);
    const x = (a.x + b.x + c.x) / 3 - centreX, y = (a.y + b.y + c.y) / 3;
    const n = b.sub(a).cross(c.sub(a)).normalize();
    const end = Math.abs(n.y) > Math.abs(n.x);
    // Exclude the interior face of the wall, horizontal lips and notch returns.
    const outside = end ? Math.abs(y) > 56 && n.y * Math.sign(y) > .70 : Math.abs(x) > 59 && n.x * Math.sign(x) > .70;
    const part = Number(outside), edge = end ? (y > 0 ? 0 : 1) : (x > 0 ? 2 : 3);
    for (let j = i; j < i + 3; j++) {
      const px = position.getX(j), py = position.getY(j), pz = position.getZ(j);
      parts[part].push(px, py, pz);
      normals[part].push(normal.getX(j), normal.getY(j), normal.getZ(j));
      if (outside) {
        const strip = panel * 4 + edge;
        uvs[part].push(.5 + (end ? px - centreX : py) / span, (strip + (pz - bottom) / height) / 8);
      } else {
        uvs[part].push(uv.getX(j), uv.getY(j));
      }
    }
  }
  return parts.map((coordinates, i) => new T.BufferGeometry()
    .setAttribute('position', new T.Float32BufferAttribute(coordinates, 3))
    .setAttribute('normal', new T.Float32BufferAttribute(normals[i], 3))
    .setAttribute('uv', new T.Float32BufferAttribute(uvs[i], 2)));
}

// Project the actual latches and ribs, then diffuse their shadows in the plane
// of the outer wall. Distant shapes spread farther than those touching the resin.
// The native shelf gets this optical detail even without screen-space refraction.
export async function bakeEdgeDiffusion(panels) {
  const atlas = Buffer.alloc(width * rows * 8 * 3);
  const ray = new T.Raycaster(), intersections = [];
  const probe = new T.MeshBasicMaterial({ side: T.DoubleSide });
  ray.far = 38;
  for (const [panel, { centreX, parts }] of panels.entries()) {
    const meshes = parts.map(geometry => {
      geometry.computeBoundingBox();
      return new T.Mesh(geometry, probe);
    });
    for (let edge = 0; edge < 4; edge++) {
      const end = edge < 2, sign = edge % 2 === 0 ? 1 : -1;
      const origin = sign * ((end ? 61 : 67.5) + 1);
      ray.ray.direction.set(end ? 0 : -sign, end ? -sign : 0, 0);
      const near = Buffer.alloc(width * rows), far = Buffer.alloc(width * rows);
      for (let pixel = 0; pixel < near.length; pixel++) {
        const u = ((pixel % width + .5) / width - .5) * span;
        const z = bottom + (Math.floor(pixel / width) + .5) * height / rows;
        ray.ray.origin.set(centreX + (end ? u : origin), end ? origin : u, z);
        intersections.length = 0;
        ray.intersectObjects(meshes, false, intersections);
        if (!intersections.length) continue;
        const depth = Math.max(0, intersections[0].distance - 1);
        const contact = Math.exp(-depth / 6), density = 218 * Math.exp(-depth / 20);
        near[pixel] = Math.round(contact * density);
        far[pixel] = Math.round((1 - contact) * density);
      }
      const diffuse = (pixels, sigma) => sharp(pixels, { raw: { width, height: rows, channels: 1 } })
        .blur(sigma).greyscale().raw().toBuffer();
      const [contact, distant] = await Promise.all([diffuse(near, 3.4), diffuse(far, 7.2)]);
      const offset = (panel * 4 + edge) * width * rows;
      for (let i = 0; i < width * rows; i++) {
        const light = Math.round(249 - .46 * (contact[i] + distant[i]));
        atlas.fill(light, (offset + i) * 3, (offset + i + 1) * 3);
      }
    }
  }
  probe.dispose();
  return sharp(atlas, { raw: { width, height: 8 * rows, channels: 3 } }).png().toBuffer();
}
