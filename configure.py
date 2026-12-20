"""Create local pairing files from public Meshtastic node information."""
from pathlib import Path
import re, json, sys, base64

root = Path(__file__).resolve().parent
def node(cfg):
    ident = cfg["id"].lower().lstrip("!")
    if not re.fullmatch("[0-9a-f]{8}", ident) or ident in ("00000000","ffffffff"):
        raise ValueError("Invalid node ID")
    value = cfg["publicKey"].strip()
    key = bytes.fromhex(value) if re.fullmatch("[0-9a-fA-F]{64}",value) else base64.b64decode(value,validate=True)
    if len(key) != 32 or not any(key):
        raise ValueError("Expected 32 byte public key")
    return ident,key

def pair(peer,own):
    arr = ",".join("0x%02x"%i for i in peer[1])
    return f"constexpr uint32_t peer = 0x{peer[0]}, selfId = 0x{own[0]};\nconstexpr uint8_t peerKey[32] = {{{arr}}};\n"

def configure(cfg):
    s,t = node(cfg["xiao"]),node(cfg["t114"])
    if s[0]==t[0] or s[1]==t[1]:
        raise ValueError("Two different devices required")
    header = "#pragma once\n#include <stdint.h>\nnamespace webasto {\n#ifdef HELTEC_T114\n"
    header += pair(s,t)+"#else\n"+pair(t,s)+"#endif\n}\n"
    (root/"Firmware/src/modules/WebastoPair.h").write_text(header,encoding="utf8")
    for file in ("Android/src/Wire.java","Firmware/variants/nrf52840/seeed_xiao_nrf52840_kit/platformio.ini"):
        template=(root/(file+".in")).read_text(encoding="utf8")
        (root/file).write_text(template.replace("@SENDER@",s[0]).replace("@RECEIVER@",t[0]).replace("@RECEIVER_KEY@",t[1].hex()),encoding="utf8")
    (root/"Android/assets").mkdir(exist_ok=True)

if __name__=="__main__":
    if sys.argv[1:]==["--test"]:
        print("Synthetic test identities only. Do not flash.")
        configure({"xiao":{"id":"11111111","publicKey":"01"*32},"t114":{"id":"22222222","publicKey":"02"*32}})
    else:
        configure(json.loads((root/"pair.local.json").read_text(encoding="utf-8-sig")))
