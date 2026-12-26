"""Build original cosmetic form icons. No behavior pack, music, or global UI overrides."""
from pathlib import Path
import hashlib
import json
import struct
import uuid
import zipfile
import zlib

ROOT = Path(__file__).resolve().parents[1]
VERSION = [2, 0, 30]
NAMESPACE = uuid.UUID('2ab59b12-739f-4a27-b6bc-4efb43372bac')
GLYPHS = {
    'equipment': ['0011100','0011100','1111111','1011101','0011100','0010100','0110110'],
    'spell': ['0011100','0100010','1011101','1010101','1011101','0100010','0011100'],
    'edit': ['0000011','0000111','0001110','0011100','0111000','1110000','1100000'],
    'settings': ['0010100','0111110','1100011','1101011','1100011','0111110','0010100'],
    'back': ['0001000','0011000','0111111','1111111','0111111','0011000','0001000'],
    'save': ['1111111','1100011','1100011','1111111','1000001','1011101','1111111'],
    'connect': ['1100000','1100000','0010000','0001000','0000100','0000011','0000011'],
    'warning': ['0001000','0011100','0011100','0111110','0110110','1111111','1110111'],
    'stone': ['0001000','0011100','0111110','1111111','0111110','0011100','0001000'],
}

def png(glyph, size=64):
    pixels = bytearray(size * size * 4)
    for y in range(size):
        for x in range(size):
            gx, gy = (x-11)//6, (y-11)//6
            if 0 <= gx < 7 and 0 <= gy < 7 and glyph[gy][gx] == '1':
                color = (151, 237, 225, 255) if (x+y)%6 else (232, 255, 250, 255)
                pixels[(y*size+x)*4:(y*size+x+1)*4] = bytes(color)
    def chunk(kind, data):
        return struct.pack('>I', len(data))+kind+data+struct.pack('>I',zlib.crc32(kind+data)&0xffffffff)
    raw = b''.join(b'\0'+pixels[y*size*4:(y+1)*size*4] for y in range(size))
    return b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR',struct.pack('>IIBBBBB',size,size,8,6,0,0,0))+chunk(b'IDAT',zlib.compress(raw,9))+chunk(b'IEND',b'')

def build():
    manifest = {'format_version':2,'header':{'name':'MonaSpellForge 統合版UI','description':'魔導装備・術式編集のネイティブ画面用アイコン / MONAKA SERVER','uuid':str(uuid.uuid5(NAMESPACE,'header')),'version':VERSION,'min_engine_version':[1,21,0]},'modules':[{'type':'resources','uuid':str(uuid.uuid5(NAMESPACE,'resources')),'version':VERSION}]}
    files = {'manifest.json':json.dumps(manifest,ensure_ascii=False,indent=2).encode(),'pack_icon.png':png(GLYPHS['spell'])}
    files.update({f'textures/monaspellforge/{name}.png':png(glyph) for name,glyph in GLYPHS.items()})
    target = ROOT/'artifacts'/'MonaSpellForge-Bedrock-2.0.0-alpha.30.mcpack'
    target.parent.mkdir(exist_ok=True)
    with zipfile.ZipFile(target,'w',compression=zipfile.ZIP_DEFLATED) as archive:
        for name,data in sorted(files.items()):
            info=zipfile.ZipInfo(name,(2026,1,1,0,0,0));info.compress_type=zipfile.ZIP_DEFLATED
            archive.writestr(info,data)
    print(f'{target.name}: {len(files)} files / SHA256 {hashlib.sha256(target.read_bytes()).hexdigest()}')
    return target

if __name__ == '__main__':
    build()
