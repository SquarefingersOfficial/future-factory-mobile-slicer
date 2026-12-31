"""Converts OrcaSlicer's own test models from Draco to binary STL (needs `pip install DracoPy numpy`):
python3 decode_orca.py <OrcaSlicer>/resources/handy_models <dir for the STLs>

Source: https://github.com/OrcaSlicer/OrcaSlicer v2.5.5, resources/handy_models (AGPL-3.0).
"""
import pathlib
import struct
import sys

import DracoPy
import numpy as np

source, target = map(pathlib.Path, sys.argv[1:])
for name, file in {"orca-cube": "OrcaCube_v2", "tolerance-test": "OrcaToleranceTest", "string-hell": "Orca_stringhell"}.items():
    mesh = DracoPy.decode((source / f"{file}.drc").read_bytes())
    points = np.asarray(mesh.points, dtype="<f4").reshape(-1, 3)
    points[:, 2] -= points[:, 2].min()
    faces = np.asarray(mesh.faces).reshape(-1, 3)
    record = np.zeros(len(faces), dtype=[("normal", "<f4", 3), ("vertices", "<f4", (3, 3)), ("attributes", "<u2")])
    record["vertices"] = points[faces]
    (target / f"{name}.stl").write_bytes(bytes(80) + struct.pack("<I", len(faces)) + record.tobytes())
    print(name, len(faces), "triangles", points.max(0) - points.min(0))
