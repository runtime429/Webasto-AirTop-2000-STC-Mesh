"""Signiertes W447-Paket für Fahrzeug und Sender. Keine Netzwerkverbindung."""
import argparse
import binascii
import getpass
import io
import json
from pathlib import Path
import re
import struct
import zipfile

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec


def require(ok, message):
    if not ok:
        raise ValueError(message)


def image(path, receiver, rev):
    label = "heltec-mesh-node-t114" if receiver else "seeed_xiao_nrf52840_kit"
    prefix = "firmware-" + label + "-"
    require(100000 < path.stat().st_size <= 850000, label + " ZIP-Größe")
    data = path.read_bytes()
    with zipfile.ZipFile(io.BytesIO(data)) as z:
        require(len(z.infolist()) == 3 and all(i.file_size <= 850000 for i in z.infolist()), "ZIP-Inhalt")
        m = json.loads(z.read("manifest.json"))["manifest"]
        require(set(m) == {"application", "dfu_version"} and m["dfu_version"] == 0.5,
                "Nur ein Nordic-Anwendungsupdate ist zulässig.")
        app = m["application"]
        for ext in ("bin", "dat"):
            name = app[ext + "_file"]
            require(name.startswith(prefix) and re.fullmatch(r"[a-zA-Z0-9._-]+\." + ext, name),
                    "Dateiname oder Zielgerät passt nicht zu " + label)
        binary = z.read(app["bin_file"])
        init = z.read(app["dat_file"])
    require(100000 < len(binary) <= 815104 and len(init) == 14, "Firmwaregröße oder Init-Daten")
    require(struct.unpack_from("<HH", init, 10) ==
            (0xb6 if receiver else 0x123, binascii.crc_hqx(binary, 0xffff)), "SoftDevice oder CRC")
    require(("R%d-%%s" % rev).encode() in binary and b"SIM-R" not in binary and
            b"W447-USB-SIM" not in binary and b"WB SIMULATION ONLY" not in binary, "R-Version oder Simulation")
    require((b"WB idle v2" in binary) == receiver and (b"w447-webasto" in binary) != receiver,
            "Kennung der Anwendung passt nicht zum Gerät.")
    return data


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("revision", type=int)
    for name in ("t114", "xiao", "private_key", "output"):
        parser.add_argument(name, type=Path)
    p = parser.parse_args()
    require(8 <= p.revision <= 999999, "R-Version ungültig")
    t, x = image(p.t114, True, p.revision), image(p.xiao, False, p.revision)
    payload = struct.pack(">8sIII", b"W447OTA1", p.revision, len(t), len(x)) + t + x
    keyfile = p.private_key.read_bytes()
    pw = getpass.getpass("Kennwort der PEM-Datei: ").encode() if b"ENCRYPTED" in keyfile else None
    private = serialization.load_pem_private_key(keyfile, password=pw)
    public = (Path(__file__).resolve().parents[1] / "Android/assets/update.der").read_bytes()
    require(isinstance(private, ec.EllipticCurvePrivateKey) and isinstance(private.curve, ec.SECP256R1)
            and private.public_key().public_bytes(serialization.Encoding.DER,
            serialization.PublicFormat.SubjectPublicKeyInfo) == public, "Falscher Signaturschlüssel")
    scheme = ec.ECDSA(hashes.SHA256())
    signature = private.sign(payload, scheme)
    serialization.load_der_public_key(public).verify(signature, payload, scheme)
    with p.output.open("xb") as f:
        f.write(payload + signature)
    print("Geprüft und signiert", p.output, "R%d" % p.revision)


if __name__ == "__main__":
    main()
