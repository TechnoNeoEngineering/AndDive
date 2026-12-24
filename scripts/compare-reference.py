"""Compare debug DEX helper coverage and JNI libraries with the migration reference."""
import hashlib
from pathlib import Path
import re
import struct
import sys
from zipfile import ZipFile


def helper_names(dex):
    # DEX class_defs -> type_ids -> string_ids. Only ASCII top-level descriptors matter.
    def word(offset):
        return struct.unpack_from("<I", dex, offset)[0]

    strings, types = word(60), word(68)
    for index in range(word(96)):
        type_id = word(word(100) + 32 * index)
        string_id = word(types + 4 * type_id)
        offset = word(strings + 4 * string_id)
        while dex[offset] & 0x80:
            offset += 1
        start = offset + 1
        name = dex[start:dex.index(b"\0", start)]
        if re.fullmatch(rb"Ldive/[A-Za-z0-9_]+;", name):
            yield name[6:-1].decode("ascii")


def helpers(apk):
    return {name for path in apk.namelist() if re.fullmatch(r"classes[0-9]*\.dex", path)
            for name in helper_names(apk.read(path))}


def main(reference, debug):
    if hashlib.sha256(Path(reference).read_bytes()).hexdigest() != (
        "6232f1f524ee540ca54c923585fdb74826165477c40b57c17c195f194dfc0626"
    ):
        raise SystemExit("Expected the AndDive-Icon.apk identified in docs/anddive-runtime.md")
    with ZipFile(reference) as old, ZipFile(debug) as new:
        for abi in ["arm64-v8a", "x86_64"]:
            path = f"lib/{abi}/liblitertlm_jni.so"
            if old.read(path) != new.read(path):
                raise SystemExit(f"JNI differs for {abi}")
            print(f"Identical JNI for {abi}")
        before, after = helpers(old), helpers(new)
        if not before or not after:
            raise SystemExit("No dive classes found")
        print(f"{len(before & after)} of {len(before)} reference helper names present")
        print("Reference-only names:", sorted(before - after))
        if before - after - {"Brand"}:
            raise SystemExit("Unmapped reference helpers")
        if "Brand" in before - after:
            print("Brand moved to AppTitle.kt. Inspect title call sites separately.")
        print("Class coverage cannot establish equivalent behavior.")


if __name__ == "__main__":
    if len(sys.argv) != 3:
        raise SystemExit("Usage: python3 scripts/compare-reference.py REFERENCE.apk DEBUG.apk")
    main(*sys.argv[1:])
