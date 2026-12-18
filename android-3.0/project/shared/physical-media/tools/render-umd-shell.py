"""Bake the fixed UMD caddy for Android's flat views, immediately after umd_asset()."""
import bpy
import math

def render_shell(output):
    scene = bpy.context.scene
    scene.render.engine = 'CYCLES'
    scene.cycles.samples = 16
    scene.render.film_transparent = True
    scene.render.resolution_x = scene.render.resolution_y = 512
    scene.render.resolution_percentage = 100
    scene.render.image_settings.file_format = 'PNG'
    scene.render.image_settings.color_mode = 'RGBA'
    scene.view_settings.view_transform = 'Standard'
    world = bpy.data.worlds.new('UMD softbox')
    scene.world = world
    world.use_nodes = True
    sky = world.node_tree.nodes.get('Background')
    sky.inputs['Color'].default_value = (1, 1, 1, 1)
    sky.inputs['Strength'].default_value = .9

    # Cut the annulus out of the render. The host places each release's print
    # behind it, while the plain centre cap stays in front.
    cut = bpy.data.materials.new('label aperture')
    cut.use_nodes = True
    nodes = cut.node_tree.nodes
    cut.node_tree.links.new(nodes.new('ShaderNodeHoldout').outputs[0], nodes.get('Material Output').inputs['Surface'])
    bpy.data.objects['media_label'].data.materials[0] = cut
    camera = bpy.data.cameras.new('face camera')
    obj = bpy.data.objects.new('face camera', camera)
    scene.collection.objects.link(obj)
    obj.location = (0, -.20, 0)
    obj.rotation_euler.x = math.pi/2
    camera.type = 'ORTHO'
    camera.ortho_scale = .0635
    camera.clip_start = .001
    scene.camera = obj
    scene.render.filepath = str(output)
    bpy.ops.render.render(write_still=True)
