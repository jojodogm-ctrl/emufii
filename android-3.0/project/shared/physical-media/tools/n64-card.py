"""Finish n64-card.glb: even normals on the shell, and the rear plate in its recess.

Usage: python3 tools/n64-card.py source.glb result.glb
"""
import collections
import json
import math
import struct
import sys

COMPONENTS = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4}
FORMATS = {5126: "f", 5123: "H", 5125: "I"}
# An edge sharper than this stays hard. Faces closer than the second one are parts of the same flat region.
HARD = math.cos(math.radians(35))
FLAT = math.cos(math.radians(.6))
# The rear plate in metres, before and after.
OLD_PLATE = (.073, .039)
PLATE = (.079, .0385)
PLATE_Y, PLATE_Z = -.00525, -.00904
PLATE_COLOUR = [.075, .08, .1, 1]


def dot(a, b):
    return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]


def unit(vector):
    length = math.sqrt(dot(vector, vector)) or 1
    return tuple(value / length for value in vector)


def read(path):
    with open(path, "rb") as file:
        content = file.read()
    size = struct.unpack_from("<I", content, 12)[0]
    gltf, binary = json.loads(content[20:20 + size]), content[28 + size:]
    data = []
    for accessor in gltf["accessors"]:
        view = gltf["bufferViews"][accessor["bufferView"]]
        layout = "<%d%s" % (COMPONENTS[accessor["type"]], FORMATS[accessor["componentType"]])
        stride = view.get("byteStride") or struct.calcsize(layout)
        start = view.get("byteOffset", 0) + accessor.get("byteOffset", 0)
        data.append([struct.unpack_from(layout, binary, start + i * stride) for i in range(accessor["count"])])
    return gltf, data


def write(path, gltf, data):
    single = lambda value: struct.unpack("<f", struct.pack("<f", value))[0]
    binary, views = b"", []
    for i, (accessor, items) in enumerate(zip(gltf["accessors"], data)):
        count = COMPONENTS[accessor["type"]]
        raw = struct.pack("<%d%s" % (len(items) * count, FORMATS[accessor["componentType"]]), *(v for item in items for v in item))
        raw += b"\0" * (-len(raw) % 4)
        target = 34963 if accessor["type"] == "SCALAR" else 34962
        views.append({"buffer": 0, "byteOffset": len(binary), "byteLength": len(raw), "target": target})
        binary += raw
        accessor.update(bufferView=i, count=len(items))
        accessor.pop("byteOffset", None)
        if "min" in accessor:
            accessor["min"] = [min(single(item[k]) for item in items) for k in range(count)]
            accessor["max"] = [max(single(item[k]) for item in items) for k in range(count)]
    gltf["bufferViews"], gltf["buffers"] = views, [{"byteLength": len(binary)}]
    text = json.dumps(gltf, separators=(",", ":")).encode()
    text += b" " * (-len(text) % 4)
    with open(path, "wb") as file:
        file.write(struct.pack("<4sII", b"glTF", 2, 28 + len(text) + len(binary)))
        file.write(struct.pack("<I4s", len(text), b"JSON") + text)
        file.write(struct.pack("<I4s", len(binary), b"BIN\0") + binary)


def faces_of(positions, indices):
    """Each triangle with its normal and its area, the degenerate ones left out."""
    triangles, normals, areas = [], [], []
    for i in range(0, len(indices), 3):
        triangle = indices[i:i + 3]
        a, b, c = (positions[k] for k in triangle)
        u, v = [b[k] - a[k] for k in range(3)], [c[k] - a[k] for k in range(3)]
        cross = (u[1] * v[2] - u[2] * v[1], u[2] * v[0] - u[0] * v[2], u[0] * v[1] - u[1] * v[0])
        length = math.sqrt(dot(cross, cross))
        if length < 1e-14:
            continue
        triangles.append(triangle)
        normals.append(tuple(value / length for value in cross))
        areas.append(length / 2)
    return triangles, normals, areas


def flat_regions(corners, normals):
    """The flat region each face belongs to, joined across the edges its faces share."""
    parent = list(range(len(corners)))

    def root(face):
        while parent[face] != face:
            parent[face] = parent[parent[face]]
            face = parent[face]
        return face

    edges = {}
    for face, (a, b, c) in enumerate(corners):
        for edge in ((a, b), (b, c), (c, a)):
            other = edges.setdefault(tuple(sorted(edge)), face)
            if other != face and dot(normals[other], normals[face]) > FLAT:
                parent[root(face)] = root(other)
    return [root(face) for face in range(len(corners))]


def rebuild_normals(gltf, data, primitive):
    """Weigh each normal by the flat regions around it, so a large face stays flat up to its bevels."""
    attributes = primitive["attributes"]
    positions = data[attributes["POSITION"]]
    triangles, normals, areas = faces_of(positions, [item[0] for item in data[primitive["indices"]]])
    welded = {}
    weld = [welded.setdefault(tuple(round(value * 1e7) for value in position), len(welded)) for position in positions]
    corners = [[weld[i] for i in triangle] for triangle in triangles]
    regions, sizes, around = flat_regions(corners, normals), collections.Counter(), collections.defaultdict(list)
    for face, region in enumerate(regions):
        sizes[region] += areas[face]
        for corner in corners[face]:
            around[corner].append(face)

    vertices, indices = {}, []
    for face, triangle in enumerate(triangles):
        for i in triangle:
            total, seen = [0, 0, 0], set()
            for other in around[weld[i]]:
                region = regions[other]
                if region in seen or dot(normals[other], normals[face]) < HARD:
                    continue
                seen.add(region)
                total = [total[k] + normals[other][k] * sizes[region] for k in range(3)]
            normal = tuple(round(value, 5) for value in unit(total))
            indices.append(vertices.setdefault((positions[i], normal), len(vertices)))
    data[attributes["POSITION"]] = [position for position, _ in vertices]
    data[attributes["NORMAL"]] = [normal for _, normal in vertices]
    data[primitive["indices"]] = [(i,) for i in indices]
    gltf["accessors"][primitive["indices"]]["componentType"] = 5125


def place_rear_plate(gltf, data, primitive):
    """Size and place the plate as on the real cartridge, its rounded corners kept."""
    attributes, (width, height) = primitive["attributes"], PLATE
    grow_x, grow_y = width / 2 - OLD_PLATE[0] / 2, height / 2 - OLD_PLATE[1] / 2
    plate = [(math.copysign(abs(x) + grow_x, x), PLATE_Y + math.copysign(abs(y) + grow_y, y), PLATE_Z)
             for x, y, _ in data[attributes["POSITION"]]]
    data[attributes["POSITION"]] = plate
    data[attributes["TEXCOORD_0"]] = [(.5 - x / width, .5 - (y - PLATE_Y) / height) for x, y, _ in plate]
    gltf["materials"][primitive["material"]]["pbrMetallicRoughness"]["baseColorFactor"] = PLATE_COLOUR


def main(source, result):
    gltf, data = read(source)
    for node in gltf["nodes"]:
        if "mesh" not in node:
            continue
        for primitive in gltf["meshes"][node["mesh"]]["primitives"]:
            if node["name"].endswith("_shell"):
                rebuild_normals(gltf, data, primitive)
            elif node["name"] == "rear_warning":
                place_rear_plate(gltf, data, primitive)
    write(result, gltf, data)


if __name__ == "__main__":
    main(*sys.argv[1:3])
