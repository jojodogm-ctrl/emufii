"""Build PAL Game Boy and Game Boy Advance cartons and Game Paks in Blender.

Run build(models_dir, blends_dir) in an isolated scene. The model coordinates
are in millimetres, with +Y upright and +Z toward the printed front.
"""

import math
from pathlib import Path
import runpy

import bpy
from mathutils import Quaternion

from_cardboard = runpy.run_path(str(Path(__file__).with_name('blender-cardboard.py')))
band = from_cardboard['band']
bco = from_cardboard['bco']
bevel = from_cardboard['bevel']
block = from_cardboard['block']
carton_shell = from_cardboard['carton_shell']
clear = from_cardboard['clear']
crease = from_cardboard['crease']
empty = from_cardboard['empty']
export = from_cardboard['export']
label = from_cardboard['label']
mark = from_cardboard['mark']
mat = from_cardboard['mat']
mesh = from_cardboard['mesh']
panel = from_cardboard['panel']
paper_material = from_cardboard['paper_material']
plate = from_cardboard['plate']
rect = from_cardboard['rect']

TRAY_BOTTOM = -7.8
TRAY_TOP = 8.2
POCKET_FLOOR = -4.25
STOCK = .43
FORMATS = {
    'gb': {'tray': 116, 'pocket': (66, 70), 'card': (57, 65.5, 7.5), 'notice': (85, 115)},
    'gba': {'tray': 119, 'pocket': (71, 45), 'card': (60, 35, 8), 'notice': (113, 115)},
}


def stock():
    coated = paper_material('insert_white_coated_paperboard', (.92, .91, .87))
    reverse = paper_material('insert_pale_grey_reverse', (.68, .665, .635))
    edge = mat('insert_compressed_scoring', (.73, .70, .65), .92)
    return coated, reverse, edge


def scored_segment(parent, a, b, material, dash=2.5, gap=.9):
    length = math.dist(a, b)
    position = .6
    while position + dash + .3 < length:
        start = tuple(x + (y - x) * position / length for x, y in zip(a, b))
        finish = tuple(x + (y - x) * (position + dash) / length for x, y in zip(a, b))
        crease(parent, start, finish, material)
        position += dash + gap


def oriented(points, sign):
    mirrored = [(x, sign * y, z) for x, y, z in points]
    return mirrored if sign > 0 else mirrored[::-1]


def stock_plate(name, parent, outline, holes, z, coated, reverse):
    result = plate(name, parent, outline, z, STOCK, coated, holes)
    result.data.materials.append(reverse)
    uv = result.data.uv_layers.new(name='UVMap')
    for face in result.data.polygons:
        face.material_index = 0 if face.normal.y > .5 else 1
        for index in face.loop_indices:
            vertex = result.data.vertices[result.data.loops[index].vertex_index].co
            uv.data[index].uv = (vertex.x * 8 + .5, vertex.z * 8 + .5)
    return result


def insert_returns(parent, half, coated, reverse):
    # The white folded backs meet at a narrow centre seam. Edge notches and
    # the internal cut-outs leave the supporting paper legs visible.
    for sign in (-1, 1):
        outline = [(-half + 2, .5), (half - 2, .5), (half - 2, 8), (half, 11),
                   (half, half), (half * .38, half), (half * .38, half - 22),
                   (half * .15, half - 22), (half * .15, half),
                   (-half * .15, half), (-half * .15, half - 22),
                   (-half * .38, half - 22), (-half * .38, half),
                   (-half, half), (-half, 11), (-half + 2, 8)]
        holes = [
            [(side * x, sign * y) for x, y in
             [(half - 10, 10), (half - 24, 10), (half - 24, 23),
              (half - 19, 28), (half - 10, 28)]]
            for side in (-1, 1)
        ]
        # Side loops and the outer boundary must be counter-clockwise for plate().
        holes[1 if sign > 0 else 0].reverse()
        shape = [(x, sign * y) for x, y in outline]
        stock_plate('rear_folded_return', parent, shape if sign > 0 else shape[::-1],
                    holes, TRAY_BOTTOM, coated, reverse)


def centered_insert(tray, key):
    details = FORMATS[key]
    half = details['tray'] / 2
    width, height = details['pocket']
    die = empty('die_cut_insert', tray)
    if key == 'gba':
        # The two side access channels of the GB die turn with the GBA die,
        # running vertically above and below the horizontal Game Pak.
        die.rotation_euler.y = -math.pi / 2
        width, height = height, width
    slot_x, slot_y = width / 2, height / 2
    channel = 10.5
    coated, reverse, seam = stock()
    insert_returns(die, half, coated, reverse)

    # Continuous board across the cartridge floor and the open finger channels.
    floor = [(-half + 2, -channel), (-slot_x + 1, -channel),
             (-slot_x + 1, -slot_y + 1.5), (slot_x - 1, -slot_y + 1.5),
             (slot_x - 1, -channel), (half - 2, -channel),
             (half - 2, channel), (slot_x - 1, channel),
             (slot_x - 1, slot_y - 1.5), (-slot_x + 1, slot_y - 1.5),
             (-slot_x + 1, channel), (-half + 2, channel)]
    panel('cart_and_finger_channel_floor', die,
          [(x, y, POCKET_FLOOR) for x, y in floor], coated, reverse, STOCK)

    for sign in (-1, 1):
        face = [(-half, channel + 1), (-slot_x - 2, channel + 1),
                (-slot_x, channel + 2.3), (-slot_x, slot_y),
                (slot_x, slot_y), (slot_x, channel + 2.3),
                (slot_x + 2, channel + 1), (half, channel + 1),
                (half, half), (-half, half)]
        panel('coated_U_shaped_face', die, oriented([(x, y, TRAY_TOP) for x, y in face], sign),
              coated, reverse, STOCK)
        end_wall = [(-half, half, TRAY_BOTTOM), (-half, half, TRAY_TOP),
                    (half, half, TRAY_TOP), (half, half, TRAY_BOTTOM)]
        panel('folded_outer_end_wall', die, oriented(end_wall, sign), coated, reverse, STOCK)
        pocket_wall = [(-slot_x, slot_y, TRAY_TOP), (-slot_x + 1, slot_y - 1.5, POCKET_FLOOR),
                       (slot_x - 1, slot_y - 1.5, POCKET_FLOOR), (slot_x, slot_y, TRAY_TOP)]
        panel('folded_pocket_end', die, oriented(pocket_wall, sign), coated, reverse, STOCK)
        for side in (-1, 1):
            outside = [(side * half, channel + 1, TRAY_TOP), (side * half, channel + 3, TRAY_BOTTOM),
                       (side * half, half, TRAY_BOTTOM), (side * half, half, TRAY_TOP)]
            pocket = [(side * slot_x, channel + 2.3, TRAY_TOP), (side * (slot_x - 1), channel + .4, POCKET_FLOOR),
                      (side * (slot_x - 1), slot_y - 1.5, POCKET_FLOOR), (side * slot_x, slot_y, TRAY_TOP)]
            shoulder = [(side * (slot_x + 2), channel + 1, TRAY_TOP),
                        (side * half, channel + 1, TRAY_TOP),
                        (side * (half - 2), channel, POCKET_FLOOR),
                        (side * (slot_x - 1), channel, POCKET_FLOOR)]
            for name, wall in [('folded_outer_side', outside), ('folded_pocket_side', pocket),
                               ('folded_finger_channel_shoulder', shoulder)]:
                coated_face_out = side < 0 if name == 'folded_pocket_side' else side > 0
                panel(name, die, oriented(wall if coated_face_out else wall[::-1], sign),
                      coated, reverse, STOCK)
            scored_segment(die, (side * (slot_x + 3), sign * (channel + 1.3), TRAY_TOP + .025),
                           (side * (half - 2), sign * (channel + 1.3), TRAY_TOP + .025), seam)


def cartridge(key):
    width, height, depth = FORMATS[key]['card']
    root = empty(key + '_cartridge')
    root['dimensionsMm'] = {'width': width, 'height': height, 'depth': depth}
    root['contactCount'] = 32
    advance = key == 'gba'
    shell = mat('moulded_charcoal_ABS' if advance else 'moulded_grey_ABS',
                (.105, .102, .098) if advance else (.46, .465, .45), .49)
    seam = mat('recessed_shell_joint', (.054, .052, .05) if advance else (.23, .235, .22), .55)
    badge = mat('moulded_relief', (.086, .084, .08) if advance else (.41, .416, .40), .55)
    if advance:
        outline = [(-26.9, -17.5), (26.9, -17.5), (28, -16.3), (28, 7),
                   (28.7, 8.6), (30, 10), (30, 15.6), (28.2, 17.1),
                   (17, 17.5), (-17, 17.5), (-28.2, 17.1), (-30, 15.6),
                   (-30, 10), (-28.7, 8.6), (-28, 7), (-28, -16.3)]
        label_y, label_size, badge_y = -1.6, (43, 22), 13.2
        rail_width, grip_y, screw_y = 50, 12, 13.1
    else:
        outline = [(-27.3, -32.75), (27.3, -32.75), (28.5, -31.55),
                   (28.5, 29.45), (24.7, 29.45), (23.5, 30.25), (23.5, 32.75),
                   (-26.6, 32.75), (-28.5, 31), (-28.5, -31.55)]
        label_y, label_size, badge_y = -3.2, (42, 37), 20.3
        rail_width, grip_y, screw_y = 50, 23, -14.5

    # Upper face has a real label recess; the connector mouth is open between
    # the two side rails beneath the separate front and back mouldings.
    raised_z = depth / 2
    label_outline = rect(0, label_y, label_size[0] + .65, label_size[1] + .65, 1.45)
    badge_width = 47 if advance else 49
    badge_outline = rect(0, badge_y, badge_width, 5.8 if advance else 8.9, 2.3)
    front = plate('front_shell_with_insets', root, outline, raised_z - 1.1,
                  1.1, shell, [label_outline, badge_outline])
    bevel(front, .16, 2)
    label(root, 0, label_y, *label_size, raised_z - .28, r=1 if advance else 1.5)
    plate('label_recess_floor', root, label_outline, raised_z - .88, .43, seam)
    plate('engraving_recess_floor', root, badge_outline, raised_z - .75, .37, badge)
    arrow_y = -14.1 if advance else -26.5
    arrow = [(-1.6, arrow_y + .8), (0, arrow_y - .9), (1.6, arrow_y + .8)]
    plate('insertion_arrow', root, arrow, raised_z + .015, .04, badge)

    screw_outline = rect(0, screw_y, 4.8, 4.8, 2.2)
    rear = plate('rear_shell_with_fastener_well', root, outline, -raised_z, .92, shell, [screw_outline])
    bevel(rear, .16, 2)
    screw_mount = empty('fastener', root)
    screw_mount.rotation_euler.z = math.pi
    plate('screw_recess_base', screw_mount, screw_outline, raised_z - 1.1, .32, seam)
    steel = mat('steel_fastener', (.26, .245, .22), .38, .66)
    screw_head = [(1.45 * math.cos(i * math.pi / 12), screw_y + 1.45 * math.sin(i * math.pi / 12))
                  for i in range(24)]
    drive = []
    points = 3 if advance else 6
    for point in range(points * 2):
        angle = math.pi * point / points
        radius = .75 if point % 2 == 0 else .31
        drive.append((radius * math.cos(angle), screw_y + radius * math.sin(angle)))
    plate('triwing_screw' if advance else 'gamebit_screw',
          screw_mount, screw_head, raised_z - .77, .32, steel, [drive])
    witness = [(1.1 * math.cos(i * math.pi / 8), 1.1 * math.sin(i * math.pi / 8))
               for i in range(16)]
    plate('moulding_witness', screw_mount, witness, raised_z + .015, .04, badge)
    if advance:
        mark('MODEL NO. AGB-002', screw_mount, 0, 7.6, raised_z + .015, 1.55, shell)
    else:
        mark('MADE IN JAPAN', screw_mount, 0, 23.5, raised_z + .015, 2.05, shell)
        mark('PAT. PEND.', screw_mount, 0, 20.4, raised_z + .015, 1.6, shell)

    lip = [(rail_width / 2, -height / 2)] + outline[1:] + [outline[0], (-rail_width / 2, -height / 2)]
    lip = [(x * .986, y + .2 if y == -height / 2 else y) for x, y in lip]
    band('sidewall_rear_shell', root, lip, .8, -raised_z + .34, raised_z - .43, shell)
    band('sidewall_front_shell', root, lip, .8, .08, raised_z - .42, shell)
    band('two_shell_joint_line', root, lip, .68, -.085, .17, seam)
    for sign in (-1, 1):
        for ridge in range(3 if advance else 4):
            block('thumb_grip_rib', root, sign * (26.3 if advance else 26.1),
                  grip_y - ridge * 1.3, 3.15, .49, raised_z - .22, .24, .2, badge)
    if not advance:
        for ridge in range(7):
            block('lower_rear_grip', screw_mount, 0, -19 - ridge * 1.16, 37, .5,
                  raised_z - .1, .10, .22, badge)

    pcb = mat('connector_pcb', (.10, .20, .085), .73)
    gold = mat('hard_gold_contact', (.61, .40, .13), .27, .75)
    pitch = 1.5
    connector_y = -height / 2 + 4.35
    block('card_edge_board', root, 0, connector_y + 1.2, pitch * 32 + 1.2, 8.9,
          -.45, .8, .62, pcb)
    for pin in range(32):
        contact_y = connector_y - (.26 if pin in (0, 31) else 0)
        block('connector_contact', root, (pin - 15.5) * pitch, contact_y, .83, 4.1,
              .35, .035, .13, gold)
    return root


def end_aligned_insert(parent):
    coated, reverse, seam = stock()
    half = 58
    slot = 33
    pocket_top = 13
    floor = -6.55
    face = [(-half, -half), (-slot, -half), (-slot, pocket_top), (slot, pocket_top),
            (slot, -half), (half, -half), (half, half), (-half, half)]
    panel('end_aligned_white_face', parent, [(x, y, TRAY_TOP) for x, y in face], coated, reverse, STOCK)
    panel('open_end_pocket_floor', parent,
          [(-slot, -half, floor), (slot, -half, floor), (slot, pocket_top - 1, floor),
           (-slot, pocket_top - 1, floor)], coated, reverse, STOCK)
    panel('open_end_pocket_wall', parent,
          [(-slot, pocket_top, TRAY_TOP), (-slot, pocket_top - 1, floor),
           (slot, pocket_top - 1, floor), (slot, pocket_top, TRAY_TOP)], coated, reverse, STOCK)
    panel('cardboard_return', parent,
          [(half, -half, TRAY_BOTTOM), (-half, -half, TRAY_BOTTOM), (-half, half, TRAY_BOTTOM),
           (half, half, TRAY_BOTTOM)], coated, reverse, STOCK)
    panel('closed_end_wall', parent,
          [(-half, half, TRAY_BOTTOM), (-half, half, TRAY_TOP),
           (half, half, TRAY_TOP), (half, half, TRAY_BOTTOM)], coated, reverse, STOCK)
    for x, height, limit in [(half, TRAY_BOTTOM, half), (slot, floor, pocket_top)]:
        for side in (-1, 1):
            wall = [(side * x, -half, TRAY_TOP), (side * x, -half, height),
                    (side * x, limit, height), (side * x, limit, TRAY_TOP)]
            outward = side > 0 if x == half else side < 0
            panel('folded_insert_wall', parent, wall if outward else wall[::-1], coated, reverse, STOCK)
            crease(parent, (side * x, -half, TRAY_TOP), (side * x, limit, TRAY_TOP), seam)


def blister_insert(parent):
    # The clear formed tray holds the original translucent dust case in a
    # central rectangular pocket, with rounded access wells above and below.
    pet = mat('clear_thermoformed_plastic', (.91, .95, .96), .19, alpha=.34)
    properties = pet.node_tree.nodes.get('Principled BSDF').inputs
    properties['Transmission Weight'].default_value = .95
    properties['IOR'].default_value = 1.52
    lip = rect(0, 0, 116, 116, 5)
    pocket = [(31.5, 33), (29.5, 36.5), (11.8, 36.5), (11.8, 44),
              (9.7, 49), (5.6, 51.8), (0, 52.8), (-5.6, 51.8),
              (-9.7, 49), (-11.8, 44), (-11.8, 36.5), (-29.5, 36.5), (-31.5, 33)]
    pocket += [(-x, -y) for x, y in pocket]
    plate('formed_blister_deck', parent, lip, 6.6, .35, pet, [pocket])
    bottom = [(x * .955, y * .953) for x, y in pocket]
    rim_vertices = [(x, y, 6.7) for x, y in pocket] + [(x, y, -4.2) for x, y in bottom]
    count = len(pocket)
    walls = [(point, (point + 1) % count, (point + 1) % count + count, point + count)
             for point in range(count)]
    pocket_wall = mesh('moulded_clear_pocket_walls', parent, rim_vertices, walls, pet, smooth=True)
    solid = pocket_wall.modifiers.new('thermoformed film gauge', 'SOLIDIFY')
    solid.thickness = .00035
    plate('clear_dust_case_bed', parent, bottom, -4.5, .37, pet)
    for width in (113, 109):
        band('formed_perimeter_stiffener', parent, rect(0, 0, width, width, 4),
             .58, 6.92, .56, pet, closed=True)
    for side in (-1, 1):
        band('formed_side_stiffener', parent, [(side * 43, -43), (side * 45, -41),
                                               (side * 45, 41), (side * 43, 43)],
             1.4, 6.93, .94, pet)


def save_insert_variants(path):
    clear()
    scene = bpy.context.scene
    scene.timeline_markers.clear()
    scene.frame_end = 1
    scene.frame_set(1)
    scene.name = 'Game Boy alternate retail inlays'
    end_aligned_insert(empty('PAL folded carton — end-aligned', loc=(-68, 0, 0)))
    blister_insert(empty('Early formed clear blister', loc=(68, 0, 0)))
    set_review_view((0, 0, 0), .34)
    bpy.ops.wm.save_as_mainfile(filepath=str(path), compress=True, copy=True)


def set_review_view(location, distance):
    scene = bpy.context.scene
    scene.unit_settings.system = 'METRIC'
    scene.unit_settings.length_unit = 'MILLIMETERS'
    for screen in bpy.data.screens:
        for area in screen.areas:
            if area.type != 'VIEW_3D':
                continue
            view = area.spaces.active
            view.clip_start = .0001
            view.shading.color_type = 'MATERIAL'
            view.shading.show_cavity = True
            view.region_3d.view_rotation = Quaternion((1, 0, 0), math.radians(72))
            view.region_3d.view_location = location
            view.region_3d.view_distance = distance


def save_review(path, key, tray, cart_home):
    cart = cartridge(key)
    cart.name = 'review_Game_Pak'
    moments = [
        (1, 0, 0, 0, 0, 0),
        (10, math.pi / 2, 0, 0, 0, 0),
        (28, math.pi / 2, 2.05, 1.72, 0, 0),
        (56, math.pi / 2, 2.05, 1.72, 133, 0),
        (80, math.pi / 2, 2.05, 1.72, 133, 32),
    ]
    tuck = bpy.data.objects['carton_tuck']
    flap = bpy.data.objects['carton_flap']
    upper = bpy.data.objects['dust_upper']
    lower = bpy.data.objects['dust_lower']
    for frame, tuck_angle, flap_angle, dust, travel, lift in moments:
        for part, axis, angle in [(tuck, 2, tuck_angle), (flap, 2, flap_angle),
                                  (upper, 1, dust), (lower, 1, -dust)]:
            part.rotation_euler[axis] = angle
            part.keyframe_insert(data_path='rotation_euler', index=axis, frame=frame)
        tray.location = bco((0, travel, 0))
        cart.location = bco((0, travel, cart_home + lift))
        for part in (tray, cart):
            part.keyframe_insert(data_path='location', frame=frame)
    scene = bpy.context.scene
    scene.frame_start, scene.frame_end = 1, 80
    scene.timeline_markers.clear()
    for frame, name in [(1, 'Carton closed'), (28, 'Flaps open'), (56, 'Tray extracted'), (80, 'Game Pak lifted')]:
        scene.timeline_markers.new(name, frame=frame)
    scene.frame_set(56)
    set_review_view((0, 0, .066), .40)
    bpy.ops.wm.save_as_mainfile(filepath=str(path), compress=True, copy=True)


def build(models_dir, blends_dir):
    models_dir = Path(models_dir)
    blends_dir = Path(blends_dir)
    models_dir.mkdir(exist_ok=True, parents=True)
    blends_dir.mkdir(exist_ok=True, parents=True)
    for key, details in FORMATS.items():
        clear()
        cartridge(key)
        export(models_dir, key + '-card')
        clear()
        bpy.context.scene.frame_set(1)
        root, tray, _, _, _ = carton_shell(key, 125, 125, 25, 'top')
        bpy.context.scene.name = 'Game Boy retail carton' if key == 'gb' else 'Game Boy Advance retail carton'
        centered_insert(tray, key)
        cart_home = POCKET_FLOOR + details['card'][2] / 2 + .045
        root['mediaHomeM'] = [0, 0, cart_home * .001]
        root['insertDimensionsMm'] = {'width': details['tray'], 'height': details['tray'], 'depth': 16}
        root['pocketDimensionsMm'] = {'width': details['pocket'][0], 'height': details['pocket'][1]}
        empty('case_lid', tray, (0, 0, TRAY_BOTTOM - 1.3))
        root['booklet'] = {'center': [0, 0, 0], 'size': [n * .001 for n in details['notice']],
                           'thickness': .0012, 'cover': 1}
        export(models_dir, key + '-carton')
        save_review(blends_dir / (key + '-carton.blend'), key, tray, cart_home)
    save_insert_variants(blends_dir / 'gb-alt-inlays.blend')
