import bpy, bmesh, math, os, sys
from mathutils import Vector, Matrix, Quaternion
OUT = sys.argv[sys.argv.index('--') + 1]
FR = 16
bpy.ops.wm.read_factory_settings(use_empty=True)
sc = bpy.context.scene
sc.frame_start, sc.frame_end = 1, FR
def mat(name, base, rough, sub=0.0, subcol=(0.6, 0.05, 0.05), sheen=0.0, alpha=1.0):
    m = bpy.data.materials.new(name); m.use_nodes = True
    b = next(n for n in m.node_tree.nodes if n.type == 'BSDF_PRINCIPLED')
    b.inputs['Base Color'].default_value = (*base, 1); b.inputs['Roughness'].default_value = rough
    for k, v in (('Subsurface Weight', sub), ('Sheen Weight', sheen), ('Alpha', alpha)):
        if k in b.inputs: b.inputs[k].default_value = v
    if 'Subsurface Radius' in b.inputs: b.inputs['Subsurface Radius'].default_value = subcol
    if 'Sheen Tint' in b.inputs:
        try: b.inputs['Sheen Tint'].default_value = (0.5, 0.35, 0.3, 1)
        except Exception: pass
    return m
FUR = mat('fur', (0.018, 0.012, 0.011), 0.9, sheen=0.35)
SKIN = mat('membrane', (0.045, 0.016, 0.016), 0.6, sub=0.3)
BONE = mat('bone', (0.06, 0.035, 0.03), 0.5)
EYE = mat('eye', (0.01, 0.0, 0.0), 0.05)
def link(o, parent=None):
    sc.collection.objects.link(o)
    if parent: o.parent = parent
    return o
root = link(bpy.data.objects.new('Bat', None))
def sphere(name, loc, scale, m, parent):
    me = bpy.data.meshes.new(name); bm = bmesh.new()
    bmesh.ops.create_uvsphere(bm, u_segments=24, v_segments=16, radius=1.0)
    bm.to_mesh(me); bm.free()
    for p in me.polygons: p.use_smooth = True
    o = link(bpy.data.objects.new(name, me), parent); o.location = loc; o.scale = scale; me.materials.append(m); return o
body = sphere('body', (0, -0.02, 0), (0.15, 0.30, 0.13), FUR, root)
sphere('chest', (0, 0.12, -0.01), (0.13, 0.14, 0.12), FUR, root)
head = sphere('head', (0, 0.33, 0.03), (0.105, 0.12, 0.10), FUR, root)
sphere('snout', (0, 0.44, 0.0), (0.05, 0.07, 0.045), FUR, root)
for sx in (1, -1):
    sphere('eye', (0.045 * sx, 0.42, 0.045), (0.016, 0.016, 0.016), EYE, root)
    me = bpy.data.meshes.new('ear'); bm = bmesh.new()
    bmesh.ops.create_cone(bm, cap_ends=True, segments=12, radius1=0.05, radius2=0.004, depth=0.17)
    bm.to_mesh(me); bm.free()
    for p in me.polygons: p.use_smooth = True
    e = link(bpy.data.objects.new('ear', me), root); e.location = (0.055 * sx, 0.32, 0.15)
    e.rotation_euler = (math.radians(-15), math.radians(28 * sx), 0); e.scale = (1, 0.55, 1); me.materials.append(SKIN)
    # legs/feet trailing
    sphere('leg', (0.07 * sx, -0.33, -0.01), (0.022, 0.09, 0.02), FUR, root)
def tube(name, pts, r, parent):
    cu = bpy.data.curves.new(name, 'CURVE'); cu.dimensions = '3D'; cu.bevel_depth = r; cu.bevel_resolution = 2
    sp = cu.splines.new('POLY'); sp.points.add(len(pts) - 1)
    for i, p in enumerate(pts): sp.points[i].co = (*p, 1)
    o = link(bpy.data.objects.new(name, cu), parent); cu.materials.append(BONE); return o
def membrane(name, loop, sag, parent, origin):
    me = bpy.data.meshes.new(name); bm = bmesh.new()
    vs = [bm.verts.new(Vector(p) - Vector(origin)) for p in loop]
    c = sum((Vector(p) for p in loop), Vector()) / len(loop); cv = bm.verts.new(c - Vector(origin) + Vector((0, 0, -sag)))
    for i in range(len(vs)): bm.faces.new((vs[i], vs[(i + 1) % len(vs)], cv))
    bmesh.ops.subdivide_edges(bm, edges=bm.edges[:], cuts=3, use_grid_fill=True)
    bm.to_mesh(me); bm.free()
    for p in me.polygons: p.use_smooth = True
    o = link(bpy.data.objects.new(name, me), parent); me.materials.append(SKIN)
    mod = o.modifiers.new('solid', 'SOLIDIFY'); mod.thickness = 0.006
    return o
def scallop(a, b, toward, k=0.22):
    a, b, t = Vector(a), Vector(b), Vector(toward); m = (a + b) / 2
    return tuple(m + (t - m) * k)
for sx in (1, -1):
    P = lambda x, y, z=0.0: (x * sx, y, z)
    S, E, W = P(0.10, 0.14, 0.02), P(0.40, 0.25, 0.03), P(0.64, 0.19, 0.02)
    F2, F3, F4, F5, L = P(1.08, 0.10), P(1.02, -0.20), P(0.82, -0.40), P(0.58, -0.42), P(0.10, -0.36)
    # inner wing: hinge along body edge S->L
    inner = link(bpy.data.objects.new('wing_in', None), root); inner.location = S
    inner.rotation_mode = 'AXIS_ANGLE'
    ax = (Vector(L) - Vector(S)).normalized()
    membrane('mem_in', [S, E, W, F5, scallop(F5, L, W, 0.18), L], 0.04, inner, S)
    t1 = tube('arm', [tuple(Vector(p) - Vector(S)) for p in (S, E, W)], 0.013, inner)
    # outer wing: hinge along finger 5 (W->F5)
    outer = link(bpy.data.objects.new('wing_out', None), inner); outer.location = Vector(W) - Vector(S)
    outer.rotation_mode = 'AXIS_ANGLE'
    ax2 = (Vector(F5) - Vector(W)).normalized()
    loop = [W, F2, scallop(F2, F3, W), F3, scallop(F3, F4, W), F4, scallop(F4, F5, W), F5]
    membrane('mem_out', loop, 0.05, outer, W)
    for tip in (F2, F3, F4, F5):
        tube('finger', [(0, 0, 0), tuple(Vector(tip) - Vector(W))], 0.007, outer)
    tube('thumb', [(0, 0, 0), tuple(Vector(P(0.70, 0.27, 0.04)) - Vector(W))], 0.01, outer)
    for f in range(1, FR + 1):
        ph = 2 * math.pi * (f - 1) / FR
        a = math.radians(48) * math.cos(ph) + math.radians(6)          # shoulder: up then down
        b = math.radians(34) * math.cos(ph - 1.0) - math.radians(4)     # wrist lags behind
        inner.rotation_axis_angle = (a * sx * -1, *ax); inner.keyframe_insert('rotation_axis_angle', frame=f)
        outer.rotation_axis_angle = (b * sx * -1, *ax2); outer.keyframe_insert('rotation_axis_angle', frame=f)
for f in range(1, FR + 1):
    ph = 2 * math.pi * (f - 1) / FR
    root.location = (0, 0, 0.05 * math.sin(ph + math.pi)); root.keyframe_insert('location', frame=f)
for o in bpy.data.objects:
    if o.animation_data and o.animation_data.action:
        try:
            for fc in o.animation_data.action.fcurves:
                for k in fc.keyframe_points: k.interpolation = 'LINEAR'
        except Exception: pass
# lights: cool moon key from above, red rim from behind to glow through the membranes
def light(name, kind, loc, power, col, size=1.0):
    ld = bpy.data.lights.new(name, kind); ld.energy = power; ld.color = col
    if kind == 'AREA': ld.size = size
    o = link(bpy.data.objects.new(name, ld)); o.location = loc
    d = Vector((0, 0, 0)) - Vector(loc); o.rotation_euler = d.to_track_quat('-Z', 'Y').to_euler(); return o
light('key', 'AREA', (1.5, -2.0, 3.0), 110, (0.8, 0.85, 1.0), 3)
light('rim', 'AREA', (-1.0, 3.0, 1.2), 320, (1.0, 0.12, 0.1), 3)
light('fill', 'AREA', (0, -3, -1), 14, (0.6, 0.55, 0.6), 4)
w = bpy.data.worlds.new('w'); sc.world = w; w.use_nodes = True
bg = next(n for n in w.node_tree.nodes if n.type == 'BACKGROUND'); bg.inputs['Strength'].default_value = 0.03
cam_d = bpy.data.cameras.new('cam'); cam_d.type = 'ORTHO'; cam_d.ortho_scale = 2.45
cam = link(bpy.data.objects.new('cam', cam_d)); sc.camera = cam
r = sc.render; r.resolution_x = r.resolution_y = 256; r.film_transparent = True
r.image_settings.file_format = 'PNG'; r.image_settings.color_mode = 'RGBA'
engines = [i.identifier for i in bpy.types.RenderSettings.bl_rna.properties['engine'].enum_items]
for e in ('BLENDER_EEVEE_NEXT', 'BLENDER_EEVEE', 'CYCLES'):
    if e in engines:
        try: r.engine = e; break
        except TypeError: pass
if r.engine == 'CYCLES': sc.cycles.samples = 32
print('ENGINE', r.engine)
views = {'a': (-62, (0, -3.0, 1.7)), 'b': (-38, (0, -3.0, 2.2))}
for vname, (yaw, cpos) in views.items():
    root.rotation_euler = (math.radians(8), 0, math.radians(yaw))
    cam.location = cpos; cam.rotation_euler = (Vector((0, 0, 0)) - Vector(cpos)).to_track_quat('-Z', 'Y').to_euler()
    for f in range(1, FR + 1):
        sc.frame_set(f); r.filepath = os.path.join(OUT, '%s_%02d.png' % (vname, f)); bpy.ops.render.render(write_still=True)
bpy.ops.wm.save_as_mainfile(filepath=os.path.join(os.path.dirname(OUT), 'bat.blend'))
print('DONE')
