"""Build original JSON UI and icons. No behavior pack, client scripts, or music."""
from pathlib import Path
import hashlib
import json
import re
import runpy
import struct
import uuid
import zipfile
import zlib

ROOT = Path(__file__).resolve().parents[1]
RELEASE = re.search(r'version = "([^"]+)"', (ROOT/'build.gradle.kts').read_text(encoding='utf-8')).group(1)
VERSION = [2, 0, int(RELEASE.rsplit('.', 1)[1])]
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
    return encode_png(pixels,size)

def encode_png(pixels,size):
    def chunk(kind, data):
        return struct.pack('>I', len(data))+kind+data+struct.pack('>I',zlib.crc32(kind+data)&0xffffffff)
    raw = b''.join(b'\0'+pixels[y*size*4:(y+1)*size*4] for y in range(size))
    return b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR',struct.pack('>IIBBBBB',size,size,8,6,0,0,0))+chunk(b'IDAT',zlib.compress(raw,9))+chunk(b'IEND',b'')

def panel_png(fill,border):
    pixels=bytearray()
    for y in range(16):
        for x in range(16):
            edge=min(x,y,15-x,15-y)
            pixels.extend(border if edge<2 else fill)
    return encode_png(pixels,16)

def build():
    manifest = {'format_version':2,'header':{'name':'MonaSpellForge 統合版UI','description':'魔導装備・術式編集のJSON UI / MONAKA SERVER','uuid':str(uuid.uuid5(NAMESPACE,'header')),'version':VERSION,'min_engine_version':[1,21,0]},'modules':[{'type':'resources','uuid':str(uuid.uuid5(NAMESPACE,'resources')),'version':VERSION}]}
    files = {'manifest.json':json.dumps(manifest,ensure_ascii=False,indent=2).encode(),'pack_icon.png':png(GLYPHS['spell'])}
    files.update({f'textures/monaspellforge/{name}.png':png(glyph) for name,glyph in GLYPHS.items()})
    for name,fill,border in [
        ('window',(7,22,30,232),(102,203,219,255)),
        ('header',(14,48,62,245),(28,88,104,255)),
        ('button',(20,48,62,245),(43,101,118,255)),
        ('button_focus',(34,93,112,255),(145,232,244,255)),
        ('button_pressed',(12,40,53,255),(101,206,224,255))
    ]:
        path=f'textures/monaspellforge/{name}'
        files[path+'.png']=panel_png(fill,border)
        files[path+'.json']=json.dumps({'nineslice_size':2,'base_size':[16,16]},indent=2).encode()
    palettes={'empty':(42,72,82,220),'trigger':(194,144,57,255),'element':(191,90,68,255),'shape':(76,133,194,255),'target':(64,166,143,255),'modifier':(157,112,188,255),'logic':(170,164,87,255)}
    for name,color in palettes.items():
        files[f'textures/monaspellforge/node_{name}.png']=panel_png((14,32,43,245),color)
        files[f'textures/monaspellforge/node_{name}_selected.png']=panel_png((25,69,82,255),(152,245,255,255))
        for suffix in ['', '_selected']:
            files[f'textures/monaspellforge/node_{name}{suffix}.json']=json.dumps({'nineslice_size':2,'base_size':[16,16]}).encode()
    files['textures/monaspellforge/clear.png']=encode_png(bytearray(16*16*4),16)
    for i,color in enumerate([(229,178,80,255),(103,168,221,255),(145,241,255,255)]):
        files[f'textures/monaspellforge/wire_{i}.png']=encode_png(bytearray(list(color)*16*16),16)
    generator=runpy.run_path(str(ROOT/'scripts/bedrock_workbench_ui.py'))
    files['ui/mona_spellforge_workbench.json']=(json.dumps(generator['definition'](),ensure_ascii=False,indent=2)+'\n').encode('utf-8')
    for source in (ROOT/'bedrock'/'ui').glob('*.json'):
        # Canonical newlines also keep Windows Git autocrlf from changing the artifact hash.
        data=json.loads(source.read_text(encoding='utf-8'))
        files['ui/'+source.name]=(json.dumps(data,ensure_ascii=False,indent=2)+'\n').encode('utf-8')
    target = ROOT/'artifacts'/f'MonaSpellForge-Bedrock-{RELEASE}.mcpack'
    target.parent.mkdir(exist_ok=True)
    with zipfile.ZipFile(target,'w',compression=zipfile.ZIP_DEFLATED) as archive:
        for name,data in sorted(files.items()):
            info=zipfile.ZipInfo(name,(2026,1,1,0,0,0));info.compress_type=zipfile.ZIP_DEFLATED
            info.create_system=3;info.external_attr=0o100644 << 16
            archive.writestr(info,data)
    print(f'{target.name}: {len(files)} files / SHA256 {hashlib.sha256(target.read_bytes()).hexdigest()}')
    return target

if __name__ == '__main__':
    build()
