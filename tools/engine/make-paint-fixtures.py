# Painting fixtures: writes paint files (PKP1), faulty STLs, plates and override files into the directory given.
#   pk_paint_check <work> store/models/3DBenchy.stl store/models/twisted_vase.stl   (writes <work>/normalised-*.stl: repaired once)
#   python3 -I tools/engine/make-paint-fixtures.py <dir> <work>
# Painted meshes must be normalised: the engine reads them without repair (pocketknife.cpp read_painted_model).
# Paint file: b"PKP1", uint32 LE triangle count, one byte per triangle (0 none, 1 enforcer, 2 blocker), in STL facet order.
# Then in the iOS simulator: pk_paint_check <work> <stls...>, pk_plate_slice <work> <dir>/<plate>.json <dir>/config.json <dir>/<x>.overrides out.gcode
import json, math, os, struct, sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
out = sys.argv[1]
normalised = sys.argv[2]
os.makedirs(out, exist_ok=True)


def read_stl(path):
    d = open(path, 'rb').read()
    n = struct.unpack('<I', d[80:84])[0]
    tris = []
    for i in range(n):
        v = struct.unpack('<12f', d[84 + 50 * i:84 + 50 * i + 48])
        tris.append((v[3:6], v[6:9], v[9:12]))
    return tris


def write_stl(path, tris):
    with open(path, 'wb') as f:
        f.write(b'\0' * 80)
        f.write(struct.pack('<I', len(tris)))
        for t in tris:
            f.write(struct.pack('<3f', 0, 0, 0))
            for p in t:
                f.write(struct.pack('<3f', *p))
            f.write(b'\0\0')


def write_paint(path, states):
    with open(path, 'wb') as f:
        f.write(b'PKP1' + struct.pack('<I', len(states)) + bytes(states))


def normal(t):
    a, b, c = t
    u = [b[i] - a[i] for i in range(3)]
    w = [c[i] - a[i] for i in range(3)]
    n = [u[1] * w[2] - u[2] * w[1], u[2] * w[0] - u[0] * w[2], u[0] * w[1] - u[1] * w[0]]
    l = math.sqrt(sum(x * x for x in n)) or 1
    return [x / l for x in n]


def centroid(t):
    return [sum(p[i] for p in t) / 3 for i in range(3)]


# --- Benchy: supports -------------------------------------------------------------------------------------------------------
benchy_path = normalised + '/normalised-3DBenchy.stl'
benchy = read_stl(benchy_path)
# Enforcer on every downward-facing triangle in the front half (x > 0, the bow overhang); blocker everywhere.
write_paint(out + '/benchy-enforce-front.pkp', [1 if normal(t)[2] < -0.5 and centroid(t)[0] > 0 else 0 for t in benchy])
write_paint(out + '/benchy-block-all.pkp', [2] * len(benchy))
write_paint(out + '/benchy-none.pkp', [0] * len(benchy))
write_paint(out + '/benchy-wrong-count.pkp', [0] * (len(benchy) - 1))

# --- Twisted vase: seam enforcer on the faces looking towards -Y (front) ----------------------------------------------------
vase_path = normalised + '/normalised-twisted_vase.stl'
vase = read_stl(vase_path)
write_paint(out + '/vase-seam-front.pkp', [1 if normal(t)[1] < -0.9 and abs(normal(t)[2]) < 0.5 else 0 for t in vase])
write_paint(out + '/vase-seam-block-front.pkp', [2 if normal(t)[1] < -0.5 else 0 for t in vase])

# --- Faulty STLs for the alignment check ------------------------------------------------------------------------------------
cube = []
s = 20.0
v = [(a * s, b * s, c * s) for a in (0, 1) for b in (0, 1) for c in (0, 1)]
idx = lambda a, b, c: a * 4 + b * 2 + c
for q in [((0, 0, 0), (0, 1, 0), (0, 1, 1), (0, 0, 1)), ((1, 0, 0), (1, 0, 1), (1, 1, 1), (1, 1, 0)), ((0, 0, 0), (0, 0, 1), (1, 0, 1), (1, 0, 0)),
          ((0, 1, 0), (1, 1, 0), (1, 1, 1), (0, 1, 1)), ((0, 0, 0), (1, 0, 0), (1, 1, 0), (0, 1, 0)), ((0, 0, 1), (0, 1, 1), (1, 1, 1), (1, 0, 1))]:
    p = [v[idx(*c)] for c in q]
    cube += [(p[0], p[1], p[2]), (p[0], p[2], p[3])]
# Degenerate triangle (two equal vertices) and a floating, unconnected triangle in the middle of the list.
write_stl(out + '/faulty-degenerate.stl', cube[:5] + [((0, 0, 0), (0, 0, 0), (20, 0, 0))] + cube[5:])
write_stl(out + '/faulty-floating.stl', cube[:3] + [((50, 50, 50), (51, 50, 50), (50, 51, 50))] + cube[3:])
# Flipped facet (winding reversed) + a gap: one triangle missing.
flipped = list(cube)
flipped[4] = (cube[4][0], cube[4][2], cube[4][1])
write_stl(out + '/faulty-flipped.stl', flipped)
write_stl(out + '/faulty-hole.stl', cube[:7] + cube[8:])

# --- Plates, overrides ------------------------------------------------------------------------------------------------------
def plate(name, mesh, **paint):
    obj = {"name": name, "mesh": mesh, "instances": [{"position": [128, 128, 0], "rotation": [0, 0, 0], "scale": [1, 1, 1]}]}
    obj.update(paint)
    return {"objects": [obj]}

plates = {
    'benchy-plain': plate('Benchy', benchy_path),
    'benchy-enforce-front': plate('Benchy', benchy_path, support_paint=out + '/benchy-enforce-front.pkp'),
    'benchy-none': plate('Benchy', benchy_path, support_paint=out + '/benchy-none.pkp', seam_paint=out + '/benchy-none.pkp'),
    'benchy-block-all': plate('Benchy', benchy_path, support_paint=out + '/benchy-block-all.pkp'),
    'benchy-wrong-count': plate('Benchy', benchy_path, support_paint=out + '/benchy-wrong-count.pkp'),
    'vase-plain': plate('Vase', vase_path),
    'vase-seam-front': plate('Vase', vase_path, seam_paint=out + '/vase-seam-front.pkp'),
    'vase-seam-block-front': plate('Vase', vase_path, seam_paint=out + '/vase-seam-block-front.pkp'),
}
for k, p in plates.items():
    json.dump(p, open(f'{out}/{k}.json', 'w'))
json.dump({"filament_diameter": ["1.75"], "layer_change_gcode": "G92 E0", "printable_area": ["0x0", "256x0", "256x256", "0x256"], "printable_height": "256"}, open(out + "/config.json", "w"))
overrides = {
    'support-off': 'enable_support = 0',
    'support-auto': 'enable_support = 1\nsupport_type = normal(auto)',
    'support-manual': 'enable_support = 1\nsupport_type = normal(manual)',
    'tree-manual': 'enable_support = 1\nsupport_type = tree(manual)',
    'seam-aligned': 'seam_position = aligned',
    'seam-back': 'seam_position = back',
}
for k, o in overrides.items():
    open(f'{out}/{k}.overrides', 'w').write(o + '\n')
print('benchy', len(benchy), 'vase', len(vase))
