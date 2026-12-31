"""Renders the Handy models thumbnails: blender -b -P render_thumbs.py -- <dir with the original STLs> <output dir>

Transparent 320 px PNGs. Android: cwebp -q 88 -alpha_q 95 to composeApp/src/androidMain/res/drawable-nodpi/handy_<id>.webp. iOS: PNG in
iosApp/iosApp/Assets.xcassets/Handy/handy_<id>.imageset/.
"""
import math
import sys

import bpy
from mathutils import Vector

source, target = sys.argv[sys.argv.index("--") + 1:]


def shape(kind):
    if kind == "cube":
        bpy.ops.mesh.primitive_cube_add(size=20)
    elif kind == "cylinder":
        bpy.ops.mesh.primitive_cylinder_add(vertices=128, radius=10, depth=20)
    elif kind == "cone":
        bpy.ops.mesh.primitive_cone_add(vertices=128, radius1=10, radius2=0, depth=20)
    elif kind == "disc":
        bpy.ops.mesh.primitive_cylinder_add(vertices=128, radius=25, depth=3)
    elif kind == "torus":
        bpy.ops.mesh.primitive_torus_add(major_radius=15, minor_radius=5, major_segments=128, minor_segments=64)
    else:
        bpy.ops.wm.stl_import(filepath=f"{source}/{kind}.stl")


for kind in ("benchy", "voron-cube", "fdm-test", "orca-cube", "tolerance-test", "string-hell", "cube", "cylinder", "cone", "disc", "torus"):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    shape(kind)
    obj = bpy.context.object
    bpy.ops.object.shade_smooth_by_angle(angle=math.radians(30))
    material = bpy.data.materials.new("m")
    material.use_nodes = True
    bsdf = material.node_tree.nodes["Principled BSDF"]
    bsdf.inputs["Base Color"].default_value = (1.0, 0.32, 0.075, 1)  # app filament orange FF9A4D, linear
    bsdf.inputs["Roughness"].default_value = 0.6
    obj.data.materials.clear()
    obj.data.materials.append(material)

    corners = [obj.matrix_world @ Vector(c) for c in obj.bound_box]
    center = sum(corners, Vector()) / 8
    radius = max((c - center).length for c in corners)

    scene = bpy.context.scene
    camera = bpy.data.objects.new("camera", bpy.data.cameras.new("camera"))
    scene.collection.objects.link(camera)
    scene.camera = camera
    direction = Vector((0.75, -1.0, 0.7)).normalized()
    camera.location = center + direction * radius * 6
    camera.rotation_euler = (-direction).to_track_quat("-Z", "Y").to_euler()
    camera.data.type = "ORTHO"
    camera.data.clip_end = radius * 20
    bpy.context.view_layer.update()
    view = [camera.matrix_world.inverted() @ c for c in corners]
    xs, ys = [v.x for v in view], [v.y for v in view]
    camera.data.ortho_scale = max(max(xs) - min(xs), max(ys) - min(ys)) * 1.06
    shift = Vector(((max(xs) + min(xs)) / 2, (max(ys) + min(ys)) / 2, 0))
    camera.location += camera.matrix_world.to_3x3() @ shift

    for rotation, energy in (((0.75, 0.0, 0.1), 3.2), ((0.9, 0.0, 1.6), 1.2)):
        light = bpy.data.objects.new("sun", bpy.data.lights.new("sun", "SUN"))
        light.data.energy = energy
        light.data.angle = 0.3
        light.rotation_euler = rotation
        scene.collection.objects.link(light)
    scene.world = bpy.data.worlds.new("w")
    scene.world.use_nodes = True
    scene.world.node_tree.nodes["Background"].inputs[0].default_value = (1, 1, 1, 1)
    scene.world.node_tree.nodes["Background"].inputs[1].default_value = 0.45

    scene.render.engine = "CYCLES"
    scene.cycles.samples = 64
    scene.cycles.use_denoising = True
    scene.render.film_transparent = True
    scene.view_settings.view_transform = "Standard"
    scene.render.resolution_x = scene.render.resolution_y = 320
    scene.render.image_settings.file_format = "PNG"
    scene.render.image_settings.color_mode = "RGBA"
    scene.render.filepath = f"{target}/handy_{kind.replace('-', '_')}.png"
    bpy.ops.render.render(write_still=True)
