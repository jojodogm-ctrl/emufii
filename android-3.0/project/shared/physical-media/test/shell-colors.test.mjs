import assert from 'node:assert/strict';
import test from 'node:test';
import { Color, Group, Mesh, MeshStandardMaterial, Texture } from 'three';
import { caseShellMaterials, cartridgeShellPainter, shellPainter } from '../src/shell-colors.js';

function mesh(parent, name, options) {
  const part = new Mesh(undefined, new MeshStandardMaterial(options));
  part.material.name = name;
  parent.add(part);
  return part;
}

test('a recolored box keeps its print and leaves other instances at their original color', () => {
  const original = new Group();
  const shell = mesh(original, 'frosted_shell', { color: 0xf1f3f5, opacity: .48, transparent: true });
  const print = mesh(original, 'artwork_front', { map: new Texture() });
  const copy = original.clone();
  const paint = shellPainter(copy, caseShellMaterials('switch-retail'), { clone: true });

  paint(0x417CCA);
  assert.equal(copy.children[0].material.color.getHex(), 0x417CCA);
  assert.equal(copy.children[0].material.opacity, .48);
  assert.equal(shell.material.color.getHex(), 0xf1f3f5);
  assert.equal(copy.children[1].material, print.material);

  paint(null);
  assert.ok(copy.children[0].material.color.equals(new Color(0xf1f3f5)));
});

test('a cartridge recolor only changes plastic', () => {
  const cartridge = new Group();
  const shell = mesh(cartridge, 'n64_ABS', { color: 0x999999 });
  const contacts = mesh(cartridge, 'gold_edge_contacts', { color: 0xd7a747 });
  const label = mesh(cartridge, 'media_label', { map: new Texture() });
  const paint = cartridgeShellPainter(cartridge, 'n64');

  paint(0xD63D52);
  assert.equal(shell.material.color.getHex(), 0xD63D52);
  assert.equal(contacts.material.color.getHex(), 0xd7a747);
  assert.ok(label.material.color.equals(new Color(0xffffff)));
  assert.ok(label.material.map);

  paint(null);
  assert.equal(shell.material.color.getHex(), 0x999999);
});
