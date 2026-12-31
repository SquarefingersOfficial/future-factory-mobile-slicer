"""Packs the bundled test models: python3 -I make_bundle.py <dir with the original STLs, named <id>.stl>

Writes dist/models/<id>.stlgz = gzip of the binary STL with header and facet normals zeroed. The geometry is unchanged (every reader
here derives normals from the vertices). The extension is not .gz because Android packaging unpacks and renames .gz assets.

Sources:
  benchy      https://github.com/CreativeTools/3DBenchy  Single-part/ (225706 triangles)  (CC0 1.0, https://www.3dbenchy.com/license/)
  voron-cube  https://github.com/VoronDesign/Voron-2 @ 7b32e405  STLs/Test_Prints/Voron_Design_Cube_v7.stl  (GPL-3.0)
  fdm-test    https://github.com/kickstarter/kickstarter-autodesk-3d @ 4480bfb8  FDM-protocol/ksr_fdmtest_v4.stl  (Apache-2.0)
  orca-cube, tolerance-test, string-hell: see decode_orca.py  (AGPL-3.0)
"""
import gzip
import pathlib
import struct
import sys

source = pathlib.Path(sys.argv[1])
target = pathlib.Path(__file__).parent / "dist" / "models"
target.mkdir(parents=True, exist_ok=True)
for name in ("benchy", "voron-cube", "fdm-test", "orca-cube", "tolerance-test", "string-hell"):
    data = (source / f"{name}.stl").read_bytes()
    count = struct.unpack_from("<I", data, 80)[0]
    assert len(data) == 84 + 50 * count, f"{name}: not a binary STL"
    out = bytearray(80) + data[80:84]
    for i in range(count):
        at = 84 + 50 * i
        out += bytes(12) + data[at + 12:at + 48] + bytes(2)
    packed = gzip.compress(bytes(out), 9, mtime=0)
    (target / f"{name}.stlgz").write_bytes(packed)
    print(f"{name}: {count} triangles, {len(data)} -> {len(packed)} bytes")
